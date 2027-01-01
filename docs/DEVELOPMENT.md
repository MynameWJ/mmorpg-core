# Development guide

**English** | [繁體中文](DEVELOPMENT.zh-TW.md)

## Building

1. Install Java 21.
2. Put the five mods listed under "Building from source" in the README into `libs/`.
3. Run `./gradlew build`. The jar is in `build/libs/`.

`./gradlew runClient` starts the game, `./gradlew runServer` a server. Put mods you want to test with into `run/mods/`.

## Folders

All under `src/main/java/com/mmorpgcore/`. Code comments are in Traditional Chinese.

| Folder | What is in it |
|---|---|
| `config` | Default config and loading. Nearly all balance values are in `SettingTemplate` and `MobSettingTemplate` |
| `logic` | Core rules: levels `RpgService`, mob growth `MobScaling`, gear reduction `GearScaling`, trinket limits `Trinket*`, parties `PartyService` |
| `event` | Game events. Damage starts in `RpgEventHandlers` |
| `compat` | Other mods: `SpellCompat`, `ManaCompat` (Iron's Spells), `TaczCompat`, `GunCompat`, `ArsCompat`, `MaidCompat`, `CurioCompat` |
| `client` | Screens: character panel, handbook, admin screen, HUD |
| `network` | Packets between server and client |
| `data` | Saved data for players, mobs and maids |
| `mixin` | Changes to vanilla or other mods |
| `dev` | Automated tests, never in the released jar |

## Common changes

- **Values**: try them in `/rpg admin` first, then change the defaults in `SettingTemplate`. Raise `ConfigManager.BALANCE_VERSION` by 1 when you do, so old config files are backed up and replaced.
- **Class abilities**: the `cls(...)` lines in `SettingTemplate`; each line is an unlock level and its effects. A brand new effect needs code in `ClassAbilities` or `RpgEventHandlers`, and a description in `EffectText`.
- **Text**: the code contains Traditional Chinese. Add one `Chinese|translation` line to `assets/mmorpgcore/tr/en.txt` and `zh_cn.txt`.
- **Support for another mod**: put it in `compat` and check with `ModCompat` that the mod is installed. The game must still start without it.

## Balance rules

1. Trinket rules must not make players without such trinkets stronger or weaker.
2. Use general formulas and avoid special cases for single mods.
3. New values should be adjustable in `/rpg admin`.
4. Numbers on the panel must match the damage actually dealt.

## Automated tests

```
./gradlew runClient -Pautotest
```

This opens a world, uses the screens, fights, writes `run/test-report.txt` and closes the game.

- For one part, add `-Pscenario=dummy`, `overview`, `book`, `party` and so on. The list is in `dev/AutoTest.java`.
- The tests use more mods. To compile them, also put these into `libs/`: Goety, Point Blank, Superb Warfare, Wizards (Spell Engine, Spell Power, Runes), Scorched Guns, JEGN, Framework, GeckoLib, Patchouli, Cloth Config, Kotlin for Forge.
- `RealTest`, `TakeCase` and `BladeCase` need player saves, which are not included. Point the environment variable `REALDIR` to your own `playerdata`.

## Before a release

- Update `mod_version` in `gradle.properties` and the changelog.
- Server and players need the same version, otherwise they cannot connect.
- Check that the game starts with and without Iron's Spells and TaCZ.
