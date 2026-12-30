package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import java.util.List;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * 2.0.2 與 2.0.3 對照：同一個程式，用設定切換成 2.0.2 的數值。
 * cmp@項目@武器,武器[@重複]：out = 站著不動的伏守者打 15 秒量輸出、solo = 單挑伏守者、stand = 站著挨打、mobs = 5 隻一般怪、
 * low5 / high5 = 一般怪低 5 級 / 高 5 級、geared = 鐵裝鑽斧骷髏、wither / knight / ignis = 其他 Boss、fast = 快攻連打 (每秒 5 下)、
 * tier = 法師各等級法術輪流放、spell = 每一種法術的每一級。有視窗時每個視窗打一個等級。
 */
final class SimCompare {
    private SimCompare() {}

    static final int[] LEVELS = {1, 15, 30, 45, 60, 20};
    static final String[] CLASSES = {"WARRIOR", "ASSASSIN", "GUARDIAN", "PRIEST", "ARCHER", "MAGE", "GUNNER"};
    private static final int PANE = SimShow.PANE;
    private static int round, total;

    static void register() {
        String[] w = PART.split("@");
        int repeat = w.length > 3 ? Integer.parseInt(w[3]) : 1;
        for (String item : w[1].split(",")) { // 項目可以寫成 solo:gun，單獨指定武器
            String what = item.split(":")[0];
            if (what.equals("stand")) { add("2.0.3", () -> fights("stand", "own", "2.0.3", repeat)); continue; }
            for (String weapon : item.contains(":") ? new String[] {item.split(":")[1]} : w.length > 2 ? w[2].split(",") : new String[] {"own"}) for (String version : w[0].equals("now") ? new String[] {"2.0.3"} : new String[] {"2.0.2", "2.0.3"}) { // now@ = 只測目前的數值
                if (what.equals("ars")) add(version, () -> ars(version));
                else if (what.equals("tier")) add(version, () -> tiers(version, repeat));
                else if (what.equals("spell")) for (int n = 0; n < SimMods.SPELLS.length; n += 5) { int from = n; add(version, () -> spells(version, from, Math.min(from + 5, SimMods.SPELLS.length))); }
                else add(version, () -> fights(what, weapon, version, repeat));
            }
        }
    }

    private static void add(String version, Runnable r) {
        total++;
        BATCHES.add(() -> { round++; version(version); r.run(); });
    }

