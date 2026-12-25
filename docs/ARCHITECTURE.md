# A guide to the Flashback 1710 codebase

**English** · [한국어](ARCHITECTURE.ko.md)

**Start by placing one block, ending the recording and returning to that moment.** The file holds the world the client could see when recording began, the packets it received afterwards and a selection of the player's actions. On playback, Flashback builds a separate world and applies those packets to it. That's why you can watch the same block appear from a different camera angle.

[First run](#first-run) · [Recording](#recording) · [Opening a recording](#opening-a-recording) · [One playback tick](#one-playback-tick) · [Seeking](#seeking) · [Reverse playback](#reverse-playback) · [Editing and rendering](#editing-and-rendering) · [Leaving a replay](#leaving-a-replay) · [Where to make changes](#where-to-make-changes)

```mermaid
flowchart TD
    A["Start recording"] --> B["SnapshotCapture · initial world"]
    B --> E["ReplayWriter · .fbr"]
    C["MixinNetworkManager · packets"] --> D["ReplayRecorder"]
    D --> E
    F["Client tick · checkpoints"] --> D
    E --> G["ReplayReader · read and validate"]
    G --> H["ReplayPlayer · playback controls"]
    H --> I["ReplayPlayback · apply packets in time order"]
    I --> J["ReplaySession · manage ReplayWorld"]
    J --> K["View and sound"]
    L["Editor screen"] --> H
    L --> M["ReplayEditorController · edit keyframes"]
    M --> N["ReplayEditorState"]
    N <--> O["ReplayEditStore · .fbr.fbe"]
    N --> H
```

## First run

Run the Gradle wrapper from the repository root. In IntelliJ, set the Gradle JVM to JDK 25 as specified in [`.java-version`](../.java-version). The [Kotlin compiler](../build.gradle.kts) targets JVM 1.8 bytecode for the game.

```powershell
.\gradlew.bat test
.\gradlew.bat runClient
```

On macOS and Linux, use `./gradlew test` and `./gradlew runClient`. The first run takes time to fetch dependencies and prepare the development client. Open `build/reports/tests/test/index.html` for test results.

1. Join a world and press F9 or run `/flashback record`. Look around, change hotbar slots and place a block.
2. Press F9 again or run `/flashback stop`. Find the original `.fbr` file in the instance's `replays/` directory.
3. Open the recording from **Replays** on the main menu or via `/flashback library`. Playback starts paused. Click empty space on the timeline to compare the scene before and after you placed the block.
4. Add a keyframe to the **Camera** track, exit and reopen the recording. Check that the keyframe returns. Flashback loads it from the adjacent `.fbr.fbe` file.

### Where to start reading

The [Java](../src/main/java/me/yuhan8954/flashback) and [Kotlin](../src/main/kotlin/me/yuhan8954/flashback) sources share the package `me.yuhan8954.flashback`. Search by class name in IntelliJ to find either language. Open these three files in order.

| File | Read first | What to look for |
| --- | --- | --- |
| [Flashback1710.java](../src/main/java/me/yuhan8954/flashback/Flashback1710.java) | `preInit`, `init` | Forge calls these methods to load settings and register events, commands and key bindings. |
| [FlashbackRuntime.kt](../src/main/kotlin/me/yuhan8954/flashback/FlashbackRuntime.kt) | `onClientTick` | See what runs at the start and end of each client tick. |
| [ReplayPlayer.kt](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPlayer.kt) | `play`, `beginTick`, `tick`, `seek`, `stop` | Both commands and the UI use these playback controls. For capture, start at [ReplayRecorder](../src/main/kotlin/me/yuhan8954/flashback/recording/ReplayRecorder.kt). |

A **tick** is one game update. Flashback counts 50 ms per replay tick. A **packet** is a message exchanged between the server and client. A **Mixin** runs mod code at a specific point in a Minecraft method. To find the network and rendering hooks, check the [Mixin registration list](../src/main/resources/mixins.flashback1710.json) alongside the event handlers.

### Package map

| Package | Question it answers |
| --- | --- |
| `command`, `config` | Where do command arguments and automatic recording settings come from? |
| `mixin` (Java) | Where does Flashback intercept networking, rendering and entity changes? |
| `recording` | When does capture begin, and which packets and checkpoints get recorded? |
| `snapshot` | How does the mod copy, compare and restore world state? |
| `io` | In what order does the mod write data, and how much can it recover? |
| `replay` | What time is it, which packets have run, and which world is on screen? |
| `camera`, `replay/visual` | What controls the viewpoint, movement input, HUD and displayed time? |
| `editor`, `editor/track` | Which keyframe is selected, and how are values between keys calculated? |
| `ui` | How do buttons, panels and the timeline handle input and screen coordinates? |

If two classes sound similar, ask **how long their state lives**. Stopping a recording releases the recorder's per-file state. A seek that replaces the world also replaces its journal, while the session and editing project survive. Leaving playback closes the session. Opening the recording again loads the original and any saved edits from disk.

## Recording

### The initial world

[CommandFlashback](../src/main/kotlin/me/yuhan8954/flashback/command/CommandFlashback.kt), F9 and the [pause menu](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayPauseMenu.kt) all call `ReplayRecorder`. If automatic recording is enabled in [ReplayConfig](../src/main/kotlin/me/yuhan8954/flashback/config/ReplayConfig.kt), connecting schedules a recording. `FlashbackRuntime.startPendingRecording` waits for a tick where both world and player exist. By default, joining leaves recording off and disconnecting stops and saves an active recording.

`startNew` asks [ReplayLibrary](../src/main/kotlin/me/yuhan8954/flashback/io/ReplayLibrary.kt) for a unique filename. `start` closes any previous recording and calls [SnapshotCapture](../src/main/kotlin/me/yuhan8954/flashback/snapshot/SnapshotCapture.kt) to collect the time, weather, player, loaded chunks, tile entities and entities. A chunk is a section of the world. A tile entity stores extra data for a block, such as a chest's contents. Together, the captured values describe one instant in the world, called a **snapshot**.

[ReplayWriter](../src/main/kotlin/me/yuhan8954/flashback/io/ReplayWriter.kt) queues the initial snapshot before the recording clock starts. Its worker writes the header and snapshot, computes deltas, encodes frames and drains the queue on close. File creation time uses milliseconds since the Unix epoch. Packet and checkpoint times use nanoseconds since recording started.

### What changes next

[MixinNetworkManager](../src/main/java/me/yuhan8954/flashback/mixin/MixinNetworkManager.java) intercepts messages in both directions.

| Direction | During recording | During playback |
| --- | --- | --- |
| `CLIENTBOUND` server → client | `processReceivedPackets` and the priority branch of `channelRead0` bracket dispatch with `beginDispatch` and `endDispatch`. | `ReplaySession.processClientboundPacket` forwards the packet to the replay handler. |
| `SERVERBOUND` client → server | `recordOutbound` accepts four packet families covering movement and rotation, slot changes, arm swings and selected player actions. | `ReplayPacketProcessor.applyPlayerAction` applies the action directly to the recorded character. |

[ReplayPacketCodec](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPacketCodec.kt) converts packet bodies to bytes. A mod message carried by `FMLProxyPacket` also needs its channel name. The live handler still needs to read the original buffer, so the codec copies unread bytes without moving its read position. [RecordedPacket](../src/main/kotlin/me/yuhan8954/flashback/replay/RecordedPacket.kt) pairs those bytes with the class name, direction, timestamp and optional channel.

### Checkpoints

A **checkpoint** provides a starting point for seeking through a long recording. Each tick, `ReplayRecorder.tick` asks [CheckpointSchedule](../src/main/kotlin/me/yuhan8954/flashback/recording/CheckpointSchedule.kt) whether a checkpoint is due.

- A **delta** records changes and removals since the preceding snapshot. The default interval is 30 seconds. See [SnapshotDelta.create and apply](../src/main/java/me/yuhan8954/flashback/snapshot/SnapshotDelta.java) for the two sides of this operation.
- A **full checkpoint** stores a self-contained snapshot every 300 seconds by default. If both are due, the recorder writes one full checkpoint. Set either interval to zero to disable that kind.
- `packetIndex` counts the preceding packets applied at capture. A checkpoint waits for dispatches to finish. It doubles as the **zero-based index of the next packet to process** after restoration. Network callbacks and client ticks share a lock to keep the count in sync with file order.

When `stop` closes the writer, it adds a clean-close record. [FORMAT.md](FORMAT.md) describes the layout and field sizes.

## Opening a recording

[ReplayLibraryController](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayLibraryController.kt) builds the library by running [ReplayReader](../src/main/kotlin/me/yuhan8954/flashback/io/ReplayReader.kt) on each file. When you select Play, `ReplayPlayer.play` reads the selected file again. Measure those two operations separately if the library feels slow.

- The reader reports `LEGACY` for v6 and v7 recordings. For v8, it checks each record's length and CRC32 and reports `CLEAN` when it reaches a valid clean-close record.
- After a valid initial snapshot, an unexpected end of file yields `TRUNCATED` and an invalid record yields `CORRUPT`. Playback can use the records validated before that point. If the header or initial snapshot fails, the library lists the file but disables playback.
- Duration is the later of the last packet and last checkpoint timestamps. The file has no separate timestamp for pressing Stop.

`play` closes the previous replay and prepares the segment index and editor state. [ReplaySession.open](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplaySession.kt) saves the original world, player, view entity and controller before switching worlds. [SnapshotRestorer](../src/main/kotlin/me/yuhan8954/flashback/snapshot/SnapshotRestorer.kt) restores world properties, chunks, tile entities, entities and finally the player. Keep three roles in mind when reading camera code.

| Object | Role |
| --- | --- |
| `session.recordedPlayer` | The character in the recording, including movement and inventory. |
| `session.player` | The spectator, normally assigned to `Minecraft.thePlayer`. Its position follows the viewpoint for sound. |
| `Minecraft.renderViewEntity` | The current viewpoint, either the free camera or the recorded character. |

Vanilla packet handlers read `thePlayer` directly. During inbound packet processing, the session temporarily assigns the recorded character and restores the spectator in `finally`. [ReplayNetworkManager](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayNetworkManager.kt) drops outgoing packets. [ReplayNetHandler](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayNetHandler.kt) adapts time corrections and respawns to the replay world.

## One playback tick

`playing` means the session is open. **Both `playing` and `paused` can be true.** The camera and editor remain usable while replay time stands still.

| Phase | Order of operations |
| --- | --- |
| START | `ReplayPlayer.beginTick` → [ReplayClock.update](../src/main/java/me/yuhan8954/flashback/replay/ReplayClock.java) → enforce In/Out limits → [ReplayPlayback.advance](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPlayback.kt) → update world time and camera → pause at a boundary |
| Game update | [ReplayWorld](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayWorld.kt) divides cumulative replay time by 50 ms and subtracts the number of completed ticks. The difference determines how many world and entity updates to run. |
| END | Check for pending auto-recording → update visual overrides, camera, sound and reverse frames in `ReplayPlayer.tick` → check for a recording checkpoint → sync the editor with HUD visibility |

Effective speed equals the manual multiplier times the Speed track value. For example, at 2× manual speed and a 0.25× track value, 100 ms of real time advances the replay by 50 ms. An empty track contributes 1×. A zero value freezes replay time.

During forward playback, [ReplayPacketCursor.processThrough](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPacketCursor.kt) processes packets **at or before** the target timestamp in file order. [ReplayPacketProcessor](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayPacketProcessor.kt) decodes and applies each packet and records changes needed to undo it.

## Seeking

**Suppose you jump from 12 seconds to 65 seconds.** The recording has deltas at 30 and 60 seconds. The 60-second checkpoint has a `packetIndex` of 420.

1. Clicking empty space on the timeline calls `ReplayTimelineWidget.seekToMouse` → `ReplayPlayer.seek` → `ReplayPlayback.seek`. The seek clamps the target to the file duration. The next `beginTick` enforces the In/Out range.
2. [ReplaySegmentIndex](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplaySegment.kt) searches checkpoint timestamps. On a cache miss it applies the 30-second and 60-second deltas in order. Packet and checkpoint lists load individual records on demand.
3. `restoreSegment` calls `session.reset` to build a fresh world from the 60-second state. To fill in mod state, it replays only inbound FML packets from the last full checkpoint or the beginning of the recording up to, but excluding, index 420. The code calls this step `bootstrap`.
4. The cursor moves to index 420. `forward` processes packets from there through 65 seconds and aligns the clock and world to exactly 65 seconds, even if no packet arrived at that instant.
5. Playback clears old reverse frames, captures one at the new position and refreshes the camera and time-of-day effects.

Starting at 62 seconds instead would keep the current world because the target is ahead in the same segment. Jumping from 68 seconds back to 65 seconds restores the 60-second state first. Choosing a negative speed takes a separate path.

## Reverse playback

Packets often contain only the value **after** a change. A chest slot update, for instance, may tell you nothing about the previous item. Flashback keeps two kinds of history in memory for up to 30 seconds.

| History | What it stores | How it restores state |
| --- | --- | --- |
| [ReplayMutationJournal](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayMutationJournal.kt) | Previous states of blocks, chunks, inventory, weather and entities | [ReplayMutationTimeline](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayMutationTimeline.kt) returns changes after the target, newest first, so the journal can undo them in reverse order. |
| [ReplayReverseHistory](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayReverseHistory.kt) | Positions, rotations, velocities and the packet index for each [frame](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayReverseFrame.kt) | Undo to the earlier frame, restore its motion, clock baseline, weather and cursor, then advance to the target. |

Minecraft uses a data format called NBT to store entity state. [ReplayMutationState](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayMutationState.kt) ignores position, rotation and velocity when comparing NBT. This keeps walking alone from generating a large journal entry for every step. Motion frames already cover those changes.

[ReplayReversePlanner](../src/main/kotlin/me/yuhan8954/flashback/replay/ReplayReverseCoverage.kt) chooses `IN_PLACE` when **both** histories cover the selected frame. Otherwise, it chooses `REBUILD`. For instance, if the history needed to rewind to 80 seconds is missing, playback recreates frames from 50 to 80 seconds. The next request for 79.95 seconds can reuse them. Because rebuilding can replace the world, `withoutRecording` must suspend the current world's journal to keep restoration from recording itself as another change.

## Editing and rendering

- **Input** — [ReplayTimelineWidget](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayTimelineWidget.kt) uses the initial press to decide whether a drag moves a keyframe or seeks. [ReplayTimelineViewport](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayTimelineViewport.kt) converts between pixels and nanoseconds, handles zoom and pan, and follows the playhead.
- **Changes** — [ReplayEditorController](../src/main/kotlin/me/yuhan8954/flashback/editor/ReplayEditorController.kt) receives commands. [ReplayEditorState](../src/main/kotlin/me/yuhan8954/flashback/editor/ReplayEditorState.kt) manages the selection, range, markers and project. The marker row sits alongside the five tracks in [ReplayEditProject](../src/main/kotlin/me/yuhan8954/flashback/editor/ReplayEditProject.kt).
- **Evaluation** — [ReplayTrack](../src/main/java/me/yuhan8954/flashback/editor/track/ReplayTrack.java) keeps keys sorted and replaces a key at the same timestamp. The [track type](../src/main/kotlin/me/yuhan8954/flashback/editor/track/type) calculates values between keys. For the free camera, [ReplayCameraEvaluator](../src/main/kotlin/me/yuhan8954/flashback/editor/ReplayCameraEvaluator.kt) uses Orbit when available and falls back to Camera.
- **Saving** — After a successful edit, [ReplayEditStore](../src/main/kotlin/me/yuhan8954/flashback/io/ReplayEditStore.kt) writes tracks, In/Out points and markers to a temporary file beside the recording, then replaces the edit file. It can read v1 camera edits. In v2, each track has an ID and byte length so readers can skip unknown tracks. Move the recording and edit file together.
- **Display** — [ReplayMainPanel](../src/main/kotlin/me/yuhan8954/flashback/ui/ReplayMainPanel.kt) sizes the panels. [MixinEntityRenderer](../src/main/java/me/yuhan8954/flashback/mixin/MixinEntityRenderer.java) draws them first, then renders the world and HUD in the remaining area. Rendering reads the FOV track, and Time of Day overrides the world's displayed clock. [UI.md](UI.md) covers panel layout and screen coordinates.

## Leaving a replay

`ReplayPlayer.stop` clears visual overrides, closes the editor and calls `ReplaySession.close`. After closing the camera, the session restores the original world, player and viewpoint if available. A replay opened from the main menu returns there. The player then clears playback state and resets the clock. During a seek, `reset` preserves the original return destination.

## Where to make changes

The [tests](../src/test/kotlin/me/yuhan8954/flashback) are grouped by feature. Start with the tests below, then use the development client to check Mixin execution order, rendering and compatibility with mod packets.

| Task | Read first | Related tests |
| --- | --- | --- |
| Change checkpoint intervals | `ReplayConfig`, `CheckpointSchedule` | [CheckpointScheduleTest](../src/test/kotlin/me/yuhan8954/flashback/recording/CheckpointScheduleTest.kt) |
| Support a new packet | `ReplayRecorder.recordOutbound`, `ReplayPacketCodec`, `ReplayPacketProcessor` | [ReplayPacketCodecTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayPacketCodecTest.kt) |
| Change the format or recovery rules | `ReplayWriter`, `ReplayReader`, `SnapshotReader` | [ReplayFormatV8Test](../src/test/kotlin/me/yuhan8954/flashback/io/ReplayFormatV8Test.kt) |
| Investigate a block missing after a seek | `SnapshotDelta`, `ReplaySegmentIndex`, `ReplayPacketCursor` | [SnapshotDeltaTest](../src/test/kotlin/me/yuhan8954/flashback/snapshot/SnapshotDeltaTest.kt), [ReplayCheckpointResolverTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayCheckpointResolverTest.kt), [ReplayPacketCursorTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayPacketCursorTest.kt) |
| Adjust speed or reverse playback | `ReplayClock`, `ReplayPlayback.reverseTo`, `ReplayMutationJournal` | [ReplayClockTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayClockTest.kt), [ReplayReverseScenarioTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayReverseScenarioTest.kt), [ReplayMutationStateTest](../src/test/kotlin/me/yuhan8954/flashback/replay/ReplayMutationStateTest.kt) |
| Add an editor track | `ReplayTrackType`, `ReplayEditProject`, `ReplayEditorTracks`, controller, inspector, [translations](../src/main/resources/assets/flashback1710/lang) | [ReplayTrackTest](../src/test/kotlin/me/yuhan8954/flashback/editor/ReplayTrackTest.kt), [ReplayEditStoreTest](../src/test/kotlin/me/yuhan8954/flashback/io/ReplayEditStoreTest.kt) |
| Change resizing, zoom or dragging | `ReplayEditorLayout`, `ReplayTimelineViewport`, `ReplayTimelineHitTest` | [ReplayMainPanelTest](../src/test/kotlin/me/yuhan8954/flashback/ui/ReplayMainPanelTest.kt), [ReplayTimelineViewportTest](../src/test/kotlin/me/yuhan8954/flashback/ui/ReplayTimelineViewportTest.kt) |

Use `./gradlew test --tests "*ReplayPacketCursorTest"` to run one test class. Run the full suite after making changes.

### In-game checks

1. Record at least 70 seconds. Place different blocks just before and after the 60-second mark. With the default settings, this allows time for two checkpoints.
2. Compare the scene at 65 seconds after uninterrupted playback, a jump from 12 seconds and a jump from 68 seconds. Check the blocks, selected slot and player position.
3. Rewind for more than 30 seconds of replay time at a negative speed, then switch to forward playback. Watch for missing or duplicated changes.
4. Seek repeatedly with the free camera and check that eye height stays stable. Repeat in Player mode. Save a keyframe, exit and reopen the recording to check persistence.
5. Start and exit playback once from the main menu and once from a world. Check where you return and whether input works.

Reverse playback can still miss mod-specific state, particles and sounds. To report a mismatch, include the recording, edit file, mod list, source and target timestamps, and whether the discrepancy occurred during continuous playback or after seeking. See the [GTNH integration plan](GTNH_INTEGRATION_PLAN.md) and [roadmap](IMPLEMENTATION_ROADMAP.md) for further validation work.
