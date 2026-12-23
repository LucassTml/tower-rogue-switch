# Twice Cursed for Nintendo Switch

The Switch version of **[Twice Cursed](https://github.com/LucassTml/tower-rogue)**, a pixel-art roguelike tower defense. It needs a console that runs homebrew (Atmosphère).

![A battle](docs/screenshots/battle.png)

This is a separate project from the Windows/Linux game. It does **not** follow every change made there: it gets a new version only when its owner decides to.

> **Status:** starts and plays on a real Switch (system 22.5.0). Long runs are still being tested.

## Install

1. Copy `TwiceCursed.nro` to `/switch/TwiceCursed/TwiceCursed.nro` on the SD card.
2. Install `TwiceCursed.nsp` with your usual installer (signature patches are needed, as for any homebrew NSP). It is only the home screen icon: it starts the file from step 1.

The NSP is installed **once**. Updates replace the `.nro`, from inside the game.

**Warning:** homebrew NSPs can get a console banned from Nintendo's online services. Use an emuMMC that never connects to Nintendo.

## Controls

| | |
|---|---|
| Left stick | Moves the selection (gold corners around the item) |
| Right stick | Moves a pointer, like a mouse |
| A / ZR | Click |
| B / + | Back, cancel, menu |
| X | Start the wave |
| Y | Upgrade the selected tower |
| Right stick click | Change its target |
| L / R | Pause / speed; in menus, the tab before / after |
| ZL | Next tower. Held: keep building; with the right stick: scroll |
| Left stick click | To the tower shop, and back |
| Arrow buttons | Powers in battle, selection elsewhere |
| − | Help |
| Touch | Tap to click, drag sliders and lists, hold to read what something does |

## Updates and saves

The game looks for new versions in **this** repository's releases and installs one only when you accept it. The download is checked before it replaces anything, the previous version stays as `TwiceCursed.nro.old`, and saves are backed up first. Everything is in `/switch/TwiceCursed/` on the SD card. After installing, the game asks you to close it and open it again.

If the screen ever stays black, close the game and hold **Minus** while it starts: it then shows its pictures through the graphics driver, as it did before 3.2.10.

Building and releasing: [switch/README.md](switch/README.md).