    /** 切換成那一版的數值。兩版的傷害流程只差這四項。 */
    private static void version(String v) {
        boolean old = v.equals("2.0.2");
        try {
            ConfigManager.edit(false, "gear", "burst_seconds", old ? "0" : null);
            ConfigManager.edit(false, "gun", "top_packs", old ? "[]" : null);
            for (String[] o : new String[][] {{"GUARDIAN", "-0.20", "-0.15"}, {"PRIEST", "-0.25", "-0.20"}}) {
                ConfigManager.edit(false, "class." + o[0], "effects", null);
                String raw = ConfigManager.view(false).getRaw("class." + o[0], "effects");
                String was = "damage_dealt, " + o[1];
                if (!raw.contains(was)) throw new IllegalStateException(raw);
                if (old) ConfigManager.edit(false, "class." + o[0], "effects", raw.replace(was, "damage_dealt, " + o[2]).replaceAll("\\s+", " "));
            }
            ConfigManager.loadAll();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    private static String weaponName(String w) {
        return switch (w) { case "melee" -> "近戰"; case "bow" -> "弓"; case "gun" -> "AK47"; case "strong" -> "FOX-82"; case "magic" -> "法術"; default -> "本職武器"; };
    }

    static void arm(Bot b, String weapon) {
        if (weapon.equals("own")) {
            if (b.cls.equals("GUARDIAN")) shield(b);
            return;
        }
        b.p.getInventory().clearContent();
        gear(b, b.tier); // 盔甲不變，清掉的背包重新給
        b.p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        switch (weapon) {
            case "melee" -> { sword(b); if (b.cls.equals("GUARDIAN")) shield(b); }
            case "bow" -> {
                b.p.setItemInHand(InteractionHand.MAIN_HAND, enchant(new ItemStack(Items.BOW), Enchantments.POWER, SHARP[b.tier]));
                for (int i = 9; i < 14; i++) b.p.getInventory().setItem(i, new ItemStack(Items.ARROW, 64));
                b.brain = Sim::archer;
            }
            case "gun" -> SimMods.gunner(b);
            case "strong" -> SimMods.gunner(b, "bluearchive:otogi", 10, false);
            case "magic" -> SimMods.mage(b);
            default -> throw new IllegalArgumentException(weapon);
        }
        com.mmorpgcore.util.AttributeUpdater.reapply(b.p);
        b.p.setHealth(b.p.getMaxHealth());
    }

    private static void shield(Bot b) {
        b.p.setItemInHand(InteractionHand.OFF_HAND, enchant(new ItemStack(Items.SHIELD), Enchantments.UNBREAKING, 0));
        b.shield = true;
    }

    /** 五隻小怪：mobs 同級、low5 / high5 差五級、geared 鐵裝鑽斧骷髏。 */
    static void pack(Arena x, String what, int lv) {
        int foe = Math.max(1, Math.min(com.mmorpgcore.config.ConfigManager.mob().maxLevel(), lv + (what.equals("low5") ? -5 : what.equals("high5") ? 5 : 0)));
        for (int i = 0; i < 5; i++) {
            Mob m = mob(x, what.equals("geared") || i == 3 ? "minecraft:skeleton" : i == 4 ? "minecraft:spider" : "minecraft:zombie", foe, i * 2 - 4, 8);
            if (!what.equals("geared")) continue;
            armor(m, "iron", 0);
            m.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, item("minecraft:diamond_axe"));
            ((net.minecraft.world.entity.monster.AbstractSkeleton) m).reassessWeaponGoal();
        }
    }

    private static void fights(String what, String weapon, String version, int repeat) {
        String title = switch (what) { case "out" -> "量輸出"; case "solo" -> "單挑伏守者"; case "stand" -> "站著挨打"; case "low5" -> "打5隻低5級的怪"; case "high5" -> "打5隻高5級的怪"; case "geared" -> "打5隻鐵裝鑽斧骷髏"; case "wither" -> "單挑凋零"; case "knight" -> "單挑赫爾瓦"; case "ignis" -> "單挑焰魔"; case "fast" -> "快攻連打"; default -> "打5隻一般怪"; };
        if (SHOW) SimShow.tell("§e[" + round + "/" + total + "] §b" + version + " §f" + title + "，七個職業都拿 §a" + weaponName(weapon));
        for (int k = 0; k < LEVELS.length; k++) for (int r = 0; r < repeat; r++) for (String c : CLASSES) {
            if (PANE >= 0 ? k != PANE : false) continue;
            int lv = LEVELS[k];
            Arena a = arena(title);
            boolean still = what.equals("out") || what.equals("fast");
            String boss = switch (what) { case "wither" -> "minecraft:wither"; case "knight" -> "block_factorys_bosses:underworld_knight"; case "ignis" -> "cataclysm:ignis"; default -> "minecraft:warden"; };
            a.endless = still;
            a.limit = 20 * (still ? 15 : 60);
            a.setup = x -> {
                Bot b = bot(x, c, lv);
                SimShow.label(b);
                arm(b, weapon);
                if (what.equals("stand")) b.brain = null;
                if (List.of("mobs", "low5", "high5", "geared").contains(what)) {
                    pack(x, what, lv);
                    return;
                }
                if (what.equals("fast")) { // 快攻武器：每秒 5 下，每下都是蓄滿的傷害
                    b.p.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED).setBaseValue(12);
                    b.brain = y -> { if (x.time % 4 == 0) { x.mobs.get(0).invulnerableTime = 0; y.p.attack(x.mobs.get(0)); } };
                }
                Mob m = mob(x, boss, lv, 0, what.equals("stand") ? 0 : still ? -4 : 9);
                if (still) m.setNoAi(true);
            };
            a.tick = x -> {
                Bot b = x.bots.get(0);
                if (still) {
                    x.mobs.get(0).setHealth(x.mobs.get(0).getMaxHealth());
                    b.p.setHealth(b.p.getMaxHealth());
                    if (weapon.equals("magic") || weapon.equals("own") && c.equals("MAGE")) if (x.time % 20 == 0) SimMods.fill(b);
                } else if (x.time % 40 == 0) for (Mob m : x.mobs) if (m.isAlive()) anger(m, b.p);
            };
            a.end = x -> {
                Bot b = x.bots.get(0);
                if (what.equals("fast")) b.p.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_SPEED).setBaseValue(4);
                double sec = (b.diedAt >= 0 ? b.diedAt : x.time) / 20.0, left = 100 * x.mobs.stream().filter(LivingEntity::isAlive).mapToDouble(Mob::getHealth).sum() / Math.max(1, x.mobHealth);
                String res = b.diedAt >= 0 ? "倒" : still ? "-" : left <= 0 ? "贏" : "時間到";
                out(f("對照\t%s\t%s\t%s\t%d\t%s\t%s\t%.1f\t%.1f\t%.0f\t%.0f\t%d", version, what, weapon, lv, c, res, sec, b.dealt / Math.max(0.05, sec), left, b.lowest * 100, b.hits.stream().filter(h -> h >= 0.3).count()));
                if (SHOW) SimShow.tell("§7" + RpgSetting.get().className(c) + " §f" + f("%.0f秒 每秒傷害%.0f", sec, b.dealt / Math.max(0.05, sec)) + (still ? "" : " §7" + res + f(" 怪剩%.0f%%", left)));
            };
        }
        if (SHOW) SimShow.camera(LIVE.get(0));
    }

    /** 法師各等級 × 法術等級 (最低、1/4、一半、3/4、滿級)，魔力無限，看低等拿到高級法術會不會太強。 */
    private static void tiers(String version, int repeat) {
        for (int lv : LEVELS) for (int t = 0; t < 5; t++) for (int r = 0; r < repeat; r++) {
            int tier = t;
            Arena a = arena("法術");
            a.endless = true;
            a.limit = 300;
            a.setup = x -> {
                Bot b = bot(x, "MAGE", lv);
                b.tier = tier; // 只影響挑選的法術等級，裝備已經穿好
                mob(x, "minecraft:warden", lv, 0, 2).setNoAi(true);
            };
            a.tick = x -> { x.mobs.get(0).setHealth(x.mobs.get(0).getMaxHealth()); if (x.time % 20 == 0) SimMods.fill(x.bots.get(0)); };
            a.end = x -> out(f("法術等級\t%s\t%d\t%d\t%.1f", version, lv, tier, x.bots.get(0).dealt / 15));
        }
    }

    /** 新生魔藝：幾種常見組合，每秒放一次，魔力無限。 */
    private static void ars(String version) {
        for (int lv : LEVELS) for (int n = 0; n < SimArs.SPELLS.length; n++) {
            int spell = n;
            Arena a = arena("新生魔藝");
            a.endless = true;
            a.limit = 200;
            a.setup = x -> { bot(x, "MAGE", lv).brain = null; mob(x, "minecraft:warden", lv, 0, 2).setNoAi(true); };
            a.tick = x -> { x.mobs.get(0).setHealth(x.mobs.get(0).getMaxHealth()); if (x.time % 20 == 0) SimArs.cast(x.bots.get(0), x.mobs.get(0), spell); };
            a.end = x -> out(f("新生魔藝\t%s\t%d\t%s\t%.1f", version, lv, SimArs.SPELLS[spell], x.bots.get(0).dealt / 10));
        }
    }

    /** 每一種法術從 1 級到滿級，20 級與 60 級法師各放 10 秒 (照原本冷卻)。 */
    private static void spells(String version, int from, int to) {
        for (int n = from; n < to; n++) for (int s = 1; s <= SimMods.spell(SimMods.SPELLS[n]).getMaxLevel(); s++) for (int lv : new int[] {20, 60}) {
            String id = SimMods.SPELLS[n];
            int level = s;
            Arena a = arena("法術");
            a.endless = true;
            a.limit = 200;
            a.setup = x -> {
                Bot b = bot(x, "MAGE", lv);
                mob(x, "minecraft:warden", lv, 0, 2).setNoAi(true);
                b.brain = y -> {
                    look(y.p, x.mobs.get(0).getBoundingBox().getCenter());
                    SimMods.castReady(y, id, level);
                };
            };
            a.tick = x -> { x.mobs.get(0).setHealth(x.mobs.get(0).getMaxHealth()); if (x.time % 20 == 0) SimMods.fill(x.bots.get(0)); };
            a.end = x -> out(f("單一法術\t%s\t%d\t%s\t%d\t%.1f", version, lv, id, level, x.bots.get(0).dealt / 10));
        }
    }
}
