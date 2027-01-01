# MMORPG Core

**English** | [繁體中文](README.zh-TW.md) | [简体中文](README.zh-CN.md)

An RPG layer for Minecraft 1.21.1 (NeoForge), made to be played with **Iron's Spells 'n Spellbooks** and **TaCZ (Timeless and Classics Zero)**. Cast spells as a Mage, shoot as a Gunner, or pick one of five other classes, and fight mobs that grow with you.

By [@MynameWJ](https://github.com/MynameWJ) · co-created with [@claude](https://github.com/claude) · in development since November 2026

> **2.0.21 is the first public release.** Earlier versions ran on a private server, where the balance was tuned with real players. Not every mod combination has been tested, so please open an issue if something feels far too strong.

![Status panel](docs/status.png)

## Built around two mods

| | Mage | Gunner |
|---|---|---|
| **Needs** | [Iron's Spells 'n Spellbooks](https://github.com/iron431/irons-spells-n-spellbooks) | [TaCZ](https://github.com/MCModderAnchor/TACZ) |
| **Grows with** | INT: more mana, faster regen, stronger spells | DEX and AGI, plus ranged proficiency |
| **Class abilities** | Extra mana and regen, kills give mana back | Stronger guns, hits can return ammo, kills refill part of the magazine |
| **Balance** | Spells follow your level, so an early lucky spell should not wipe out everything | Guns are compared with others of the same type, so a good gun should stay good without breaking the game |

Both mods are optional. Without them the other five classes still work.

## Features

- **6 races** – Human, Elf, Dwarf, Demon, Orc, Angel, each with its own passive abilities and drawbacks.
- **7 classes** – Warrior, Assassin, Guardian, Archer and Priest are always available. **Mage** unlocks with Iron's Spells 'n Spellbooks (or Ars Nouveau), **Gunner** with TaCZ. Abilities unlock as you level.
- **4 life jobs** – Chef, Miner, Farmer, Fisher. Everyone can train all four; focus on one to go to level 50.
- **Stats and proficiency** – 5 stats to spend points on, plus melee / ranged / magic skill that grows as you fight.
- **Mob levels** – mobs scale with nearby players or with distance from spawn. Normal, elite and Boss mobs have separate difficulty.
- **Parties** – shared XP, friendly-fire switch, HUD health bars and a Boss damage table.
- **Fair gear and trinkets** – gear above your level is reduced instead of locked. Trinkets from other mods make you stronger, but stacking them should not break the game. Unusual mods may still slip through. Players without trinkets should not notice these limits.
- **Adventurer's Handbook** – every new player gets a book with a starter checklist and a short guide. It also opens from the `?` button on the character panel.
- **Training dummy** – shows damage per hit and per second, for normal mobs or Bosses.
- **Everything is configurable** in game with `/rpg admin`, no file editing needed.
- Interface in English, Traditional Chinese and Simplified Chinese.

### Screenshots

| | |
|---|---|
| ![Classes](docs/classes.png) | ![Overview](docs/overview.png) |

![Handbook](docs/handbook.png)

## Installation

1. Install [NeoForge](https://neoforged.net/) **21.1.x** for Minecraft **1.21.1**.
2. Put `mmorpgcore-2.0.21.jar` into the `mods` folder of **both the server and every client**.
3. Start the game and press **O** to create your character.

No other mod is required.

## Other supported mods

| Mod | What you get |
|---|---|
| Ars Nouveau | Also unlocks the Mage, with its own mana |
| Touhou Little Maid | Maids level up, fight and gather XP |
| Apothic Attributes | Crit, dodge and life steal use its attributes |
| Farmer's Delight | Its food counts for the Chef |
| Curios / Accessories | Trinkets are shown in the Overview page and kept in balance |
| SlashBlade: Resharped | Blades scale like other melee weapons |

## Commands

| Command | Use |
|---|---|
| `/rpg party ...` | `invite`, `kick`, `leader`, `friendlyfire`, `share` |
| `/rpg admin` | Opens the admin screen (permission level 2) |
| `/rpg admin help` | Text version of all admin commands |
| `/rpg reload` | Reloads the config files |

Config files are in `config/mmorpg/`. Comments inside them are in Traditional Chinese; the admin screen covers the same settings in your language.

## Building from source

Java 21 is required. Compat code compiles against other mods that cannot be redistributed here, so download these yourself and put the jars in `libs/`:
Iron's Spells 'n Spellbooks 3.16.x, Ars Nouveau 5.13.x, Timeless and Classics Zero 1.1.8+, Touhou Little Maid 1.5.x and playerAnimator 2.0.x. Then run:

```
./gradlew build
```

## How this mod was made

### Author: [@MynameWJ](https://github.com/MynameWJ)

I came up with the concept of the mod, and I decide its direction, which features go in, and the final balance. The balance values were tuned on my server with real players, and I tested more than 20 versions in game, found the problems and decided how to fix them.

### Co-creator: [@claude](https://github.com/claude)

Most of the code, formulas, automated tests and translations.

### Read more

- [Design notes](docs/DESIGN.md): how balance problems were found and solved
- [Changelog](CHANGELOG.md): what changed in every version

## Taking over or changing this mod

You are welcome to. Most values can be changed with `/rpg admin`, no code needed. For code, start with [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md). If this project is ever no longer updated, feel free to fork it and carry on.

## License and credits

- Code: [MIT](LICENSE). You may use it in any modpack.
- Art: [CC BY 4.0](LICENSE-ART.md). You may use and change it if you give credit.
- AI was used to make the code and the art.
- Character art and most icons were generated locally with Animagine XL 3.1 and edited by hand; the other icons are drawn by script. See [CREDITS.md](CREDITS.md).
- Not affiliated with Mojang, Microsoft or the authors of the mods listed above.
