# 開發說明

[English](DEVELOPMENT.md) | **繁體中文**

## 編譯

1. 安裝 Java 21。
2. 把 README「自己編譯」列的五個模組放進 `libs/`。
3. 執行 `./gradlew build`，成品在 `build/libs/`。

`./gradlew runClient` 開遊戲，`./gradlew runServer` 開伺服器。要一起測的模組放進 `run/mods/`。

## 資料夾

都在 `src/main/java/com/mmorpgcore/`：

| 資料夾 | 內容 |
|---|---|
| `config` | 設定檔預設值與讀取。平衡數值幾乎都在 `SettingTemplate`、`MobSettingTemplate` |
| `logic` | 核心規則：升級 `RpgService`、怪物成長 `MobScaling`、裝備打折 `GearScaling`、飾品上限 `Trinket*`、組隊 `PartyService` |
| `event` | 接遊戲事件。傷害計算的入口是 `RpgEventHandlers` |
| `compat` | 連動其他模組：`SpellCompat`、`ManaCompat`（鐵魔法）、`TaczCompat`、`GunCompat`、`ArsCompat`、`MaidCompat`、`CurioCompat` |
| `client` | 介面：角色面板、手冊、管理介面、畫面顯示 |
| `network` | 伺服器與玩家之間的封包 |
| `data` | 玩家、怪物、女僕的存檔資料 |
| `mixin` | 改到原版或其他模組的地方 |
| `dev` | 自動測試，不會進成品 jar |

## 常見的修改

- **調數值**：先用 `/rpg admin` 試，確定後再改 `SettingTemplate` 的預設值。改了預設值要把 `ConfigManager.BALANCE_VERSION` 加 1，舊設定檔才會備份並換新。
- **改職業能力**：`SettingTemplate` 裡的 `cls(...)`，每行是「幾級解鎖、給什麼效果」。全新的效果要在 `ClassAbilities` 或 `RpgEventHandlers` 加程式，並在 `EffectText` 加說明文字。
- **加文字**：程式裡寫繁體中文，再到 `assets/mmorpgcore/tr/en.txt` 和 `zh_cn.txt` 各加一行 `中文|翻譯`。
- **連動新模組**：放在 `compat`，先用 `ModCompat` 檢查有沒有裝。沒裝那個模組也要能正常開遊戲。

## 平衡原則

1. 沒戴其他模組飾品的玩家，不能因為飾品的規則變強或變弱。
2. 用通用公式，盡量不為單一模組寫死。
3. 新的數值要能在 `/rpg admin` 調整。
4. 面板寫的數字要跟實際打出來的一樣。

## 自動測試

```
./gradlew runClient -Pautotest
```

會自己開世界、操作介面、打怪，把結果寫在 `run/test-report.txt`，然後關閉。

- 只跑一部分：加 `-Pscenario=dummy`、`overview`、`book`、`party` 等，清單在 `dev/AutoTest.java`。
- 測試程式還會用到更多模組，要編譯測試請一起放進 `libs/`：Goety, Point Blank, Superb Warfare, Wizards (Spell Engine, Spell Power, Runes), Scorched Guns, JEGN, Framework, GeckoLib, Patchouli, Cloth Config, Kotlin for Forge。
- `RealTest`、`TakeCase`、`BladeCase` 要用玩家存檔，這裡沒有附。用環境變數 `REALDIR` 指到自己的 `playerdata`。

## 發布前檢查

- 改 `gradle.properties` 的 `mod_version` 和更新紀錄。
- 伺服器和玩家要用同一版，版本不同會連不進去。
- 有裝、沒裝鐵魔法和 TaCZ 都要能開。
