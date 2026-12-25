package me.yuhan8954.flashback.config

import net.minecraftforge.common.config.Configuration
import java.io.File

object ReplayConfig {

    var writerQueueMiB = 64
        private set

    var autoRecordOnJoin = false
        private set

    var autoStopOnLeave = true
        private set

    var checkpointIntervalSeconds = 30
        private set

    var checkpointAnchorIntervalSeconds = 300
        private set

    @JvmStatic
    fun load(file: File) {
        val configuration = Configuration(file)

        configuration.load()

        writerQueueMiB = configuration.getInt(
            "writerQueueMiB", "recording", 64, 1, 1024,
            "Memory budget for pending replay records. Producers wait when full.",
        )

        autoRecordOnJoin = configuration.getBoolean(
            "autoRecordOnJoin",
            "recording",
            false,
            "Automatically start recording after joining a world or server.",
        )

        autoStopOnLeave = configuration.getBoolean(
            "autoStopOnLeave",
            "recording",
            true,
            "Stop and save the current recording when leaving a world or server.",
        )

        checkpointIntervalSeconds = configuration.getInt(
            "checkpointIntervalSeconds",
            "recording",
            30,
            0,
            3600,
            "Interval in seconds between delta replay checkpoints. 0 disables delta checkpoints.",
        )

        checkpointAnchorIntervalSeconds = configuration.getInt(
            "checkpointAnchorIntervalSeconds",
            "recording",
            300,
            0,
            86400,
            "Interval in seconds between full replay checkpoint anchors. 0 disables full anchors.",
        )

        if (configuration.hasChanged()) {
            configuration.save()
        }
    }
}
