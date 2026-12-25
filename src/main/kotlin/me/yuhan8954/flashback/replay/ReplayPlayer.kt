package me.yuhan8954.flashback.replay

import me.yuhan8954.flashback.Flashback1710
import me.yuhan8954.flashback.editor.ReplayCameraEvaluator
import me.yuhan8954.flashback.editor.ReplayCameraKeyframe
import me.yuhan8954.flashback.editor.ReplayCameraOrbit
import me.yuhan8954.flashback.editor.ReplayCameraPose
import me.yuhan8954.flashback.editor.ReplayEditorState
import me.yuhan8954.flashback.editor.ReplayKeyframeSelection
import me.yuhan8954.flashback.editor.ReplayTimelineEvent
import me.yuhan8954.flashback.editor.track.ReplayInterpolation
import me.yuhan8954.flashback.editor.track.type.TimeOfDayTrackType
import me.yuhan8954.flashback.io.ReplayEditStore
import me.yuhan8954.flashback.io.ReplayReader
import me.yuhan8954.flashback.replay.visual.ReplayVisualOverrides
import me.yuhan8954.flashback.ui.ReplayUiController
import net.minecraft.client.Minecraft
import java.io.File

/**
 * Entry point for commands, screens and rendering mixins. [ReplayPlayback] advances and restores the world.
 *
 * 명령, 화면, 렌더링 Mixin이 공유하는 진입점. 월드 진행과 복원은 [ReplayPlayback]이 맡는다.
 */
object ReplayPlayer {
    @JvmField
    val visualOverrides = ReplayVisualOverrides()

    private val clock = ReplayClock()
    private var session: ReplaySession? = null
    private var openReader: ReplayReader? = null
    private var playback: ReplayPlayback? = null
    private var editorState: ReplayEditorState? = null
    private var replayFile: File? = null

    @JvmStatic
    val reconstructing: Boolean get() = playback?.reconstructing == true

    // Pausing keeps the session and editor open.
    // 일시 정지 중에도 세션과 편집기는 열려 있다.
    var playing = false
        private set

    val paused: Boolean get() = playing && clock.paused

    val speed: Double
        get() = clock.speed

    val automationSpeed: Double
        get() = clock.automationSpeed

    val effectiveSpeed: Double
        get() = clock.effectiveSpeed

    val currentTimeNanos: Long
        get() = clock.currentTimeNanos

    val processedPacketCount: Int
        get() = playback?.processedPacketCount ?: 0

    val totalPacketCount: Int
        get() = playback?.packetCount ?: 0

    val totalDurationNanos: Long
        get() = playback?.durationNanos ?: 0L

    val inPointNanos: Long? get() = editorState?.inPointNanos
    val outPointNanos: Long? get() = editorState?.outPointNanos
    val timelineEvents: List<ReplayTimelineEvent> get() = editorState?.timelineEvents() ?: emptyList()
    val markerCount: Int get() = editorState?.markerCount() ?: 0

    @JvmStatic
    fun editorFov(): Float? = if (playing && session?.active == true) {
        editorState?.fovAt(clock.currentTimeNanos)
    } else {
        null
    }

    val selectedKeyframe: ReplayKeyframeSelection?
        get() = editorState?.selectedKeyframe

    val selectedInterpolation: ReplayInterpolation?
        get() = editorState?.selectedInterpolation()

    val selectedFloatValue: Float?
        get() = editorState?.selectedFloatValue()

    val selectedTimeOfDay: Int?
        get() = editorState?.selectedTimeOfDay()

    fun visibleTimeOfDay(): Int? = session?.world?.let { world ->
        visualOverrides.timeOfDay() ?: Math.floorMod(world.worldTime, TimeOfDayTrackType.DAY_TICKS.toLong()).toInt()
    }

    internal fun refreshVisualOverrides() {
        val timeOfDay = editorState?.timeOfDayAt(clock.currentTimeNanos)
        visualOverrides.setTimeOfDay(timeOfDay)
        session?.world?.setVisualTimeOfDay(timeOfDay)
    }

    fun keyframeTimes(trackId: String): List<Long> = editorState?.project?.keyframeTimes(trackId) ?: emptyList()

    fun markers() = editorState?.markers() ?: emptyList()

    val selectedCameraKeyframe: ReplayCameraKeyframe?
        get() = editorState?.selectedCameraKeyframe()

    val selectedCameraOrbit: ReplayCameraOrbit?
        get() = editorState?.selectedCameraOrbit()

    fun currentOrbit(): ReplayCameraOrbit? = editorState?.project?.cameraOrbitTrack?.evaluate(currentTimeNanos)

    val freeCameraActive: Boolean get() = session?.cameraController?.state?.active == true
    val cameraSpeed: Double? get() = session?.cameraController?.state?.movementSpeed

    fun play(file: File) {
        stop()
        val reader = ReplayReader(file)
        openReader = reader
        try {
            val newSession = ReplaySession(Minecraft.getMinecraft())
            val newPlayback = ReplayPlayback(reader, newSession, clock)

            replayFile = file
            editorState = loadEditor(file, reader)
            clock.reset()
            clock.setSpeedAutomation { editorState?.speedAt(it)?.toDouble() ?: 1.0 }

            newSession.open(reader.snapshot)
            session = newSession
            playback = newPlayback
            newPlayback.start()
            playing = true

            visualOverrides.activate()
            refreshVisualOverrides()
            ReplayUiController.open()
            Flashback1710.LOG.info("Playback started with {} packets", newPlayback.packetCount)
        } catch (failure: Throwable) {
            stop()
            throw failure
        }
    }

