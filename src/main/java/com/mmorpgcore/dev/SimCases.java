package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.item.ModEffects;
import com.mmorpgcore.logic.ClassAbilities;
import com.mmorpgcore.logic.LifeService;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgRules;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.phys.AABB;

/** Sim 的測試內容：skills 每個能力有沒有作用；solo / party / mods 打怪；guard 守護者與牧師的組合。 */
final class SimCases {
    private SimCases() {}

    static final int[] LEVELS = {1, 15, 30, 45, 60};

    static void register() {
        if (has("skills")) skills();
        if (has("solo")) solo();
        if (has("dps")) dps();
        if (has("guard")) guard();
        if (has("party")) party();
        if (has("mobs")) mobs();
        if (PART.startsWith("one@")) { String[] w = PART.replace("..", ":").split("@", 3); for (String id : w[2].split(",")) BATCHES.add(() -> { for (int i = 0; i < 4; i++) fight(id, TEAMS[i], Integer.parseInt(w[1]), a -> mob(a, id, Integer.parseInt(w[1]), 0, 9), 200); }); }
        if (PART.contains("save")) BATCHES.add(SimCases::save);
    }

    private static boolean has(String p) { return PART.isEmpty() || List.of(PART.split("\\+")).contains(p); }
    static double v(Bot b, String name) { return RpgSetting.get().virtualBonus(RpgService.data(b.p), name); }
    static double near(double a, double b) { return Math.abs(a - b); }

