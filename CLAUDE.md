# android-port-app: notes for agents

Shared Java for the game activity of an Android port (package `port.app`): crash journals, game files from a folder
or a stored ZIP, the FPS counter and overlay, system information, a text input dialog, touch pointing in PC menus,
the on-screen Xbox 360 pad (`TouchPad`). The game's own activity, game-specific controls and settings stay in the
game's repository; the game passes the pad its JNI through `TouchPad.Host` and its launcher options through
`TouchPad.Options`. See `README.md`.

## Build and test

The game's build (`ext/android-port-build/tools/build_apk.py`) compiles `src/` with the game's Java.

```powershell
python -m unittest tests.test_crash_report tests.test_fps_counter tests.test_overlay_menu tests.test_pad_layout tests.test_swipe_camera tests.test_touch_pad
```

## Rules specific to this repository

- **Java 8 language level, no AndroidX.** Classes take what they need from the game through parameters and fields
  (paths, log tags), never by naming the game's package or classes.
- **Crash journals** are written with bounded reads and atomic writes (`CrashReport`): keep both properties, since
  they run in crash and exit paths.

## Rules for every change here

- **Name no game and no port.** This repository is shared by every port built on it. Code, comments, tests,
  examples and docs say "the game"; everything about a particular game lives in that game's repository. The only
  exceptions are the existing credits in `README.md` and `THIRD_PARTY_NOTICES.md`. Before committing, search the diff
  for the names of the games you know about.
- **It lives inside game repositories.** Game repositories hold this one as a git submodule at `ext/android-port-app`, and its
  tools find the game repository two folders up or at `PORT_GAME_ROOT`. Test a change from a game repository that
  holds it (the android-port-template, or a real port), and keep game-repository changes out of the same commit: commit
  inside the submodule, then the game commits the new pin separately.
- **Existing ports run on this code.** Every port pins this repository and picks up a change the next time it
  moves its pin, usually without re-reading the diff. A change made for one port must not break the others:
  - Keep the current behaviour by default. New behaviour is opted into from the game repository (a `port_game.h`
    hook or macro, a `build.json` or `port.json` key), unless it is a plain bug fix that every port wants.
  - Do not rename, remove or change the meaning of anything a game repository uses: hooks, macros, configuration
    keys and their defaults, tool names and flags, file paths and formats, saved settings. When that cannot be
    avoided, keep the old form working for a while, or write in the commit message exactly what each port must
    change when it moves its pin.
  - Check the change against every game repository on this machine that holds this one (the folders next to it
    with `ext/android-port-app`), not only the one you work in: build it there and run its tests with that port's
    `ext/android-port-app` checked out at your commit, then put its pin back. Do not commit, stash or switch branches in a
    port you only test; leave a port with uncommitted work alone and say so. Changes to threads, locks, waits or
    GPU synchronisation also need long device runs (the devkit's `try-changes` skill).
  - Say in the commit message, and to the user, which ports were checked and which were not.
- **Match the model to the change.** Load the devkit's `orchestrate` skill first. Design changes that every port's
  behaviour rests on (threads and locks, the guest CPU model, lifter passes, rendering and GPU synchronisation, file
  and settings formats) need an Opus session; say so when the session runs on a smaller model, and let the user
  switch. A small, bounded fix with its test fits Sonnet or the devkit's `port-builder` subagent. Before a port moves
  its pin to the change, have the `change-reviewer` subagent review the diff.
- **Publishing is the maintainer's call.** Commit locally; pushing to the shared repository, tags and releases happen
  only on request.
- Write documentation in plain English prose.

The architecture and pitfalls shared by every port, and agent skills for the whole workflow, are in
[android-port-devkit](https://github.com/Plastiquewind/android-port-devkit).