    private fun loadEditor(file: File, reader: ReplayReader): ReplayEditorState {
        val editor = ReplayEditorState(
            packetTimes = reader.packetTimes,
            checkpointTimes = reader.checkpointTimes,
        )
        runCatching { ReplayEditStore.load(file, editor) }
            .onFailure { Flashback1710.LOG.warn("Could not load edits for {}", file.name, it) }
        return editor
    }

    fun stop() {
        playing = false
        openReader?.close()
        openReader = null
        visualOverrides.clear()
        ReplayUiController.close()
        session?.close()
        session = null
        playback = null
        editorState = null
        replayFile = null
        clock.stop()
    }

    /**
     * Update the world at START so the camera sees the new positions in the same tick.
     *
     * START에서 월드를 먼저 갱신해야 같은 틱에 카메라가 새 위치를 참조한다.
     */
    fun beginTick() {
        if (!playing) return
        val currentSession = session ?: return
        val currentPlayback = playback ?: return
        clock.update()

        val lower = inPointNanos ?: 0L
        val upper = outPointNanos ?: totalDurationNanos
        val clamped = when {
            currentTimeNanos > upper -> upper
            currentTimeNanos < lower -> lower
            else -> null
        }
        if (clamped != null) clock.seek(clamped)

        currentPlayback.advance()
        refreshVisualOverrides()
        currentSession.cameraController.beginTick()

        // At an exact boundary, pause only in the outgoing direction so playback can resume the other way.
        // 경계에 정확히 도달한 경우 진행 방향만 막아 반대 방향으로는 다시 출발할 수 있다.
        val atEnd = effectiveSpeed > 0.0 && currentTimeNanos >= upper
        val atStart = effectiveSpeed < 0.0 && currentTimeNanos <= lower
        if (clamped != null || atEnd || atStart) {
            val boundary = currentTimeNanos
            clock.pause()
            clock.seek(boundary)
        }
    }

    /**
     * At END, sync the view, sound and reverse frames with the positions after simulation.
     *
     * END에서는 월드 시뮬레이션이 끝난 위치로 시점, 소리, 역재생 프레임을 맞춘다.
     */
    fun tick() {
        if (!playing) return
        val currentSession = session ?: return
        refreshVisualOverrides()
        currentSession.cameraController.tick()
        if (!paused) applyCameraTrack(currentSession)
        currentSession.syncSoundListener()
        playback?.captureIfDue()
    }

    fun seek(timeNanos: Long): Boolean {
        if (!playing) return false
        val currentSession = session ?: return false
        val currentPlayback = playback ?: return false
        currentPlayback.seek(timeNanos.coerceIn(0L, totalDurationNanos))
        applyCameraTrack(currentSession)
        refreshVisualOverrides()
        return true
    }

    fun pause(): Boolean {
        if (!playing) return false
        clock.pause()
        return true
    }

    fun resume(): Boolean {
        if (!playing) return false
        clock.resume()
        return true
    }

    fun togglePause(): Boolean {
        if (!playing) return false
        clock.togglePause()
        return true
    }

    fun setSpeed(speed: Double): Boolean {
        if (!playing || !ReplayClock.isSupportedSpeed(speed)) return false
        clock.setSpeed(speed)
        return true
    }

    fun step(): Boolean {
        if (!paused) return false
        clock.step()
        return true
    }

    internal val currentEditorState: ReplayEditorState?
        get() = editorState

    internal fun currentCameraPose(): ReplayCameraPose? = session?.cameraController?.currentPose()

    internal fun refreshCameraTrack() {
        session?.let(::applyCameraTrack)
    }

    internal fun saveEditorEdits(editor: ReplayEditorState) {
        val file = replayFile ?: return
        runCatching { ReplayEditStore.save(file, editor) }
            .onFailure { Flashback1710.LOG.error("Could not save camera edits for {}", file.name, it) }
    }

    fun enableFreeCamera(): Boolean {
        if (!playing) return false
        val currentSession = session ?: return false
        if (!currentSession.cameraController.enable()) return false
        applyCameraTrack(currentSession)
        return true
    }

    fun disableFreeCamera(): Boolean = playing && session?.cameraController?.disable() == true

    fun setCameraSpeed(speed: Double): Boolean = playing && session?.cameraController?.setMovementSpeed(speed) == true

    fun handleMouseInput(deltaX: Int, deltaY: Int, wheelDelta: Int): Boolean = session?.cameraController?.handleMouseInput(deltaX, deltaY, wheelDelta) == true

    fun handleUiCameraInput(deltaX: Int, deltaY: Int): Boolean = session?.cameraController?.handleUiMouseInput(deltaX, deltaY) == true

    private fun applyCameraTrack(currentSession: ReplaySession) {
        if (!currentSession.cameraController.state.active) return
        val pose = editorState?.let { ReplayCameraEvaluator.evaluate(it, currentTimeNanos) } ?: return
        currentSession.cameraController.applyPose(pose)
    }
}
