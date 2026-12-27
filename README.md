# android-port-app

Shared Java for the game activity of an Android port of a PC game (package `port.app`, Java 8 language level, no
AndroidX). The game's own activity, controls and settings stay in the game's repository; these classes hold nothing
about any game.

| Class | What |
| --- | --- |
| `CrashReport` | Bounded reads and atomic writes of crash journals; readable exit reasons (`ApplicationExitInfo`) |
| `GameFiles` | The game's files as Java reads them: its folder, or a stored ZIP the launcher plays in place (the launcher's `ZMI1` index) |
| `FpsCounter`, `FpsOverlay` | An FPS counter drawn over the game with every renderer, with DXVK's HUD numbers: the frame rate alone, with frame times, or with system lines |
| `TouchPad`, `SwipeCamera`, `Gamepads` | An on-screen Xbox 360 pad for XInput controller 0 (the host's `touch_pad.c`), with the camera on a virtual right stick or on swipes (a held stick with either while the game reports `PORT_STATE_MINIGAME`), hidden while a controller is in use; a game that turns the camera by mouse-like deltas can take the swipes through `TouchPad.Host.look`; a port can set its own default places, let a held button aim too and keep some buttons in the menus (`Options.places`, `lookButtons`, `menuButtons`); one button can stay held after a double tap or a single one (`latch`, `latchOneTap`) |
| `OverlayMenu`, `MenuOption` | A settings menu over the running game: opened by a swipe on a movable handle at the screen's edge, the gamepad's Select held, or Back; for touch and gamepad, with headings between groups of settings, in English, Russian, German and Polish. The activity says which options work live, puts them into effect and keeps them (the launcher's docs/INTEGRATION.md has the code) |
| `PadLayout`, `PadLayouts` | The player's own places and sizes for `TouchPad`, one layout for each shape of screen, in a file of the port's choice (`TouchPad.Options.layouts`); `OverlayMenu` opens the editor when `Host.pad` returns such a pad |
| `SystemInfo` | The counter's system lines (CPU clocks and load, GPU, driver); the activity sets `SystemInfo.gpuStrings` for OpenGL ES |
| `TextInputDialog` | A platform text editor over the game for the game's text fields |
| `UiTouchInput` | Pointing at and dragging through an original PC menu with touch, as a mouse would |

The game's build compiles `src/` with its own Java ([android-port-build](https://github.com/Plastiquewind/android-port-build)
does when the game holds this repository as `ext/android-port-app`).

```powershell
python -m unittest tests.test_crash_report tests.test_fps_counter tests.test_overlay_menu tests.test_pad_layout tests.test_swipe_camera tests.test_touch_pad
```

GPL-3.0-or-later (`LICENSE`); from the [Batman: Arkham City Android port](https://github.com/Plastiquewind/BatmanArkhamCityRecomp).
