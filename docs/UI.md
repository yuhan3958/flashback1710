# Replay UI Layout

The replay screen has a game view, inspector, and full-width timeline below a toolbar.
The editor draws the panels first, then renders the replay scene and HUD into the available game view.
The camera projection uses the game view's aspect ratio as the dividers move.

```text
+---------------------------+-------------+
|                           |             |
|           VIEW            |  SETTINGS   |
|                           |             |
+---------------------------+-------------+
|                                         |
|                TIMELINE                 |
|                                         |
+-----------------------------------------+
```

## Geometry

Drag the handles on the panel edges to resize the editor:

- Drag between the game view and inspector to change their widths.
- Drag above the timeline to change its height and the height of the game view and inspector.
- Drag between the track list and timeline to change the width of the track list.

Drag a panel all the way to the edge to collapse it. Drag the divider back to reopen it. When controls extend beyond a panel, use the wheel to scroll through them. If the panel overflows in both directions, use Shift + wheel to scroll horizontally.

When the timeline overflows, Ctrl + wheel zooms its time scale and Ctrl + Shift + wheel pans it. The editor retains panel sizes while the client is running.

## Timeline interaction

`ReplayTimelineWidget` behaves like an editing viewport rather than a fixed progress bar.

- Wheel zooms the time scale around the mouse cursor.
- Shift + wheel pans horizontally.
- Middle-mouse drag pans horizontally.
- Left click and left drag seek.
- Major ruler ticks show formatted replay time.
- Minor ticks adapt to the current scale.
- During playback the viewport follows the playhead without forcing the whole replay to fit on screen.

Zoom changes only the viewport scale; replay time itself is unchanged.

## Tracks and inspector

The timeline has Camera, Orbit, FOV, Speed, Time of Day, and Markers rows. Select a row before adding a keyframe. Orbit takes priority over the Camera track whenever it has a value; otherwise the Camera track applies, then manual camera behavior. Orbit stores center, distance, and unwrapped yaw/pitch. The first key uses a center eight blocks along the current free camera's look direction. Later keys use the current orbit center, and **Use Current Camera** updates distance and angles relative to that center. Yaw can exceed 360 degrees for multiple revolutions. The Time of Day track sets the replay world's displayed time of day directly on a 24,000-tick clock; removing the override restores the recorded clock. The saved recording is unchanged. Its inspector accepts integer ticks from `0` through `23999` and offers dawn, noon, dusk, and midnight presets. The inspector also has a replay-only HUD overlay switch. Track edits, markers, and playback range are saved in the `.fbr.fbe` sidecar file.

Replay editor keyboard actions require Alt: Alt+Space toggles playback, Alt+Left/Right seeks one tick, Alt+Shift+Left/Right seeks one second, Alt+K adds a keyframe to the selected row, Alt+Delete removes the selected keyframe, Alt+I/O sets the playback range, Alt+M adds a marker, and Alt+F1 toggles Minecraft's HUD visibility. Enter, Backspace, and Escape still operate normally while typing an inspector value.

In a live world, F9 starts recording. Press F9 again to stop and save. The key can be changed under Flashback in Minecraft's Controls menu.

UI text is loaded from `assets/flashback1710/lang/en_US.lang` and `ko_KR.lang` through `ReplayLang`.

## Implementation notes

The UI remains built with ModularUI2 and follows the repository's existing GTNH convention-plugin and formatting setup. UI state stays separate from replay reconstruction logic: the timeline asks `ReplayPlayer` to seek, while playback/session ownership remains in the replay layer.
