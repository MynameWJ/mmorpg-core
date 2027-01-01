# Design notes

**English** | [繁體中文](DESIGN.zh-TW.md)

The main balance decisions: what went wrong, what was decided, and what came out of it. All numbers were measured at the time.

## 1. Trinkets from other mods were too strong

**Problem.** On the server, players wearing trinkets from other mods could beat Bosses alone with ease. Recreated with a real player's gear, a level 85 Mage did this much damage per second to a Warden:

| No trinkets | 2.0.9, full set | 2.0.10, full set | 2.0.12, full set |
|---|---|---|---|
| 128 | 1,380 | 352 | 299 |

Later an Assassin was still too strong. High damage was only part of it: trinkets also made them attack faster, ignore the short immunity mobs get after a hit, heal constantly and dodge often. A limit on damage per hit does not catch any of that.

**Decision.** Trinkets should matter, within a range. A player without trinkets is 1; a full set should be about 1.5 to 1.8.

**Result (2.0.21).** Total damage from trinkets is limited to about x1.8 against normal mobs and x1.6 against Bosses. Damage reduction, dodging and healing share one budget. A full set made the Assassin survive about 1.67 times as long on average.

**Where the target was not fully met.** SlashBlade unlocks a heavier combo while you have the Strength effect, so it still reaches about x2.0. The Mage survives about 2.7 times as long; this was reviewed and kept.

## 2. Players without trinkets must not pay for it

**Problem.** The easy fix is to weaken everyone or strengthen mobs, which makes the game harder for people without trinkets.

**Decision.** The new rules only apply to players wearing such trinkets. Everyone else uses the original formulas.

**How it was checked.** For 2.0.10, 11,704 test numbers were compared. Running the same version twice already changes 144 of them, because of critical hits and other luck. Between versions, 122 changed for players without trinkets, which is within that noise.

## 3. Guns from add-on packs were far stronger

**Problem.** Some gun packs are much stronger than the guns TaCZ comes with. Any class holding one beat its own class weapon.

**Decision.** No bans and no list of special cases. Each gun type is measured against the strongest original gun of that type, and anything above that is scaled down. Good guns are still better.

**Result (2.0.3).** A level 60 Warrior using the FOX-82 against a Warden went from 0.65 to 0.41, where 1 is an even fight.

## 4. Gear above your level is reduced, not locked

**Problem.** In large modpacks, low level players easily find late game gear.

**Decision.** Not being able to use a great find is no fun. You can wear and use it, but the part above your level is reduced and comes back as you level up.

## 5. Players see results, admins see formulas

**Problem.** The panel showed so many formulas and raw values that players could not tell how strong they were.

**Decision.** Players only see results, such as "trinkets give you 215% more damage". Formulas are for admins, and everything can be tuned in `/rpg admin`.

**How it was checked.** The panel has to match the damage actually dealt. In 2.0.19, 1,041 of 1,054 weapons from other mods matched; the changelog lists why the rest did not.

## Still open

- Burst damage between players is on the high side.
- Balance was tuned mainly against one modpack. Other combinations are not fully tested.
- Levels 61 to 120 had less testing than 1 to 60. The default level cap is 60.