    /** 不會動也打不死的靶。 */
    static Mob target(Arena a, double z) {
        Mob m = mob(a, "minecraft:zombie", 1, 0, z);
        m.setNoAi(true);
        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024);
        m.setHealth(m.getMaxHealth());
        return m;
    }

    static double hit(Bot b, Mob m, float raw) {
        m.setHealth(m.getMaxHealth());
        m.invulnerableTime = 0;
        float before = m.getHealth();
        m.hurt(b.p.damageSources().playerAttack(b.p), raw);
        return before - m.getHealth();
    }

    static double hurt(Bot b, Mob from, float raw) {
        b.p.setHealth(b.p.getMaxHealth());
        b.p.invulnerableTime = 0;
        float before = b.p.getHealth();
        b.p.hurt(b.p.damageSources().mobAttack(from), raw);
        return before - b.p.getHealth();
    }

    private static void one(String name, Consumer<Arena> run, Consumer<Arena> later, int ticks) {
        Arena a = arena(name);
        a.endless = true;
        a.limit = Math.max(2, ticks);
        a.setup = x -> safe(name, () -> run.accept(x));
        a.end = x -> safe(name, () -> later.accept(x));
    }

    private static void safe(String name, Runnable r) {
        try { r.run(); } catch (Throwable t) { t.printStackTrace(); check(name, false, "例外 " + t); }
    }

    // ------------------------------------------------------------------ 能力
    private static void skills() {
        BATCHES.add(() -> {
            Arena all = arena("0~60 級逐級");
            Bot b = bot(all, "WARRIOR", 1);
            all.endless = true;
            all.limit = 2;
            all.setup = a -> safe("逐級", () -> levels(b));
            Arena jobs = arena("副職逐級");
            Bot j = bot(jobs, "WARRIOR", 1);
            jobs.endless = true;
            jobs.limit = 2;
            jobs.setup = a -> safe("副職逐級", () -> jobLevels(j));
        });
        BATCHES.add(SimCases::fighters);
        BATCHES.add(SimCases::guns);
        BATCHES.add(SimCases::support);
        BATCHES.add(SimCases::life);
    }

    /** 每個主職、每一級：屬性點、能力取代規則、殘留。 */
    private static void levels(Bot b) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = RpgService.data(b.p);
        for (String cls : RpgRules.CLASSES) {
            if (!s.isActiveClass(cls)) continue;
            int bad = 0;
            String first = "";
            double lastHealth = 0;
            StringBuilder curve = new StringBuilder();
            for (int lv = 1; lv <= 60; lv++) {
                d.resetStats();
                d.setPlayerClass(cls);
                RpgService.setLevel(b.p, lv);
                boolean points = d.getStatusPoints() == 3 * (lv - 1);
                int start = 0;
                for (String st : List.of("STR", "DEX", "INT", "AGI", "VIT")) start += s.statPoints(d, st);
                double hp = b.p.getAttributeValue(Attributes.MAX_HEALTH);
                boolean ok = points && start == 5 && hp >= lastHealth - 1e-6;
                // 能力只會變強，而且同一種只算最高的一階
                for (var step : s.classDef(cls).abilities().steps().entrySet()) for (var e : step.getValue()) {
                    if (step.getKey() > lv || !e.isVirtual()) continue;
                    double want = 0;
                    for (var st2 : s.classDef(cls).abilities().steps().headMap(lv, true).values()) for (var e2 : st2) if (e2.virtualName().equals(e.virtualName())) want = e2.amount();
                    if (e.virtualName().equals("draw_speed")) want += s.statPoints(d, "DEX") * 0.0025; // 靈巧也會加
                    if (near(s.virtualBonus(d, e.virtualName()), want) > 1e-9) { ok = false; first = "Lv." + lv + " " + e.virtualName() + " " + s.virtualBonus(d, e.virtualName()) + "≠" + want; }
                }
                if (!ok) { bad++; if (first.isEmpty()) first = "Lv." + lv + " 點 " + d.getStatusPoints() + " 送 " + start + " 血 " + lastHealth + "→" + hp; }
                lastHealth = hp;
                if (lv == 1 || lv % 15 == 0) curve.append(f(" Lv%d 血%.1f 甲%.1f", lv, hp, b.p.getAttributeValue(Attributes.ARMOR)));
            }
            check("主職 1~60 " + s.className(cls), bad == 0, bad == 0 ? curve.toString() : bad + " 級不對：" + first);
        }
        d.setPlayerClass("WARRIOR");
        RpgService.setLevel(b.p, 60);
        double armor = b.p.getAttributeValue(Attributes.ARMOR), speed = b.p.getAttributeValue(Attributes.MOVEMENT_SPEED);
        for (String cls : RpgRules.CLASSES) { d.setPlayerClass(cls); AttributeUpdater.reapply(b.p); }
        d.setPlayerClass("WARRIOR");
        AttributeUpdater.reapply(b.p);
        check("換過所有主職再換回來，沒有殘留", near(armor, b.p.getAttributeValue(Attributes.ARMOR)) < 1e-6 && near(speed, b.p.getAttributeValue(Attributes.MOVEMENT_SPEED)) < 1e-6, "");
        double hours = 0;
        for (int lv = 1; lv < 60; lv++) hours += s.requiredXp("WARRIOR", lv);
        out(f("主職 1→60 需要經驗 %.0f", hours));
    }

    private static void jobLevels(Bot b) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = RpgService.data(b.p);
        for (String job : RpgRules.JOBS) {
            int bad = 0;
            String first = "";
            for (String focus : RpgRules.JOBS) {
                d.setFocus(focus);
                for (String o : RpgRules.JOBS) d.setLifeXp(o, 0);
                int cap = focus.equals(job) ? 50 : 20;
                for (int lv = 0; lv <= 60; lv++) {
                    d.setLifeXp(job, s.jobThreshold(lv));
                    AttributeUpdater.reapply(b.p);
                    int got = s.jobLevel(d, job);
                    if (got != Math.min(cap, lv)) { bad++; if (first.isEmpty()) first = focus + " Lv." + lv + "→" + got; }
                }
            }
            // 真的一點一點給經驗，會停在上限
            d.setFocus(job);
            d.setLifeXp(job, 0);
            double total = 0;
            for (int i = 0; i < 40000 && s.jobLevel(d, job) < 50; i++) total += LifeService.grant(b.p, job, 10, "測試");
            double after = LifeService.grant(b.p, job, 10, "測試");
            check("副職 0~60 " + s.jobName(job), bad == 0 && s.jobLevel(d, job) == 50 && after == 0,
                    bad > 0 ? bad + " 級不對：" + first : f("專精上限 50、非專精 20；升滿經驗 %.0f (約 %.1f 小時)", total, total / 3600));
        }
        d.setFocus("CHEF");
        for (String o : RpgRules.JOBS) d.setLifeXp(o, 0);
        AttributeUpdater.reapply(b.p);
    }

    private static void fighters() {
        for (int lv : LEVELS) {
            one("職業傷害 Lv." + lv, a -> {
                Bot b = bot(a, "WARRIOR", lv);
                Mob m = target(a, -4);
                PlayerRpgData d = RpgService.data(b.p);
                double[] r = new double[2];
                String[] cls = {"NONE", "WARRIOR"};
                for (int i = 0; i < 2; i++) {
                    d.resetStats();
                    d.setPlayerClass(cls[i]);
                    AttributeUpdater.reapply(b.p);
                    r[i] = 1e9;
                    for (int n = 0; n < 12; n++) r[i] = Math.min(r[i], hit(b, m, 20));
                }
                check("戰士 Lv." + lv + " 近戰變強", r[1] > r[0] * 1.08 && r[1] < r[0] * 1.25, f("%.1f → %.1f", r[0], r[1]));
            }, a -> { }, 2);
        }
        for (int lv : new int[] {15, 30, 60}) {
            List<Double> hits = new ArrayList<>();
            Arena a = arena("連打");
            a.endless = true;
            a.limit = 200;
            a.setup = x -> { Bot b = bot(x, "WARRIOR", lv); b.brain = null; RpgService.data(b.p).setStat("AGI", 0); AttributeUpdater.reapply(b.p); target(x, -4); };
            a.tick = x -> { if (x.time % 12 == 0) hits.add(hit(x.bots.get(0), x.mobs.get(0), 20)); };
            a.end = x -> {
                double lo = hits.stream().mapToDouble(h -> h).min().orElse(0), last = 1e9;
                for (int i = 9; i < hits.size(); i++) last = Math.min(last, hits.get(i));
                double want = lv >= 60 ? 1.15 : lv >= 30 ? 1.10 : 1.0;
                check("戰士連打 Lv." + lv, near(last / lo, want) < 0.02, f("第 1 下 %.1f → 第 10 下 %.1f (x%.2f，應為 x%.2f)", lo, last, last / lo, want));
            };
        }
        for (int lv : new int[] {30, 45, 60}) one("擊殺效果", a -> {
            Bot b = bot(a, "WARRIOR", lv);
            Mob m = mob(a, "minecraft:zombie", 1, 0, -4);
            m.setNoAi(true);
            b.p.setHealth(b.p.getMaxHealth() / 2);
            float before = b.p.getHealth();
            m.hurt(b.p.damageSources().playerAttack(b.p), 5000);
            double got = b.p.getHealth() - before, want = lv >= 45 ? 0.05 * ClassAbilities.standardHealth(b.p) : 0;
            check("戰士擊殺回血 Lv." + lv, near(got, want) < 0.05, f("+%.2f", got));
        }, a -> { }, 2);
        for (int lv : new int[] {1, 45, 60}) one("偷襲", a -> {
            Bot b = bot(a, "ASSASSIN", lv);
            Mob m = target(a, -4);
            m.setTarget(null);
            RpgService.data(b.p).setStat("AGI", 0);
            AttributeUpdater.reapply(b.p);
            double sneak = hit(b, m, 20), normal = 1e9;
            m.setTarget(b.p);
            for (int i = 0; i < 12; i++) normal = Math.min(normal, hit(b, m, 20));
            double want = lv >= 45 ? 1.40 : 1.25;
            check("刺客偷襲 Lv." + lv, sneak / normal > want - 0.03 && (lv < 60 ? sneak / normal < 2.6 : sneak / normal > want * 1.4), f("平常 %.1f、偷襲 %.1f (x%.2f)", normal, sneak, sneak / normal));
            Mob victim = mob(a, "minecraft:zombie", 1, 2, -4);
            victim.setNoAi(true);
            victim.hurt(b.p.damageSources().playerAttack(b.p), 5000);
            double again = hit(b, m, 20), next = 1e9;
            for (int i = 0; i < 8; i++) next = Math.min(next, hit(b, m, 20));
            check("刺客擊殺後可再偷襲 Lv." + lv, lv >= 30 ? again / next > want - 0.03 : again / next < 2.2 && next <= again, f("%.1f / %.1f", again, next));
        }, a -> { }, 2);
        for (int lv : new int[] {15, 30, 60}) one("距離", a -> {
            Bot b = bot(a, "ARCHER", lv);
            RpgSetting s = RpgSetting.get();
            Mob close = target(a, -4), far = target(a, 20.5);
            PlayerRpgData d = RpgService.data(b.p);
            double n = ClassAbilities.distance(d, b.p, close), f = ClassAbilities.distance(d, b.p, far);
            double want = lv >= 60 ? 1.15 : lv >= 30 ? 1.10 : 1.0;
            check("弓箭手距離 Lv." + lv, near(n, 1) < 1e-6 && near(f, want) < 1e-6, f("近 x%.2f 遠 x%.2f", n, f));
        }, a -> { }, 2);
        // 射 100 箭看省了幾支
        for (int lv : new int[] {30, 45}) {
            Arena a = arena("省箭");
            a.endless = true;
            a.limit = 2300;
            a.setup = x -> { bot(x, "ARCHER", lv); target(x, 6); };
            a.tick = x -> x.mobs.get(0).setHealth(1024);
            a.end = x -> {
                Bot b = x.bots.get(0);
                int left = b.p.getInventory().countItem(Items.ARROW), used = 320 - left;
                double save = 1 - used / (double) Math.max(1, b.shots);
                check("弓箭手省箭 Lv." + lv, b.shots > 60 && (lv < 45 ? Math.abs(save) < 0.05 : save > 0.06 && save < 0.36), f("射 %d、用掉 %d (省 %.0f%%)", b.shots, used, save * 100));
            };
        }
        if (RpgSetting.get().magicMode()) one("範圍法術", a -> {
            Bot b = bot(a, "MAGE", 60);
            b.brain = null;
            double[] got = new double[8];
            for (int i = 0; i < 8; i++) {
                Mob m = target(a, 3 + i);
                float before = m.getHealth();
                m.hurt(b.p.damageSources().indirectMagic(b.p, b.p), 20);
                got[i] = before - m.getHealth();
            }
            check("範圍法術第 5 隻起減半", near(got[4] / got[3], 0.5) < 0.3 && got[7] < got[0] * 0.8, java.util.Arrays.toString(got));
        }, a -> { }, 2);
        if (RpgSetting.get().magicMode()) for (int lv : new int[] {1, 15, 30, 45, 60}) {
            double[] m0 = new double[1];
            one("法師", a -> {
                Bot b = bot(a, "MAGE", lv);
                b.brain = null;
                PlayerRpgData d = RpgService.data(b.p);
                d.resetStats();
                d.setPlayerClass("NONE");
                AttributeUpdater.reapply(b.p);
                double none = SimMods.max(b);
                d.setPlayerClass("MAGE");
                AttributeUpdater.reapply(b.p);
                double max = SimMods.max(b);
                SimMods.mana(b, 0);
                Mob m = mob(a, "minecraft:zombie", 1, 0, -4);
                m.setNoAi(true);
                m.hurt(b.p.damageSources().playerAttack(b.p), 5000);
                double got = SimMods.mana(b), want = lv >= 45 ? max * 0.10 : 0;
                check("法師魔力與擊殺回魔 Lv." + lv, max >= none + (lv >= 15 ? 50 : 0) && near(got, want) < 1.5, f("魔力 %.0f→%.0f、擊殺 +%.1f", none, max, got));
            }, a -> { }, 2);
        }
    }

    private static void guns() {
        if (RpgSetting.get().gunMode()) for (int lv : new int[] {15, 30, 60}) one("神槍手", a -> {
            Bot b = bot(a, "GUNNER", lv);
            b.brain = null;
            SimMods.magazine(b, 5);
            Mob m = mob(a, "minecraft:zombie", 1, 0, -4);
            m.setNoAi(true);
            m.hurt(b.p.damageSources().playerAttack(b.p), 5000);
            int got = SimMods.magazine(b);
            check("神槍手擊殺補彈 Lv." + lv, lv >= 30 ? got >= 9 && got <= 11 : got == 5, "5 → " + got);
        }, a -> { }, 2);
    }

    /** 守護者與牧師。 */
    private static void support() {
        for (int lv : LEVELS) one("守護減傷", a -> {
            Bot g = bot(a, "GUARDIAN", lv);
            Mob m = target(a, -4);
            PlayerRpgData d = RpgService.data(g.p);
            d.setStat("AGI", 0);
            g.p.getInventory().clearContent();
            d.setPlayerClass("NONE");
            AttributeUpdater.reapply(g.p);
            double none = 0, own = 0;
            double keep = ClassAbilities.ownReduction(g.p, true);
            d.setPlayerClass("GUARDIAN");
            AttributeUpdater.reapply(g.p);
            keep = ClassAbilities.ownReduction(g.p, true) / keep;
            double want = (1 - (lv >= 45 ? 0.20 : 0.12)) * 0.9;
            check("守護者單人減傷 Lv." + lv, near(keep, want) < 1e-6, f("受傷 x%.3f", keep));
        }, a -> { }, 2);
        for (double dist : new double[] {0, 7, 10, 20}) for (int lv : new int[] {15, 30, 60}) one("分擔", a -> {
            Bot v = bot(a, "WARRIOR", lv), g = bot(a, "GUARDIAN", lv);
            for (Bot b : a.bots) { RpgService.data(b.p).setStat("AGI", 0); b.p.getInventory().clearContent(); AttributeUpdater.reapply(b.p); b.p.setHealth(b.p.getMaxHealth()); b.brain = null; }
            Mob m = target(a, 6);
            v.p.moveTo(a.pos.x, a.pos.y, a.pos.z);
            g.p.moveTo(a.pos.x - dist, a.pos.y, a.pos.z);
            double alone = hurt(v, m, 4);
            Sim.party(a);
            float gh = g.p.getHealth();
            double with = hurt(v, m, 4), lost = gh - g.p.getHealth();
            boolean active = lv >= 30 && dist <= 8;
            double share = lv >= 60 ? 0.30 : 0.20, cap = 0.10 * ClassAbilities.standardHealth(g.p);
            double want = active ? Math.min(alone * share, cap) : 0;
            check("守護者分擔 Lv." + lv + " 距離 " + (int) dist, near(alone - with, want) < 0.06 && near(lost, want * (lv >= 45 ? 0.80 : 0.88)) < 0.08,
                    f("隊友 %.2f→%.2f，守護者 -%.2f", alone, with, lost));
        }, a -> { }, 2);
        // 四個守護者 + 1：只有一個人扛，不會互相套娃；互打也不會無限迴圈
        one("多守護者", a -> {
            Bot v = bot(a, "ARCHER", 60);
            for (int i = 0; i < 4; i++) bot(a, "GUARDIAN", 60);
            Mob m = target(a, 6);
            for (Bot b : a.bots) { b.brain = null; RpgService.data(b.p).setStat("AGI", 0); AttributeUpdater.reapply(b.p); b.p.setHealth(b.p.getMaxHealth()); b.p.moveTo(a.pos.x, a.pos.y, a.pos.z); }
            Sim.party(a);
            float[] h = new float[5];
            for (int i = 0; i < 5; i++) h[i] = a.bots.get(i).p.getHealth();
            v.p.invulnerableTime = 0;
            v.p.hurt(v.p.damageSources().mobAttack(m), 30);
            int carried = 0;
            for (int i = 1; i < 5; i++) if (a.bots.get(i).p.getHealth() < h[i] - 0.01) carried++;
            check("4 守護者：一下只有 1 人分擔", carried == 1, carried + " 人");
            double[] g = new double[5];
            for (int i = 0; i < 5; i++) { a.bots.get(i).guarded = 0; }
            for (int n = 0; n < 40; n++) { v.p.invulnerableTime = 0; v.p.setHealth(v.p.getMaxHealth()); v.p.hurt(v.p.damageSources().mobAttack(m), 30); }
            double std = ClassAbilities.standardHealth(v.p), max = 0;
            for (int i = 1; i < 5; i++) max = Math.max(max, a.bots.get(i).guarded);
            check("同一秒 40 下：每個守護者最多扛標準血 20%", max <= std * 0.2 + 1e-3, f("最多 %.1f / 標準 %.0f", max, std));
            Bot g1 = a.bots.get(1);
            float before = g1.p.getHealth();
            hurt(g1, m, 30);
            check("守護者被打時由別的守護者分擔，沒有迴圈", g1.p.isAlive(), "");
        }, a -> { }, 2);
        one("停扛", a -> {
            Bot v = bot(a, "ARCHER", 60), g = bot(a, "GUARDIAN", 60);
            Mob m = target(a, 6);
            for (Bot b : a.bots) { b.brain = null; b.p.moveTo(a.pos.x, a.pos.y, a.pos.z); }
            Sim.party(a);
            double stop = RpgSetting.get().ability("guard_stop") * g.p.getMaxHealth();
            g.p.setHealth((float) stop + 0.5F);
            for (int n = 0; n < 5; n++) hurt(v, m, 60);
            check("守護者不會因分擔死亡，剩 30% 停止", g.p.getHealth() >= stop - 0.01, f("血 %.1f / 線 %.1f", g.p.getHealth(), stop));
        }, a -> { }, 2);
        // 舉盾反彈：10 隻
        Arena shield = arena("反彈");
        shield.endless = true;
        shield.limit = 600;
        shield.setup = a -> {
            Bot g = bot(a, "GUARDIAN", 60);
            g.p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND, enchant(new ItemStack(Items.SHIELD), net.minecraft.world.item.enchantment.Enchantments.UNBREAKING, 0));
            g.p.moveTo(a.pos.x, a.pos.y, a.pos.z);
            g.brain = b -> { Mob t = b.arena.mobs.stream().filter(LivingEntity::isAlive).findFirst().orElse(null); if (t != null) look(b.p, t.getEyePosition()); if (!b.p.isUsingItem()) b.p.startUsingItem(InteractionHand.OFF_HAND); b.p.setHealth(b.p.getMaxHealth()); };
            for (int i = 0; i < 10; i++) mob(a, "minecraft:zombie", 60, -3 + i * 0.6, 4);
        };
        shield.end = a -> {
            double perMob = a.bots.get(0).dealt / 10 / 30;
            double hp = a.mobHealth / 10;
            check("舉盾被 10 隻圍毆 30 秒：反彈不會變成主力輸出", perMob * 60 < hp * 1.2, f("反彈總共 %.0f，每隻每秒 %.2f (怪血 %.0f)，打死 %d 隻", a.bots.get(0).dealt, perMob, hp, a.mobs.stream().filter(m -> !m.isAlive()).count()));
        };
        // 牧師每 2 秒補一次；兩個牧師不疊；60 級一次兩人
        for (int lv : LEVELS) for (int priests = 1; priests <= 3; priests += 2) {
            int pn = priests;
            double[] start = new double[1];
            Arena a = arena("牧師");
            a.endless = true;
            a.limit = 201;
            a.setup = x -> {
                Bot v = bot(x, "WARRIOR", lv);
                for (int i = 0; i < pn; i++) bot(x, "PRIEST", lv);
                for (Bot b : x.bots) b.brain = null;
                v.p.moveTo(x.pos.x, x.pos.y, x.pos.z);
                for (int i = 1; i <= pn; i++) x.bots.get(i).p.moveTo(x.pos.x + 3, x.pos.y, x.pos.z);
                v.p.getFoodData().setFoodLevel(10);
                v.p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
                v.p.setHealth(100);
                start[0] = 100;
                Sim.party(x);
            };
            a.tick = x -> { for (Bot b : x.bots) ClassAbilities.markCombat(b.p); };
            a.end = x -> {
                Bot v = x.bots.get(0), p = x.bots.get(1);
                double got = v.p.getHealth() - start[0], each = ClassAbilities.healAmount(p.p);
                v.p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
                check(pn + " 個牧師 Lv." + lv + " 10 秒補血", got >= each * 4 - 0.1 && got <= each * 5.05 + 1, f("共 +%.1f，每次 %.2f (標準血 %.0f 的 %.1f%%)", got, each, ClassAbilities.standardHealth(p.p), each / ClassAbilities.standardHealth(p.p) * 100));
            };
        }
        for (int lv : new int[] {30, 45}) one("瀕死", a -> {
            Bot v = bot(a, "WARRIOR", lv), p = bot(a, "PRIEST", lv);
            for (Bot b : a.bots) { b.brain = null; b.p.moveTo(a.pos.x, a.pos.y, a.pos.z); }
            Mob m = target(a, 6);
            RpgService.data(v.p).setStat("AGI", 0);
            AttributeUpdater.reapply(v.p);
            Sim.party(a);
            v.p.setHealth(v.p.getMaxHealth() * 0.25F);
            v.p.invulnerableTime = 0;
            v.p.hurt(v.p.damageSources().mobAttack(m), 6);
            double first = v.p.getHealth() / v.p.getMaxHealth();
            v.p.setHealth(v.p.getMaxHealth() * 0.1F);
            v.p.invulnerableTime = 0;
            v.p.hurt(v.p.damageSources().mobAttack(m), 0.5F);
            double second = v.p.getHealth() / v.p.getMaxHealth();
            check("牧師瀕死急救 Lv." + lv, lv >= 45 ? first > 0.3 && second < 0.11 : first < 0.26, f("第一次後 %.0f%%、一分鐘內第二次 %.0f%%", first * 100, second * 100));
        }, a -> { }, 2);
        if (RpgSetting.get().magicMode()) for (int lv : new int[] {1, 15, 60}) {
            String[] cls = {"WARRIOR", "PRIEST"};
            double[] got = new double[2];
            Arena[] as = new Arena[2];
            for (int i = 0; i < 2; i++) {
                int n = i;
                Arena a = as[i] = arena("補血法術");
                a.endless = true;
                a.limit = 220;
                a.setup = x -> {
                    Bot b = bot(x, cls[n], lv), mate = bot(x, "WARRIOR", lv);
                    SimMods.mage(b);
                    b.brain = mate.brain = null;
                    b.p.moveTo(x.pos.x, x.pos.y, x.pos.z);
                    mate.p.moveTo(x.pos.x + 1.5, x.pos.y, x.pos.z);
                    Sim.party(x);
                    for (Bot q : x.bots) q.p.getFoodData().setFoodLevel(10);
                    mate.p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
                    mate.p.setHealth(4);
                    SimMods.castOn(b, "cloud_of_regeneration", 3);
                };
                a.end = x -> {
                    got[n] = x.bots.get(1).healed;
                    x.bots.get(1).p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(20);
                    if (n == 1) check("牧師補血法術 Lv." + lv, lv >= 15 ? near(got[1] / got[0], 1.4) < 0.06 : near(got[1] / got[0], 1) < 0.06, f("一般 %.1f、牧師 %.1f", got[0], got[1]));
                };
            }
        }
    }

    private static int nibble(net.minecraft.world.entity.projectile.FishingHook hook) {
        try {
            var f = net.minecraft.world.entity.projectile.FishingHook.class.getDeclaredField("nibble");
            f.setAccessible(true);
            return f.getInt(hook);
        } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }

    private static void focus(Bot b, String job, int lv) {
        PlayerRpgData d = RpgService.data(b.p);
        d.setFocus(job);
        for (String j : RpgRules.JOBS) d.setLifeXp(j, 0);
        d.setLifeXp(job, RpgSetting.get().jobThreshold(lv));
        AttributeUpdater.reapply(b.p);
    }

    private static int breakMany(Bot b, net.minecraft.world.level.block.state.BlockState st, net.minecraft.world.item.Item drop, int n) {
        BlockPos pos = b.p.blockPosition().offset(2, 0, 0);
        int got = 0;
        for (int i = 0; i < n; i++) {
            if (st.getBlock() instanceof CropBlock) level.setBlockAndUpdate(pos.below(), Blocks.FARMLAND.defaultBlockState());
            level.setBlock(pos, st, 2);
            b.p.gameMode.destroyBlock(pos);
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3))) { if (e.getItem().is(drop)) got += e.getItem().getCount(); e.discard(); }
        }
        return got;
    }

    private static void life() {
        one("料理判定", a -> {
            Bot b = bot(a, "WARRIOR", 60);
            var all = LifeService.dishes(level);
            java.util.Map<String, Integer> by = new java.util.TreeMap<>();
            for (var i : all) by.merge(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(i).getNamespace(), 1, Integer::sum);
            check("森羅物語的料理會自動判定", !ModCompat.isLoaded("kaleidoscope_cookery") || by.getOrDefault("kaleidoscope_cookery", 0) > 20, by.toString());
            focus(b, "CHEF", 0);
            cmd(b.p, "rpg admin setjob @s miner 35");
            cmd(b.p, "rpg admin setjob @s CHEF 35");
            PlayerRpgData d = RpgService.data(b.p);
            check("管理指令設定副職等級", RpgSetting.get().jobLevel(d, "CHEF") == 35 && RpgSetting.get().jobLevel(d, "MINER") == 20, "專精廚師 35、非專精礦工 " + RpgSetting.get().jobLevel(d, "MINER"));
        }, a -> { }, 2);
        for (int lv : new int[] {0, 10, 20, 30, 40, 50}) {
            one("廚師", a -> {
                Bot b = bot(a, "WARRIOR", 60), mate = bot(a, "WARRIOR", 60), far = bot(a, "WARRIOR", 60);
                for (Bot x : a.bots) { x.brain = null; x.p.moveTo(a.pos.x, a.pos.y, a.pos.z); }
                far.p.moveTo(a.pos.x + 20, a.pos.y, a.pos.z);
                Sim.party(a);
                focus(b, "CHEF", lv);
                LifeService.clearCooldowns();
                float max = b.p.getMaxHealth();
                ItemStack food = new ItemStack(Items.RABBIT_STEW);
                var fp = food.get(net.minecraft.core.component.DataComponents.FOOD);
                boolean plain = LifeService.isDish(level, new ItemStack(Items.BREAD));
                LifeService.onEat(b.p, food, fp);
                var heal = b.p.getEffect(ModEffects.DISH_HEAL);
                var hp = b.p.getEffect(ModEffects.DISH_HEALTH);
                double h = heal == null ? 0 : heal.getAmplifier() + 1, x = hp == null ? 0 : hp.getAmplifier() + 1;
                double wantHeal = lv >= 50 ? 25 : lv >= 40 ? 20 : lv >= 10 ? 15 : 0, wantHp = lv >= 50 ? 15 : lv >= 20 ? 10 : 0;
                check("廚師吃料理 Lv." + lv, !plain && near(h, wantHeal * LifeService.quality(fp)) < 0.6 && near(x, wantHp * LifeService.quality(fp)) < 0.6 && b.p.getMaxHealth() >= max,
                        f("回 %.0f%%、上限 +%.0f%% (%d 秒)，血上限 %.0f→%.0f，麵包算料理=%b", h, x, hp == null ? 0 : hp.getDuration() / 20, max, b.p.getMaxHealth(), plain));
                LifeService.clearCooldowns();
                ItemStack pot = new ItemStack(Items.RABBIT_STEW);
                b.p.setItemInHand(InteractionHand.MAIN_HAND, pot);
                boolean ok = LifeService.serve(b.p, pot);
                check("廚師上菜 Lv." + lv, ok == (lv >= 30) && mate.p.hasEffect(ModEffects.DISH_HEAL) == ok && !far.p.hasEffect(ModEffects.DISH_HEAL), "上菜=" + ok);
                boolean twice = LifeService.serve(b.p, new ItemStack(Items.RABBIT_STEW));
                check("上菜有冷卻 Lv." + lv, !twice, "");
            }, a -> { }, 2);
            one("礦工", a -> {
                Bot b = bot(a, "WARRIOR", 60);
                b.brain = null;
                b.p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
                focus(b, "MINER", lv);
                double speed = b.p.getAttributeValue(Attributes.BLOCK_BREAK_SPEED);
                for (int i = 0; i < 3; i++) level.setBlock(b.p.blockPosition().offset(-5, i, 0), Blocks.DIAMOND_ORE.defaultBlockState(), 2);
                double xp = RpgService.data(b.p).getLifeXp("MINER");
                int got = breakMany(b, Blocks.DIAMOND_ORE.defaultBlockState(), Items.DIAMOND, 400);
                double ws = lv >= 50 ? 1.2 : lv >= 10 ? 1.1 : 1.0, we = lv >= 40 ? 0.2 : lv >= 20 ? 0.1 : 0;
                double gained = RpgService.data(b.p).getLifeXp("MINER") - xp;
                check("礦工 Lv." + lv, near(speed, ws) < 1e-6 && near(got / 400.0 - 1, we) < 0.07 && (lv == 50 ? gained == 0 : gained > 0), f("挖速 x%.2f、400 顆礦掉 %d 顆、經驗 +%.0f", speed, got, gained));
            }, a -> { }, 2);
            one("農夫", a -> {
                Bot b = bot(a, "WARRIOR", 60);
                b.brain = null;
                focus(b, "FARMER", lv);
                int n = 1500;
                // 收成會加經驗，固定等級
                double base = RpgSetting.get().jobThreshold(lv);
                int got = 0;
                for (int i = 0; i < 30; i++) { RpgService.data(b.p).setLifeXp("FARMER", base); got += breakMany(b, ((CropBlock) Blocks.WHEAT).getStateForAge(7), Items.WHEAT, 50); }
                double bump = lv >= 50 ? 0.10 : lv >= 30 ? 0.05 : 0;
                double want = 1 + 4 * bump + (1 - bump) * lv * 0.01;
                check("農夫收成 Lv." + lv, near(got / (double) n, want) < 0.09, f("平均 %.2f 份 (應為 %.2f)", got / (double) n, want));
            }, a -> { }, 2);
        }
        for (int lv : new int[] {0, 20, 50}) {
            int[] c = new int[2];
            double[] xp = new double[1];
            Arena a = arena("漁夫");
            a.endless = true;
            a.limit = 20 * 60 * 8;
            a.setup = x -> {
                Bot b = bot(x, "WARRIOR", 60);
                focus(b, "FISHER", lv);
                b.p.setItemInHand(InteractionHand.MAIN_HAND, enchant(new ItemStack(Items.FISHING_ROD), net.minecraft.world.item.enchantment.Enchantments.UNBREAKING, 0));
                b.p.moveTo(x.pos.x, x.pos.y, x.pos.z);
                for (BlockPos q : BlockPos.betweenClosed(at(x, -7, -3, 2), at(x, 7, -1, 16))) level.setBlock(q, Blocks.WATER.defaultBlockState(), 2);
                xp[0] = RpgService.data(b.p).getLifeXp("FISHER");
                b.brain = z -> {
                    look(z.p, z.arena.pos.add(0, 1.2, 9));
                    if (z.p.fishing == null) { if (z.nextUse <= z.arena.time) { z.p.gameMode.useItem(z.p, level, z.p.getMainHandItem(), InteractionHand.MAIN_HAND); z.nextUse = z.arena.time + 10; } }
                    else if (nibble(z.p.fishing) > 0) {
                        z.p.gameMode.useItem(z.p, level, z.p.getMainHandItem(), InteractionHand.MAIN_HAND);
                        z.nextUse = z.arena.time + 10;
                        c[0]++;
                    }
                };
            };
            a.end = x -> check("漁夫釣魚 8 分鐘 Lv." + lv, c[0] > 5, f("釣到 %d 次，平均 %.1f 秒一次，經驗 +%.0f", c[0], 480.0 / Math.max(1, c[0]), RpgService.data(x.bots.get(0).p).getLifeXp("FISHER") - xp[0]));
        }
    }

    // ------------------------------------------------------------------ 打怪
    static final String[] CLASSES = {"WARRIOR", "ASSASSIN", "GUARDIAN", "ARCHER", "MAGE", "GUNNER", "PRIEST"};

    static void fight(String name, String[] cls, int lv, Consumer<Arena> spawn, int seconds) {
        Arena a = arena(name);
        a.limit = seconds * 20;
        a.setup = x -> {
            for (String c : cls) bot(x, c, lv);
            if (cls.length > 1) Sim.party(x);
            spawn.accept(x);
        };
        a.tick = x -> { if (x.time % 40 == 0) for (Mob m : x.mobs) if (m.isAlive() && m.getTarget() == null) x.bots.stream().filter(b -> b.p.isAlive()).findFirst().ifPresent(b -> anger(m, b.p)); };
        a.end = x -> result(x, lv);
    }

    static void result(Arena x, int lv) {
        int alive = (int) x.mobs.stream().filter(LivingEntity::isAlive).count();
        double left = x.mobs.stream().filter(LivingEntity::isAlive).mapToDouble(Mob::getHealth).sum();
        StringBuilder s = new StringBuilder();
        for (Bot b : x.bots) {
            double std = ClassAbilities.standardHealth(b.p);
            s.append(f("\t%s:%s dps%.1f 受傷%.2f血/%.0f秒 補%.2f血 扛%.2f血 最低%.0f%%", b.cls, b.diedAt >= 0 ? "死@" + b.diedAt / 20 : "活", b.dealt / Math.max(1, (b.diedAt >= 0 ? b.diedAt : x.time) / 20.0),
                    b.taken / std, x.time / 20.0, b.healed / std, b.guarded / std, b.lowest * 100));
        }
        long dead = x.bots.stream().filter(b -> b.diedAt >= 0).count();
        out(f("戰鬥\t%s\tLv%d\t%s\t%.0f秒\t死%d\t怪剩%d(%.0f%%)", x.name, lv, alive == 0 ? "贏" : dead == x.bots.size() ? "輸" : "超時", x.time / 20.0, dead, alive, 100 * left / Math.max(1, x.mobHealth)) + s);
    }

    private static boolean usable(String c) { return RpgSetting.get().isActiveClass(c); }

    private static final int REPEAT = Integer.getInteger("mmorpgcore.repeat", 3);

    private static void solo() {
        for (boolean gun : new boolean[] {false, true}) for (int lv : LEVELS) for (int half = 0; half < 2; half++) {
            int h = half;
            BATCHES.add(() -> {
                for (String c : CLASSES) {
                    if (!usable(c) || c.equals("GUNNER") != gun) continue;
                    for (int r = 0; r < REPEAT; r++) {
                        if (h == 0 || gun) {
                            fight("單挑殭屍", new String[] {c}, lv, a -> mob(a, "minecraft:zombie", lv, 0, 6), 60);
                            fight("殭屍x3", new String[] {c}, lv, a -> { for (int k = 0; k < 3; k++) mob(a, "minecraft:zombie", lv, k * 2 - 2, 7); }, 60);
                        }
                        if (h == 1 && !gun || h == 0 && gun) {
                            fight("穿裝殭屍", new String[] {c}, lv, a -> geared(a, false, lv, 0, 6), 90);
                            fight("穿裝骷髏弓", new String[] {c}, lv, a -> geared(a, true, lv, 0, 10), 90);
                        }
                    }
                }
            });
        }
    }

    /** 站著不動的靶打 60 秒：各職業的持續輸出 (法師會用完魔力、弓箭與槍不受彈藥限制)。 */
    private static void dps() {
        for (boolean gun : new boolean[] {false, true}) BATCHES.add(() -> {
            for (int lv : LEVELS) for (String c : CLASSES) {
                if (!usable(c) || c.equals("GUNNER") != gun) continue;
                for (int r = 0; r < 2; r++) {
                    boolean geared = r == 1;
                    Arena a = arena(geared ? "持續輸出 穿裝靶" : "持續輸出 靶");
                    a.endless = true;
                    a.limit = 60 * 20;
                    a.setup = x -> {
                        bot(x, c, lv);
                        Mob m = geared ? geared(x, false, lv, 0, 6) : mob(x, "minecraft:zombie", lv, 0, 6);
                        m.setNoAi(true);
                        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024);
                    };
                    a.tick = x -> x.mobs.get(0).setHealth(x.mobs.get(0).getMaxHealth());
                    a.end = x -> result(x, lv);
                }
            }
        });
    }

    static final String[][] TEAMS = {
        {"WARRIOR", "ASSASSIN", "ARCHER", "MAGE", "WARRIOR"}, // 沒坦沒補
        {"GUARDIAN", "ASSASSIN", "ARCHER", "MAGE", "WARRIOR"},
        {"WARRIOR", "PRIEST", "ARCHER", "MAGE", "ASSASSIN"},
        {"GUARDIAN", "PRIEST", "WARRIOR", "ARCHER", "MAGE"}, // 標準隊
        {"GUARDIAN", "PRIEST"}, {"GUARDIAN", "ARCHER"}, {"PRIEST", "WARRIOR"},
        {"GUARDIAN", "GUARDIAN", "GUARDIAN", "GUARDIAN", "PRIEST"},
        {"GUARDIAN", "PRIEST", "PRIEST", "PRIEST", "WARRIOR"},
    };

    static String name(String[] t) {
        StringBuilder s = new StringBuilder();
        for (String c : t) s.append(RpgSetting.get().className(c).charAt(0));
        return s.toString();
    }

    private static void party() {
        String[] foes = {"minecraft:warden", "minecraft:wither", "swarm", "geared"};
        for (int lv : new int[] {30, 60}) for (String foe : foes) BATCHES.add(() -> {
            for (String[] t : TEAMS) for (int r = 0; r < 2; r++) fight(foe.replace("minecraft:", "") + " " + name(t), t, lv, a -> {
                if (foe.equals("swarm")) for (int k = 0; k < 4 * t.length; k++) mob(a, k % 3 == 2 ? "minecraft:skeleton" : "minecraft:zombie", lv, k % 10 - 5, 8 + k / 10 * 2);
                else if (foe.equals("geared")) for (int k = 0; k < 2 * t.length; k++) geared(a, k % 3 == 2, lv, k - t.length, 9);
                else mob(a, foe, lv, 0, 9);
            }, 240);
        });
    }

    /** 守護者與牧師的極端組合：怪站在中間一直打同一個人，看分擔與補血。 */
    private static void guard() {
        String[][] t = {{"ARCHER"}, {"GUARDIAN"}, {"ARCHER", "GUARDIAN"}, {"ARCHER", "PRIEST"}, {"ARCHER", "GUARDIAN", "PRIEST"}, {"ARCHER", "GUARDIAN", "GUARDIAN", "GUARDIAN", "PRIEST"},
            {"ARCHER", "GUARDIAN", "PRIEST", "PRIEST", "PRIEST"}};
        for (int lv : new int[] {30, 60}) for (int foes : new int[] {1, 3}) BATCHES.add(() -> {
            for (String[] team : t) for (int r = 0; r < 2; r++) {
                Arena a = arena(foes + " 隻殭屍打 " + name(team));
                a.endless = true;
                a.limit = 120 * 20;
                a.setup = x -> {
                    for (String c : team) { Bot b = bot(x, c, lv); b.brain = null; }
                    for (int i = 0; i < x.bots.size(); i++) x.bots.get(i).p.moveTo(x.pos.x + (i == 0 ? 0 : 4), x.pos.y, x.pos.z - 2 + i);
                    x.bots.get(0).p.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
                    if (team.length > 1) Sim.party(x);
                    for (int k = 0; k < foes; k++) mob(x, "minecraft:zombie", lv, k - 1, 3);
                };
                a.tick = x -> { for (Mob m : x.mobs) if (x.bots.get(0).p.isAlive()) m.setTarget(x.bots.get(0).p); else x.time = x.limit; };
                a.end = x -> { x.bots.get(0).p.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(0); result(x, lv); };
            }
        });
    }

    static final String[] SMALL = {"minecraft:spider", "minecraft:creeper", "minecraft:enderman", "minecraft:blaze", "minecraft:wither_skeleton", "minecraft:piglin_brute", "minecraft:hoglin", "minecraft:vindicator", "minecraft:ravager",
        "block_factorys_bosses:flaming_skeleton_guard_sword", "block_factorys_bosses:flaming_skeleton_guard_fireball", "block_factorys_bosses:frozen_skeleton", "block_factorys_bosses:soul_skeleton", "block_factorys_bosses:soul_knight_wither_skeleton", "block_factorys_bosses:crossbow_pirate", "block_factorys_bosses:pirate_rook", "block_factorys_bosses:pirate_captain",
        "cataclysm:deepling", "cataclysm:deepling_brute", "cataclysm:koboleton", "cataclysm:draugr", "cataclysm:elite_draugr", "cataclysm:royal_draugr", "cataclysm:ignited_revenant", "cataclysm:ignited_berserker", "cataclysm:the_watcher", "cataclysm:endermaptera", "cataclysm:urchinkin", "cataclysm:cindaria", "cataclysm:amethyst_crab", "cataclysm:kobolediator", "cataclysm:wadjet", "cataclysm:aptrgangr", "cataclysm:coralssus", "cataclysm:the_prowler", "cataclysm:ender_golem"};
    static final String[] BOSS = {"block_factorys_bosses:underworld_knight", "block_factorys_bosses:yeti", "block_factorys_bosses:sandworm", "block_factorys_bosses:infernal_dragon", "block_factorys_bosses:kraken",
        "cataclysm:netherite_monstrosity", "cataclysm:ignis", "cataclysm:ender_guardian", "cataclysm:the_harbinger", "cataclysm:the_leviathan", "cataclysm:ancient_remnant", "cataclysm:maledictus", "cataclysm:scylla"};

    private static void mobs() {
        for (int lv : new int[] {20, 60}) for (int part = 0; part < 2; part++) {
            int q = part;
            BATCHES.add(() -> {
                for (int i = q; i < SMALL.length; i += 2) {
                    String id = SMALL[i];
                    if (!exists(id)) continue;
                    for (int r = 0; r < 2; r++) fight(id, new String[] {r == 0 ? "WARRIOR" : "ARCHER"}, lv, a -> mob(a, id, lv, 0, 7), 90);
                }
            });
        }
        for (int lv : new int[] {40, 60}) for (int part = 0; part < 2; part++) {
            int q = part;
            BATCHES.add(() -> {
                for (int i = q; i < BOSS.length; i += 2) {
                    String id = BOSS[i];
                    if (!exists(id)) continue;
                    fight(id, TEAMS[0], lv, a -> mob(a, id, lv, 0, 9), 300);
                    fight(id, TEAMS[3], lv, a -> mob(a, id, lv, 0, 9), 300);
                }
            });
        }
    }

    private static boolean exists(String id) {
        boolean ok = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.containsKey(net.minecraft.resources.ResourceLocation.parse(id));
        if (ok) ok = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.get(net.minecraft.resources.ResourceLocation.parse(id)).create(level) instanceof Mob;
        if (!ok) out("沒有這種怪 " + id);
        return ok;
    }

    /** 用伺服器備份裡真正的玩家檔測試 1.x → 2.0：savetest/orig 是解壓出來的副本。 */
    private static void save() {
        one("舊存檔", a -> {
            Bot b = bot(a, "WARRIOR", 1);
            java.io.File[] files = new java.io.File("../../savetest/orig/world/playerdata").listFiles((d, n) -> n.endsWith(".dat"));
            RpgSetting s = RpgSetting.get();
            var ops = level.registryAccess().createSerializationContext(net.minecraft.nbt.NbtOps.INSTANCE);
            for (java.io.File file : files) {
                try {
                    var tag = net.minecraft.nbt.NbtIo.readCompressed(file.toPath(), net.minecraft.nbt.NbtAccounter.unlimitedHeap())
                            .getCompound("neoforge:attachments").get("mmorpgcore:player_rpg_data");
                    PlayerRpgData old = PlayerRpgData.CODEC.parse(ops, tag).getOrThrow();
                    PlayerRpgData d = PlayerRpgData.CODEC.parse(ops, tag).getOrThrow();
                    String who = file.getName().substring(0, 8);
                    b.p.setData(com.mmorpgcore.data.ModAttachments.PLAYER_DATA, d);
                    RpgService.migrate(b.p);
                    AttributeUpdater.reapply(b.p);
                    int before = old.getStatusPoints() + old.spentPoints();
                    boolean prof = List.of("MELEE", "RANGED", "MAGIC", "CRAFT_LIFE").stream().allMatch(k -> old.getProficiencyExp(k) == d.getProficiencyExp(k));
                    check("升級 " + who, d.getLevel() == old.getLevel() && d.getXp() == old.getXp() && d.getStatusPoints() == before && d.spentPoints() == 0
                            && d.getPlayerClass().equals("NONE") && d.getFocus().equals("NONE") && d.getRace().equals(old.getRace()) && prof
                            && d.getEatenFoods().equals(old.getEatenFoods()) && d.getVersion() == 2,
                            f("Lv.%d %s/%s 點數 %d→%d (應有 %d)、生活熟練 %.0f", old.getLevel(), old.getRace(), old.getPlayerClass(), before, d.getStatusPoints(), s.totalPointsForLevel(old.getLevel()), old.getProficiencyExp("CRAFT_LIFE")));
                    // 選主職、副職
                    d.setPlayerClass("GUARDIAN");
                    LifeService.chooseFocus(b.p, "FARMER");
                    d.setStat("VIT", 10);
                    d.setStatusPoints(d.getStatusPoints() - 10);
                    double want = Math.floor((s.profLevel(old.getProficiencyExp("CRAFT_LIFE")) + 0.0) * 50 / s.profMaxLevel());
                    check("生活熟練換成農夫 " + who, d.hasIdentity() && s.jobLevel(d, "FARMER") >= want && d.getProficiencyExp("CRAFT_LIFE") == 0,
                            f("生活 Lv.%d → 農夫 Lv.%d", s.profLevel(old.getProficiencyExp("CRAFT_LIFE")), s.jobLevel(d, "FARMER")));
                    // 存檔再讀，不會又退一次
                    PlayerRpgData again = PlayerRpgData.CODEC.parse(ops, PlayerRpgData.CODEC.encodeStart(ops, d).getOrThrow()).getOrThrow();
                    b.p.setData(com.mmorpgcore.data.ModAttachments.PLAYER_DATA, again);
                    RpgService.migrate(b.p);
                    check("重新登入不會再退點 " + who, again.getPlayerClass().equals("GUARDIAN") && again.getStat("VIT") == 10 && again.getStatusPoints() == before - 10
                            && again.getLifeXp("FARMER") == d.getLifeXp("FARMER") && again.getFocus().equals("FARMER"), "");
                } catch (java.io.IOException e) { throw new RuntimeException(e); }
            }
        }, a -> { }, 2);
    }
}
