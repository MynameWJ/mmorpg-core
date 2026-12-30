package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.event.RpgEventHandlers;
import com.mmorpgcore.logic.BurstLimit;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.ToDoubleBiFunction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;

/** 測試用：七咒模組 (Enigmatic Legacy+) 每一件道具，同樣條件下「有」和「沒有」各做一次，跟作者寫的倍率比。sim part = relic。 */
final class RelicTest {
    private RelicTest() {}

    static final String EL = "enigmaticlegacyplus:";

    // ------------------------------------------------------------------ 準備
    static Bot who(Arena a, String cls, int lv) {
        Bot b = bot(a, cls, lv);
        cmd(b.p, "curios clear @s");
        cmd(b.p, "curios reset @s");
        for (String s : new String[] {"scroll", "spellstone", "charm", "charm"}) cmd(b.p, "curios add " + s + " @s 1");
        PlayerRpgData d = RpgService.data(b.p);
        d.setStat("AGI", 0);
        AttributeUpdater.reapply(b.p);
        b.brain = null;
        suffer(b.p, 10_000_000L, 0L);
        return b;
    }

    /** 戴戒指的時間：100% 才能用深淵道具。 */
    static Object enigma(ServerPlayer p) {
        try {
            Object holder = Class.forName("auviotre.enigmatic.legacy.registries.EnigmaticAttachments").getField("ENIGMATIC_DATA").get(null);
            return p.getData((java.util.function.Supplier<net.neoforged.neoforge.attachment.AttachmentType<Object>>) holder);
        } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }
    static void set(ServerPlayer p, String method, Class<?> type, Object v) {
        try { Object d = enigma(p); d.getClass().getMethod(method, type).invoke(d, v); } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }
    static void suffer(ServerPlayer p, long with, long without) {
        set(p, "setTimeWithCurses", long.class, with);
        set(p, "setTimeWithoutCurses", long.class, without);
    }

    static void wear(Bot b, String slot, int i, String item) { cmd(b.p, "curios replace " + slot + " " + i + " @s with " + EL + item); }
    static void ring(Bot b) { wear(b, "ring", 0, "cursed_ring"); }
    static Consumer<Bot> charm(String s) { return b -> wear(b, "charm", 0, s); }
    static Consumer<Bot> dark(Consumer<Bot> c) { return b -> { wear(b, "charm", 1, "dimness_charm"); c.accept(b); }; }
    static Consumer<Bot> ring2(String s) { return b -> wear(b, "ring", 1, s); }
    static Consumer<Bot> scroll(String s) { return b -> wear(b, "scroll", 0, s); }
    static Consumer<Bot> stone(String s) { return b -> wear(b, "spellstone", 0, s); }
    static Consumer<Bot> amulet(String s) { return b -> wear(b, "amulet", 0, s); }
    static Consumer<Bot> back(String s) { return b -> wear(b, "back", 0, s); }
    static Consumer<Bot> hold(String s) { return b -> cmd(b.p, "item replace entity @s weapon.mainhand with " + (s.contains(":") && s.indexOf(':') < (s.indexOf('[') < 0 ? 999 : s.indexOf('[')) ? s : EL + s)); }
    static Consumer<Bot> bag(String s) { return b -> cmd(b.p, "item replace entity @s inventory.5 with " + EL + s); }
    static Consumer<Bot> all(Consumer<Bot>... c) { return b -> { for (Consumer<Bot> x : c) x.accept(b); }; }

    // ------------------------------------------------------------------ 量傷害
    static DamageSource src(LivingEntity by, String type) {
        var reg = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE);
        return new DamageSource(reg.getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.parse(type))), by, by);
    }
    static double median(double[] v) { Arrays.sort(v); return v[v.length / 2]; }

    /** 每一下之前都做一次的事 (重新點火、重新充能)。 */
    private static BiConsumer<Bot, Mob> PRE = (b, m) -> {};
    static double one(LivingEntity v, Runnable r) {
        float[] got = {0};
        LAST = got; VICTIM = v;
        v.invulnerableTime = 0;
        r.run();
        VICTIM = null;
        return got[0];
    }
    private static float[] LAST;
    private static LivingEntity VICTIM;

    static void full(LivingEntity e) { e.setHealth(e.getMaxHealth()); e.setAbsorptionAmount(0); }

    /** 玩家打怪一下 (中位數，不受暴擊影響)。 */
    static ToDoubleBiFunction<Bot, Mob> hit(String type, float amount) {
        return (b, m) -> { int n = 80; double t = 0; for (int i = 0; i < n; i++) { full(m); BurstLimit.clear(b.p); PRE.accept(b, m); t += one(m, () -> m.hurt(src(b.p, type), amount)); } full(m); return t / n; };
    }
    static ToDoubleBiFunction<Bot, Mob> swing() {
        return (b, m) -> { int n = 80; double t = 0; for (int i = 0; i < n; i++) { full(m); BurstLimit.clear(b.p); PRE.accept(b, m); ready(b.p); t += one(m, () -> b.p.attack(m)); } full(m); return t / n; };
    }
    /** 每秒：單下 x 攻速。 */
    static ToDoubleBiFunction<Bot, Mob> dps() { return (b, m) -> swing().applyAsDouble(b, m) * Math.min(2, b.p.getAttributeValue(Attributes.ATTACK_SPEED)); }
    static void ready(ServerPlayer p) {
        try { var f = LivingEntity.class.getDeclaredField("attackStrengthTicker"); f.setAccessible(true); f.setInt(p, 200); } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }
    /** 怪打玩家一下。hp = 被打時的血量比例。 */
    static ToDoubleBiFunction<Bot, Mob> taken(String type, float amount, double hp) {
        return (b, m) -> { double[] v = new double[21]; for (int i = 0; i < 21; i++) { full(b.p); b.p.setHealth((float) (b.p.getMaxHealth() * hp)); RpgEventHandlers.clearHits(b.p); v[i] = one(b.p, () -> b.p.hurt(src(m, type), amount)); } full(b.p); return median(v); };
    }
    /** 擋掉的機率。 */
    static ToDoubleBiFunction<Bot, Mob> passed(String type, float amount) {
        return (b, m) -> { int n = 0; for (int i = 0; i < 600; i++) { full(b.p); full(m); RpgEventHandlers.clearHits(b.p); if (one(b.p, () -> b.p.hurt(src(m, type), amount)) > 0) n++; b.p.removeAllEffects(); } full(b.p); return n / 600.0; };
    }
    /** 打一下回多少血，佔最大血量的比例加 1 (才能算倍數)。 */
    static ToDoubleBiFunction<Bot, Mob> steal() {
        return (b, m) -> { full(m); BurstLimit.clear(b.p); ready(b.p); b.p.setHealth(b.p.getMaxHealth() * 0.3f); float h = b.p.getHealth(); m.invulnerableTime = 0; b.p.attack(m); double g = b.p.getHealth() - h; full(b.p); return g; };
    }
    /** 被打一下，反彈給怪的傷害佔怪物血量幾 %。 */
    static ToDoubleBiFunction<Bot, Mob> thorns() {
        return (b, m) -> { full(m); full(b.p); RpgEventHandlers.clearHits(b.p); BurstLimit.clear(b.p); double d = one(m, () -> { b.p.invulnerableTime = 0; b.p.hurt(src(m, "minecraft:mob_attack"), 4); }); return 100 * d / m.getMaxHealth(); };
    }
    /** 致命傷活下來的機率。 */
    static ToDoubleBiFunction<Bot, Mob> survive() {
        return (b, m) -> { int n = 0; if (b == b.arena.bots.get(0)) return 0; for (int i = 0; i < 1; i++) { full(b.p); b.p.invulnerableTime = 0; b.p.setHealth(1); b.p.hurt(src(m, "minecraft:mob_attack"), 500); if (b.p.isAlive() && b.p.getHealth() > 0) n++; if (n > 0) b.p.teleportTo(level, b.arena.pos.x, b.arena.pos.y, b.arena.pos.z, 0, 0); } return n; };
    }

    // ------------------------------------------------------------------ 一項測試
    record Env(String cls, int lv, String foe) {}
    static Consumer<Bot> NOTHING = b -> {};

    static void test(String name, Env e, double want, Consumer<Bot> both, Consumer<Bot> on, ToDoubleBiFunction<Bot, Mob> what) { test(name, e, want, both, on, (b, m) -> {}, what); }

    static void test(String name, Env e, double want, Consumer<Bot> both, Consumer<Bot> on, BiConsumer<Bot, Mob> before, ToDoubleBiFunction<Bot, Mob> what) {
        Arena a = arena("道具");
        a.endless = true;
        a.limit = 50;
        a.setup = x -> {
            for (int i = 0; i < 2; i++) { Bot b = who(x, e.cls, e.lv); b.brain = null; both.accept(b); }
            Mob m = mob(x, e.foe, e.lv, 0, 9);
            m.setNoAi(true);
            m.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        };
        a.tick = x -> {
            if (x.time == 8) on.accept(x.bots.get(1));
            Mob m = x.mobs.get(0);
            if (x.time < 40) { m.setSilent(true); full(m); for (Bot b : x.bots) full(b.p); return; }
            if (x.time != 40) return;
            com.mmorpgcore.compat.CurioCompat.forget();
            double[] v = new double[2];
            for (int i = 0; i < 2; i++) { before.accept(x.bots.get(i), m); PRE = before; v[i] = what.applyAsDouble(x.bots.get(i), m); full(m); m.removeAllEffects(); m.clearFire(); m.setTicksFrozen(0); }
            double r = v[1] / v[0];
            String verdict;
            if (want == 0) verdict = v[1] == 0 && v[0] > 0 ? "OK 完全擋下" : "看數字";
            else if (want < 0 || v[0] == 0) verdict = v[1] > v[0] ? "OK 有效果" : "!! 沒效果";
            else { double k = want > 1 ? (r - 1) / (want - 1) : (1 - r) / (1 - want); verdict = f("%s 作者 %.2f 倍，實際 %.2f 倍 = 發揮 %.0f%%", k < 0.5 ? "!!" : k < 0.85 ? "弱" : "OK", want, r, 100 * k); }
            out(f("道具 %s | %s Lv.%d 對 %s | 沒有 %.2f 有 %.2f | %s", name, e.cls, e.lv, e.foe.replace("minecraft:", ""), v[0], v[1], verdict));
        };
    }

    // ------------------------------------------------------------------ 真的打 Boss
    private static final Map<String, String[]> KIT = new java.util.LinkedHashMap<>();
    static {
        KIT.put("WARRIOR", new String[] {"hand the_infinitum", "charm0 berserk_emblem", "scroll0 cursed_scroll", "amulet0 eldritch_amulet", "charm1 dimness_charm", "spellstone0 golem_heart", "ring1 infernal_ring"});
        KIT.put("ASSASSIN", new String[] {"hand the_twist", "charm0 berserk_emblem", "scroll0 cursed_scroll", "amulet0 enigmatic_amulet_red", "spellstone0 eye_of_nebula", "ring1 infernal_ring"});
        KIT.put("GUARDIAN", new String[] {"scroll0 night_scroll", "amulet0 enigmatic_amulet_black", "charm0 berserk_emblem", "spellstone0 golem_heart", "ring1 earth_promise"});
        KIT.put("PRIEST", new String[] {"scroll0 cursed_scroll", "amulet0 enigmatic_amulet_violet", "spellstone0 revival_leaf", "ring1 quartz_ring"});
        KIT.put("ARCHER", new String[] {"scroll0 cursed_scroll", "amulet0 enigmatic_amulet_violet", "charm0 berserk_emblem", "spellstone0 angel_blessing", "ring1 infernal_ring"});
        KIT.put("MAGE", new String[] {"scroll0 cosmic_scroll", "spellstone0 eye_of_nebula", "ring1 quartz_ring", "charm0 berserk_emblem"});
        KIT.put("GUNNER", new String[] {"scroll0 cosmic_scroll", "spellstone0 the_cube", "ring1 infernal_ring", "charm0 berserk_emblem"});
    }
    /** relicboss@等級@boss,boss：三種打法 (什麼都沒戴、只戴七咒之戒、戒指＋一整套) 各打 3 場。 */
    private static void bosses(int lv, String[] foes) {
        for (String foe : foes) BATCHES.add(() -> {
            for (var k : KIT.entrySet()) for (int style = 0; style < 3; style++) for (int n = 0; n < 3; n++) {
                Arena a = arena("Boss");
                int st = style;
                a.limit = 20 * 150;
                a.setup = x -> {
                    Bot b = bot(x, k.getKey(), lv);
                    cmd(b.p, "curios clear @s"); cmd(b.p, "curios reset @s");
                    suffer(b.p, 10_000_000L, 0L);
                    if (st > 0) ring(b);
                    if (st == 2) {
                        for (String s : new String[] {"scroll", "spellstone", "charm"}) cmd(b.p, "curios add " + s + " @s 1");
                        for (String s : k.getValue()) { String[] w = s.split(" "); if (w[0].equals("hand")) hold(w[1]).accept(b); else wear(b, w[0].substring(0, w[0].length() - 1), w[0].charAt(w[0].length() - 1) - '0', w[1]); }
                    }
                    mob(x, foe, lv, 0, 9);
                };
                a.end = x -> { Bot b = x.bots.get(0); double left = x.mobs.stream().filter(LivingEntity::isAlive).mapToDouble(LivingEntity::getHealth).sum() / x.mobHealth;
                    out(f("道具王 %s %s %d %.2f %.2f %d %.1f %.1f %.1f", foe, k.getKey(), st, left, b.diedAt >= 0 ? 0 : b.p.getHealth() / b.p.getMaxHealth(), x.time, b.dealt, b.taken, b.healed)); };
            }
        });
    }

    // ------------------------------------------------------------------ 沒用任何七咒道具的人：固定數值對照表 (拿來跟舊版逐格比)
    @SuppressWarnings("unchecked")
    private static void calm(LivingEntity e) {
        try { var h = RpgEventHandlers.class.getDeclaredField("HITS"); h.setAccessible(true); ((Map<LivingEntity, ?>) h.get(null)).remove(e); } catch (ReflectiveOperationException x) { throw new RuntimeException(x); }
    }
    private static void matrix(int lv) {
        for (String cls : new String[] {"WARRIOR", "ASSASSIN", "GUARDIAN", "PRIEST", "ARCHER", "MAGE", "GUNNER"}) for (String foe : new String[] {"minecraft:zombie", "minecraft:vindicator", "minecraft:warden", "minecraft:blaze"}) {
            Arena a = arena("對照");
            a.endless = true;
            a.limit = 45;
            a.setup = x -> {
                Bot b = bot(x, cls, lv);
                b.brain = null;
                RpgService.data(b.p).setStat("AGI", 0);
                AttributeUpdater.reapply(b.p);
                b.p.setItemInHand(InteractionHand.MAIN_HAND, item("minecraft:iron_sword"));
                Mob m = mob(x, foe, lv, 0, 9);
                m.setNoAi(true);
                m.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
            };
            a.tick = x -> {
                Bot b = x.bots.get(0);
                Mob m = x.mobs.get(0);
                full(m); full(b.p);
                if (x.time != 40) return;
                StringBuilder s = new StringBuilder();
                for (String t : new String[] {"player_attack", "arrow", "indirect_magic", "freeze", "on_fire", "explosion", "player_explosion"}) for (float raw : new float[] {4, 20}) {
                    double[] v = new double[21];
                    for (int i = 0; i < 21; i++) { full(m); BurstLimit.clear(b.p); v[i] = one(m, () -> m.hurt(src(b.p, "minecraft:" + t), raw)); m.clearFire(); }
                    s.append(f(" %.3f", median(v)));
                }
                for (String t : new String[] {"wither", "magic", "fall", "on_fire"}) { full(m); s.append(f(" %.3f", one(m, () -> m.hurt(new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.parse("minecraft:" + t)))), 6)))); }
                for (String t : new String[] {"mob_attack", "arrow", "indirect_magic", "explosion"}) for (float raw : new float[] {2, 6, 15, 40}) {
                    double[] v = new double[9];
                    for (int i = 0; i < 9; i++) { full(b.p); calm(b.p); v[i] = one(b.p, () -> b.p.hurt(src(m, "minecraft:" + t), raw)); }
                    s.append(f(" %.3f", median(v)));
                }
                for (String t : new String[] {"wither", "magic", "fall", "on_fire"}) { full(b.p); s.append(f(" %.3f", one(b.p, () -> b.p.hurt(new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.parse("minecraft:" + t)))), 6)))); }
                full(b.p);
                out("對照 " + cls + " " + lv + " " + foe + s);
            };
        }
    }

    private static final int WORN = Integer.parseInt(System.getenv().getOrDefault("RING", "0"));
    /** 環境變數 RING：0 = 什麼都不戴，1 = 只戴七咒之戒，2 = 戒指＋該職業一整套飾品 (武器用原本的)。大表和每級測試都能用。 */
    static void dress(Bot b) {
        if (WORN == 0) return;
        cmd(b.p, "curios replace ring 0 @s with " + EL + "cursed_ring");
        cmd(b.p, "curios replace ring 1 @s with air");
        suffer(b.p, 10_000_000L, 0L);
        if (WORN == 2) {
            for (String s : new String[] {"scroll", "spellstone", "charm"}) cmd(b.p, "curios set " + s + " @s " + (s.equals("charm") ? 2 : 1));
            suffer(b.p, 10_000_000L, 0L);
            for (String s : KIT.get(b.cls)) { String[] w = s.split(" "); if (w[1].equals("the_cube")) w[1] = "eye_of_nebula"; /* 方塊會把人傳去別的維度，場地裡不能用 */ if (!w[0].equals("hand")) wear(b, w[0].substring(0, w[0].length() - 1), w[0].charAt(w[0].length() - 1) - '0', w[1]); }
        }
        com.mmorpgcore.compat.CurioCompat.forget();
    }

    private static double top;
    /** 七咒道具在最後階段最多乘幾倍：定 late_boost_free_trinket 用。 */
    private static void watch() {
        RpgEventHandlers.onLate = (t, l) -> { if (t > top * 1.02) { top = t; out(f("最後倍數 最高 %.2f -> %.2f", t, l)); } };
    }
    static void listen() { watch(); net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, (net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post d) -> { if (d.getEntity() == VICTIM) LAST[0] += d.getNewDamage(); }); }

    static void register() {
        if (PART.equals("relicmatrix")) {
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, (net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post d) -> { if (d.getEntity() == VICTIM) LAST[0] += d.getNewDamage(); });
            for (int lv : new int[] {1, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100}) BATCHES.add(() -> matrix(lv));
            return;
        }
        if (PART.startsWith("relicboss@")) { watch(); String[] w = PART.replace("..", ":").split("@"); bosses(Integer.parseInt(w[1]), w[2].split(",")); return; }
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, (net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post d) -> { if (d.getEntity() == VICTIM) LAST[0] += d.getNewDamage(); });
        watch();
        if (PART.equals("relic")) BATCHES.add(RelicTest::wardrobe);
        for (int lv : PART.length() > 6 ? new int[] {Integer.parseInt(PART.substring(6))} : new int[] {20, 60, 100}) {
            BATCHES.add(() -> attack(lv));
            BATCHES.add(() -> defend(lv));
            BATCHES.add(() -> other(lv));
        }
    }

    // ------------------------------------------------------------------ 攻擊
    private static final String PA = "minecraft:player_attack";

    private static void attack(int lv) {
        Env z = new Env("WARRIOR", lv, "minecraft:zombie"), w = new Env("WARRIOR", lv, "minecraft:warden"), as = new Env("ASSASSIN", lv, "minecraft:wither"), v = new Env("WARRIOR", lv, "minecraft:vindicator");
        Env ma = new Env("MAGE", lv, "minecraft:warden"), ar = new Env("ARCHER", lv, "minecraft:zombie");
        Consumer<Bot> r = RelicTest::ring;
        test("怪物獵人勳章 對亡靈", z, 1.25, r, charm("monster_charm"), swing());
        test("血戰沙場之證 半血", z, 1.5, all(r), charm("berserk_emblem"), (b, m) -> b.p.setHealth(b.p.getMaxHealth() / 2), swing());
        test("血戰沙場之證 半血 弓箭手", ar, 1.5, all(r), charm("berserk_emblem"), (b, m) -> b.p.setHealth(b.p.getMaxHealth() / 2), hit("minecraft:arrow", 9));
        test("地獄刃片 平常打一下", w, 2.0, r, charm("hell_blade_charm"), swing());
        test("輕蔑之約 對血比自己少的", z, 1.8 * 1.2, r, dark(amulet("eldritch_amulet")), (b, m) -> {}, (b, m) -> { m.setHealth(1); double[] q = new double[9]; for (int i = 0; i < 9; i++) { m.setHealth(Math.min(m.getMaxHealth(), b.p.getHealth() - 1)); BurstLimit.clear(b.p); ready(b.p); q[i] = one(m, () -> b.p.attack(m)); full(m); m.deathTime = 0; } return median(q); });
        test("無止之言 每秒 比鑽石劍", w, -1, r, hold("the_infinitum"), dps());
        test("無止之言 對 Boss 比對小怪", w, -1, all(r, hold("the_infinitum")), NOTHING, swing());
        test("倒轉之啟 每秒 比鑽石劍", w, -1, r, hold("the_twist"), dps());
        test("啟示之證 每秒 比鑽石劍", z, -1, r, hold("the_acknowledgment"), dps());
        test("恩惠之典 著火的敵人", z, 1.3, all(b -> wear(b, "ring", 0, "redemption_ring[enigmaticlegacyplus:redemption_level=5]"), hold("the_bless")), NOTHING, (b, m) -> m.setRemainingFireTicks(b == b.arena.bots.get(1) ? 200 : -1), swing());
        test("建築師的青睞 近戰", z, 2.0, r, scroll("cosmic_scroll"), swing());
        test("建築師的青睞 法術", ma, 2.0, r, scroll("cosmic_scroll"), hit("minecraft:indirect_magic", 12));
        test("千咒卷軸", w, -1, r, scroll("cursed_scroll"), swing());
        test("無知詛咒卷軸 1000 級經驗", z, 2.28, r, scroll("cursed_xp_scroll[enigmaticlegacyplus:xp_stored=100000000L]"), swing());
        test("萬鈞之護卷軸 對高護甲", w, -1, b -> { wear(b, "ring", 0, "redemption_ring[enigmaticlegacyplus:redemption_level=5]"); }, scroll("thunder_scroll"), (b, m) -> m.getAttribute(Attributes.ARMOR).setBaseValue(16), swing());
        test("救贖之戒 5 階 攻擊", z, 1.2, NOTHING, b -> wear(b, "ring", 0, "redemption_ring[enigmaticlegacyplus:redemption_level=5]"), swing());
        test("神秘護身符 紅 +2 攻擊", z, -1, r, amulet("enigmatic_amulet_red"), swing());
        test("飛升護符", z, -1, r, amulet("ascension_amulet"), swing());
        test("術石 以太核心 反擊", z, -1, r, stone("etherium_core"), (b, m) -> { full(b.p); b.p.invulnerableTime = 0; b.p.hurt(src(m, "minecraft:mob_attack"), 200); full(b.p); ready(b.p); BurstLimit.clear(b.p); }, (b, m) -> one(m, () -> b.p.attack(m)));
        test("星雲之眼 法術", ma, 1.4, r, stone("eye_of_nebula"), hit("minecraft:indirect_magic", 12));
        test("星雲之眼 傳送後的一擊", z, 2.5, r, stone("eye_of_nebula"), (b, m) -> set(b.p, "setNebulaPower", boolean.class, true), swing());
        test("忘卻冰晶 打冰凍的怪", z, 1.25, r, stone("forgotten_ice"), (b, m) -> m.setTicksFrozen(400), swing());
        test("惡意圖騰 對災厄村民", v, 1.15, r, bag("totem_of_malice"), swing());
        test("寂滅之決 每秒 比鑽石劍", w, -1, r, hold("annihilating_sword"), dps());
        test("荒蕪之負 偷襲 (佔血量%)", z, -1, r, dark(ring2("desolation_ring")), (b, m) -> { m.setTarget(null); m.setLastHurtByMob(null); }, (b, m) -> { full(m); BurstLimit.clear(b.p); float h = m.getMaxHealth(); m.invulnerableTime = 0; m.hurt(src(b.p, PA), 5); double q = 100 * (h - m.getHealth()) / h; m.setTarget(null); m.setLastHurtByMob(null); return q; });
        for (String s : new String[] {"execution_axe", "infernal_spear", "etherium_sword", "etherium_hammer", "etherium_scythe", "ender_slayer", "spellstone_sword"}) test("武器 " + s + " 每秒 比鑽石劍", z, -1, r, hold(s), dps());
        for (String s : new String[] {"slayer", "wrath"}) test("附魔 " + s + " V", z, -1, all(r, hold("minecraft:iron_sword")), hold("minecraft:iron_sword[enchantments={levels:{\"" + EL + s + "\":5}}]"), swing());
        test("附魔 復仇之咒 (自傷)", z, -1, all(r, hold("minecraft:iron_sword")), hold("minecraft:iron_sword[enchantments={levels:{\"" + EL + "nemesis_curse\":1}}]"), swing());
        for (String s : new String[] {"golem_heart", "blazing_core", "ocean_stone", "angel_blessing", "lost_engine", "illusion_lantern", "void_pearl", "forgotten_ice", "revival_leaf", "the_cube", "eye_of_nebula"})
            test("術質共鳴者 " + s + " 比沒共鳴", z, -1, all(r, hold("spellstone_sword[enigmaticlegacyplus:spell_level=5]")), hold("spellstone_sword[enigmaticlegacyplus:spell_level=5,enigmaticlegacyplus:spell_resonance={spellstone:{id:\"" + EL + s + "\",count:1}}]"), swing());
        test("地獄刃片 處決 (打剩 %血)", z, -1, r, charm("hell_blade_charm"), (b, m) -> {}, (b, m) -> { full(m); BurstLimit.clear(b.p); ready(b.p); double hit = swing().applyAsDouble(b, m); m.setHealth((float) Math.min(m.getMaxHealth(), hit * 1.1)); BurstLimit.clear(b.p); ready(b.p); float h = m.getHealth(); m.invulnerableTime = 0; b.p.attack(m); double q = 100 * (h - m.getHealth()) / h; full(m); m.deathTime = 0; return q; });
    }

    // ------------------------------------------------------------------ 防禦
    private static void defend(int lv) {
        String MA = "minecraft:mob_attack", MG = "minecraft:indirect_magic";
        Consumer<Bot> r = RelicTest::ring;
        for (String cls : lv == 60 ? new String[] {"WARRIOR", "GUARDIAN", "ARCHER"} : new String[] {"WARRIOR"}) for (float raw : new float[] {3, 13, 30}) {
            Env z = new Env(cls, lv, raw == 3 ? "minecraft:zombie" : raw == 13 ? "minecraft:vindicator" : "minecraft:warden"), g = new Env(cls, lv, "minecraft:guardian"), v = new Env(cls, lv, "minecraft:vindicator");
            String t = f(" (原始 %.0f)", raw);
            test("救贖之戒 5 階 減傷" + t, z, 0.75, NOTHING, b -> wear(b, "ring", 0, "redemption_ring[enigmaticlegacyplus:redemption_level=5]"), taken(MA, raw, 1));
            test("明耀護符 -4" + t, z, -1, NOTHING, b -> { wear(b, "ring", 0, "redemption_ring[enigmaticlegacyplus:redemption_level=3]"); wear(b, "amulet", 0, "redemption_amulet"); }, (b, m) -> -taken(MA, raw, 1).applyAsDouble(b, m));
            test("血戰沙場之證 減傷 半血" + t, z, 0.75, r, charm("berserk_emblem"), taken(MA, raw, 0.5));
            test("尋獵者卷軸 30 種" + t, z, 0.89, r, scroll("hunter_scroll[enigmaticlegacyplus:hunter_list=[" + String.join(",", java.util.stream.IntStream.range(0, 30).mapToObj(i -> "\"m" + i + "\"").toList()) + "]]"), taken(MA, raw, 1));
            test("暗夜契約 黑暗中減傷" + t, z, 0.84, r, scroll("night_scroll"), taken(MA, raw, 1));
            test("淬鍊之戒 滿血" + t, z, 0.6, r, ring2("infernal_ring"), taken(MA, raw, 1));
            test("魔法石英戒指 法術" + t, z, 0.75, r, ring2("quartz_ring"), taken(MG, raw, 1));
            test("魔像之心 近戰" + t, z, 0.75, r, stone("golem_heart"), taken(MA, raw, 1));
            test("魔像之心 沒穿盔甲" + t, z, -1, all(r, b -> cmd(b.p, "item replace entity @s armor.chest with air"), b -> cmd(b.p, "item replace entity @s armor.legs with air"), b -> cmd(b.p, "item replace entity @s armor.head with air"), b -> cmd(b.p, "item replace entity @s armor.feet with air")), stone("golem_heart"), (b, m) -> -taken(MA, raw, 1).applyAsDouble(b, m));
            test("海洋意志 水中生物" + t, g, 0.6, r, stone("ocean_stone"), taken(MA, raw, 1));
            test("虛無之書 擋下" + t, z, 0.92, r, bag("void_tome"), passed(MA, raw));
            test("星雲之眼 閃避" + t, z, 0.85, r, stone("eye_of_nebula"), passed(MA, raw));
            test("星雲之眼 抗魔" + t, z, 0.35, r, stone("eye_of_nebula"), taken(MG, raw, 1));
            test("陽灼護符 擋下" + t, z, 0.9, b -> wear(b, "ring", 0, "redemption_ring[enigmaticlegacyplus:redemption_level=5]"), charm("scorched_charm"), passed(MA, raw));
            test("惡意圖騰 災厄村民" + t, v, 0.5, r, bag("totem_of_malice"), taken(MA, raw, 1));
            test("虛幻冥燈 4 隻分擔" + t, z, -1, r, stone("illusion_lantern"), (b, m) -> { }, (b, m) -> { java.util.List<Mob> l = new java.util.ArrayList<>(); for (int i = 0; i < 4; i++) { Mob q = mob(b.arena, "minecraft:zombie", lv, b.p.getX() - b.arena.pos.x + (i % 2 * 4 - 2), b.p.getZ() - b.arena.pos.z + (i / 2 * 4 - 2)); q.setNoAi(true); l.add(q); } double q = -taken(MA, raw, 1).applyAsDouble(b, m); double lost = l.stream().mapToDouble(k -> k.getMaxHealth() - k.getHealth()).sum(); if (lost > 0) out(f("道具 　冥燈轉給 4 隻：21 下共 %.1f", lost)); l.forEach(k -> { b.arena.mobs.remove(k); k.discard(); }); return q; });
            test("以太套裝 護盾 (低血)" + t, z, -1, r, b -> { for (String s : new String[] {"helmet head", "chestplate chest", "leggings legs", "boots feet"}) cmd(b.p, "item replace entity @s armor." + s.split(" ")[1] + " with " + EL + "etherium_" + s.split(" ")[0]); }, (b, m) -> -taken(MA, raw, 0.35).applyAsDouble(b, m));
            test("以太闊劍 舉起格擋" + t, z, 0.6, r, b -> { cmd(b.p, "item replace entity @s weapon.offhand with " + EL + "etherium_sword"); }, (b, m) -> b.p.startUsingItem(InteractionHand.OFF_HAND), taken(MA, raw, 1));
            test("寂滅之決 舉起" + t, z, 0.2, r, hold("annihilating_sword"), (b, m) -> b.p.startUsingItem(InteractionHand.MAIN_HAND), taken(MA, raw, 1));
            test("混沌之傲 背後" + t, z, 0.5, r, back("chaos_elytra"), (b, m) -> Sim.look(b.p, b.p.position().add(b.p.position().subtract(m.position()))), taken(MA, raw, 1));
            test("壯麗鞘翅 滑翔" + t, z, 0.7, r, back("majestic_elytra"), (b, m) -> b.p.startFallFlying(), taken(MA, raw, 1));
            test("以太核心 護甲" + t, z, -1, r, stone("etherium_core"), (b, m) -> -taken(MA, raw, 1).applyAsDouble(b, m));
            test("輝光之戒＋石英 法術" + t, z, 0.75 * 0.7, r, b -> { cmd(b.p, "curios add ring @s 1"); wear(b, "ring", 1, "quartz_ring"); wear(b, "ring", 2, "starlight_ring"); }, taken(MG, raw, 1));
            test("非歐立方 擋下/反彈" + t, z, 0.65, r, stone("the_cube"), passed(MA, raw));
        }
        Env z = new Env("WARRIOR", lv, "minecraft:zombie");
        test("非歐立方 超大傷害變 1", z, -1, all(r, b -> cmd(b.p, "effect clear @s")), stone("the_cube"), (b, m) -> -taken("minecraft:mob_attack", 2000, 1).applyAsDouble(b, m));
        test("地靈之諾 大傷害整下擋掉", z, 0, r, ring2("earth_promise"), (b, m) -> { b.p.getCooldowns().removeCooldown(item(EL + "earth_promise").getItem()); return one(b.p, () -> { full(b.p); RpgEventHandlers.clearHits(b.p); b.p.hurt(src(m, "minecraft:mob_attack"), 200); }); });
        for (String[] s : new String[][] {{"天使之祝", "angel_blessing", "minecraft:fall"}, {"天使之祝 撞牆", "angel_blessing", "minecraft:fly_into_wall"}, {"魔像之心", "golem_heart", "minecraft:cactus"}, {"烈焰之核", "blazing_core", "minecraft:on_fire"}, {"忘卻冰晶", "forgotten_ice", "minecraft:freeze"}, {"復甦之葉", "revival_leaf", "minecraft:wither"}, {"海洋意志", "ocean_stone", "minecraft:drown"}, {"虛空珍珠", "void_pearl", "minecraft:in_wall"}, {"失落引擎", "lost_engine", "minecraft:fall"}, {"以太核心", "etherium_core", "minecraft:cactus"}, {"非歐立方", "the_cube", "minecraft:in_wall"}, {"創造之心", "creation_heart", "minecraft:lava"}})
            test("免疫 " + s[0] + " " + s[2], z, 0, r, stone(s[1]), (b, m) -> one(b.p, () -> { full(b.p); b.p.hurt(new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.parse(s[2])))), 6); }));
        test("免疫 陽灼護符 minecraft:on_fire", z, 0, r, charm("scorched_charm"), (b, m) -> one(b.p, () -> { full(b.p); b.p.hurt(b.p.damageSources().onFire(), 6); }));
    }

    // ------------------------------------------------------------------ 吸血、反傷、復活、屬性、主動技能
    private static void other(int lv) {
        Env z = new Env("WARRIOR", lv, "minecraft:zombie"), w = new Env("WARRIOR", lv, "minecraft:warden");
        Consumer<Bot> r = RelicTest::ring;
        test("吸血 暗夜契約", w, -1, r, scroll("night_scroll"), steal());
        test("吸血 陽灼護符 (怪著火)", z, -1, r, charm("scorched_charm"), (b, m) -> m.setRemainingFireTicks(400), steal());
        test("吸血 輕蔑之約", w, -1, r, amulet("eldritch_amulet"), steal());
        test("吸血 無止之言", w, -1, r, hold("the_infinitum"), steal());
        test("吸血 神秘護身符 黑", w, -1, r, amulet("enigmatic_amulet_black"), steal());
        test("反傷 烈焰之核 (怪血量%) 作者 20%", new Env("WARRIOR", lv, "minecraft:vindicator"), -1, r, stone("blazing_core"), thorns());
        test("反傷 烈焰之核 弓箭手 (怪血量%) 作者 20%", new Env("ARCHER", lv, "minecraft:vindicator"), -1, r, stone("blazing_core"), thorns());
        test("反傷 忘卻冰晶 弓箭手 (怪血量%) 作者 10%", new Env("ARCHER", lv, "minecraft:zombie"), -1, r, stone("forgotten_ice"), thorns());
        test("星光隕石 每顆 (怪血量%) 作者 40%", z, -1, r, NOTHING, (b, m) -> { full(m); if (b == b.arena.bots.get(0)) return 0; ready(b.p); b.p.attack(m); full(m); return 100 * one(m, () -> m.hurt(m.damageSources().magic(), 8)) / m.getMaxHealth(); });
        test("龍息弓 每箭 比力量 V 弓", new Env("ARCHER", lv, "minecraft:zombie"), -1, r, hold("dragon_breath_bow"), shots(20));
        test("靈液標槍 每發 比力量 V 弓", new Env("ARCHER", lv, "minecraft:zombie"), -1, r, hold("ichor_spear"), shots(20));
        test("創造之心 凋零頭 每次技能 (怪血量%)", z, -1, r, stone("creation_heart"), (b, m) -> b == b.arena.bots.get(0) ? 0 : 100 * fly(b, m, () -> skill(b.p, "creation_heart"), 3) / m.getMaxHealth());
        test("腐蝕護符 命中附加腐蝕 (次數/40)", z, -1, r, charm("ichor_charm"), (b, m) -> { int n = 0; for (int i = 0; i < 40; i++) { m.removeAllEffects(); m.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 400)); full(m); ready(b.p); m.invulnerableTime = 0; b.p.attack(m); if (m.getActiveEffects().size() > 1) n++; } return n; });
        test("術質調諧器 星雲之眼 抗魔", z, 0.65, r, charm("spelltuner[enigmaticlegacyplus:spelltuner_context={spellstone:{id:\"" + EL + "eye_of_nebula\",count:1},color:0}]"), taken("minecraft:indirect_magic", 3, 1));
        test("末影之屠 在終界打終界使者", new Env("WARRIOR", lv, "minecraft:enderman"), -1, all(r, hold("ender_slayer")), NOTHING, (b, m) -> { if (b == b.arena.bots.get(0)) return swing().applyAsDouble(b, m); var end = server.getLevel(net.minecraft.world.level.Level.END); net.minecraft.world.phys.Vec3 o = b.p.position(); b.p.teleportTo(end, 0, 100, 0, 0, 0); ready(b.p); double q = one(m, () -> b.p.attack(m)); b.p.teleportTo(level, o.x, o.y, o.z, 0, 0); return q; });
        test("以太套裝 護盾 10% 血 比沒附魔鑽石裝", new Env("WARRIOR", lv, "minecraft:warden"), -1, all(r, b -> armor(b.p, "diamond", 0)), b -> { for (int i = 0; i < 4; i++) b.p.setItemSlot(SLOTS[i], item(EL + "etherium_" + PIECE[i])); }, (b, m) -> -taken("minecraft:mob_attack", 20, 0.1).applyAsDouble(b, m));
        test("以太套裝 滿血 比沒附魔鑽石裝", new Env("WARRIOR", lv, "minecraft:warden"), -1, all(r, b -> armor(b.p, "diamond", 0)), b -> { for (int i = 0; i < 4; i++) b.p.setItemSlot(SLOTS[i], item(EL + "etherium_" + PIECE[i])); }, (b, m) -> -taken("minecraft:mob_attack", 20, 1).applyAsDouble(b, m));
        test("烈焰之傲壁壘 舉盾", z, -1, r, b -> cmd(b.p, "item replace entity @s weapon.offhand with " + EL + "infernal_shield"), (b, m) -> { Sim.look(b.p, m.position()); b.p.startUsingItem(InteractionHand.OFF_HAND); try { var g = LivingEntity.class.getDeclaredField("useItemRemaining"); g.setAccessible(true); g.setInt(b.p, 71000); } catch (ReflectiveOperationException e) { throw new RuntimeException(e); } }, (b, m) -> -taken("minecraft:mob_attack", 5, 1).applyAsDouble(b, m));
        test("反傷 忘卻冰晶 (怪血量%) 作者 10%", z, -1, r, stone("forgotten_ice"), thorns());
        test("主動 忘卻冰晶 (怪血量%)", z, -1, r, stone("forgotten_ice"), (b, m) -> { full(m); var o = b.p.position(); b.p.setPos(m.getX() + 1, m.getY(), m.getZ()); BurstLimit.clear(b.p); double d = one(m, () -> skill(b.p, "forgotten_ice")); b.p.setPos(o); return 100 * d / m.getMaxHealth(); });
        test("虛空珍珠 黑暗光環 每次 (怪血量%)", z, -1, r, stone("void_pearl"), (b, m) -> { full(m); BurstLimit.clear(b.p); return 100 * one(m, () -> { if (b == b.arena.bots.get(1)) m.hurt(src(b.p, EL + "darkness"), (float) (4 + 0.5 * b.p.getAttributeValue(Attributes.ATTACK_DAMAGE))); }) / m.getMaxHealth(); });
        test("深淵侵蝕 效果 每次 (怪血量%)", z, -1, r, NOTHING, (b, m) -> { full(m); if (b == b.arena.bots.get(0)) return 0; ready(b.p); b.p.attack(m); full(m); return 100 * one(m, () -> m.hurt(new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(ResourceKey.create(Registries.DAMAGE_TYPE, ResourceLocation.parse(EL + "abyss")))), 2.83f)) / m.getMaxHealth(); });
        test("復活 建築師的青睞", z, -1, r, scroll("cosmic_scroll"), survive());
        test("復活 非歐立方", z, -1, r, stone("the_cube"), survive());
        test("復活 創造之心", z, -1, r, stone("creation_heart"), survive());
        test("復活 荒蕪之負 (獻祭附近的怪)", z, -1, r, ring2("desolation_ring"), (b, m) -> { m.setTarget(null); m.setPos(b.p.getX() + 2, b.p.getY(), b.p.getZ()); m.setLastHurtByMob(null); }, survive());
        test("天使之祝 彈開箭", new Env("WARRIOR", lv, "minecraft:skeleton"), 0.6, r, stone("angel_blessing"), arrows());
        test("神秘護身符 紫 彈開箭", new Env("WARRIOR", lv, "minecraft:skeleton"), 0.85, r, amulet("enigmatic_amulet_violet"), arrows());
        test("血腥狩獵手冊 寵物傷害", z, 1.25, r, charm("sanguinary_handbook"), (b, m) -> { net.minecraft.world.entity.animal.Wolf d = (net.minecraft.world.entity.animal.Wolf) mob(b.arena, "minecraft:wolf", lv, 0, 0); d.setPos(b.p.position()); d.setNoAi(true); d.tame(b.p); cmd(b.p, "item replace entity @s inventory.5 with " + (b == b.arena.bots.get(1) ? EL + "sanguinary_handbook" : "air")); full(m); double q = one(m, () -> m.hurt(src(d, "minecraft:mob_attack"), 4)); b.arena.mobs.remove(d); d.discard(); return q; });
        test("野獵指南 寵物替主人扛", z, -1, r, bag("hunter_guidebook"), (b, m) -> { net.minecraft.world.entity.animal.Wolf d = (net.minecraft.world.entity.animal.Wolf) mob(b.arena, "minecraft:wolf", lv, 0, 0); d.setPos(b.p.position()); d.setNoAi(true); d.tame(b.p); full(d); full(b.p); d.invulnerableTime = 0; double q = one(b.p, () -> d.hurt(src(m, "minecraft:mob_attack"), 4)); b.arena.mobs.remove(d); d.discard(); return q; });
        test("狂戰/禁忌果 回血 x0.2", z, 0.2, r, b -> set(b.p, "setForbiddenCursed", boolean.class, true), (b, m) -> { b.p.setHealth(5); b.p.heal(10); double q = b.p.getHealth() - 5; full(b.p); return q; });
        test("千咒卷軸 回血", z, -1, r, scroll("cursed_scroll"), (b, m) -> { b.p.setHealth(5); b.p.heal(10); double q = b.p.getHealth() - 5; full(b.p); return q; });
        test("無知詛咒卷軸 回血 1000 級", z, 1.64, r, scroll("cursed_xp_scroll[enigmaticlegacyplus:xp_stored=100000000L]"), (b, m) -> { b.p.setHealth(5); b.p.heal(10); double q = b.p.getHealth() - 5; full(b.p); return q; });
    }

    private static void skill(ServerPlayer p, String id) {
        try {
            Object it = item(EL + id).getItem();
            it.getClass().getMethod("triggerActiveAbility", net.minecraft.server.level.ServerLevel.class, ServerPlayer.class, ItemStack.class).invoke(it, level, p, item(EL + id));
        } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }

    /** 放出投射物後，把它們直接移到怪身上，算打了多少。 */
    static double fly(Bot b, Mob m, Runnable shoot, int times) {
        double t = 0;
        for (int i = 0; i < times; i++) {
            BurstLimit.clear(b.p); full(m);
            Sim.look(b.p, m.getBoundingBox().getCenter());
            b.p.getCooldowns().removeCooldown(item(EL + "creation_heart").getItem());
            java.util.Set<Integer> had = new java.util.HashSet<>();
            for (var e : level.getEntities((net.minecraft.world.entity.Entity) null, b.p.getBoundingBox().inflate(6), e -> true)) had.add(e.getId());
            shoot.run();
            for (var e : level.getEntities((net.minecraft.world.entity.Entity) null, b.p.getBoundingBox().inflate(6), e -> !had.contains(e.getId())))
                if (e instanceof net.minecraft.world.entity.projectile.Projectile q) {
                    t += one(m, () -> { try { java.lang.reflect.Method h = null; for (Class<?> c = q.getClass(); h == null; c = c.getSuperclass()) try { h = c.getDeclaredMethod("onHitEntity", net.minecraft.world.phys.EntityHitResult.class); } catch (NoSuchMethodException x) { } h.setAccessible(true); h.invoke(q, new net.minecraft.world.phys.EntityHitResult(m)); } catch (ReflectiveOperationException x) { out("道具 投射物 " + x.getCause()); } });
                    q.discard();
                }
        }
        return t / times;
    }
    static ToDoubleBiFunction<Bot, Mob> shots(int n) {
        return (b, m) -> { ItemStack first = b.p.getMainHandItem().copy(); return fly(b, m, () -> { b.p.setItemInHand(InteractionHand.MAIN_HAND, first.copy()); ItemStack s = b.p.getMainHandItem(); s.use(level, b.p, InteractionHand.MAIN_HAND); s.releaseUsing(level, b.p, s.getUseDuration(b.p) - 30); b.p.stopUsingItem(); }, n); };
    }

    private static ToDoubleBiFunction<Bot, Mob> arrows() {
        return (b, m) -> { int n = 0; for (int i = 0; i < 400; i++) { var a = new net.minecraft.world.entity.projectile.Arrow(level, m, new ItemStack(net.minecraft.world.item.Items.ARROW), null); if (!net.neoforged.neoforge.event.EventHooks.onProjectileImpact(a, new net.minecraft.world.phys.EntityHitResult(b.p))) n++; } return n / 400.0; };
    }

    // ------------------------------------------------------------------ 每件飾品戴上去，屬性變了哪些
    private static void wardrobe() {
        Map<String, String> slots = new TreeMap<>();
        for (String s : new String[] {"ring", "charm", "amulet", "scroll", "spellstone", "back"}) {
            var tag = net.minecraft.tags.TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("curios", s));
            for (var h : BuiltInRegistries.ITEM.getTagOrEmpty(tag)) { ResourceLocation id = BuiltInRegistries.ITEM.getKey(h.value()); if ((id.getNamespace() + ":").equals(EL)) slots.put(id.getPath(), s); }
        }
        for (var e : slots.entrySet()) {
            Arena a = arena("外觀");
            a.endless = true;
            a.limit = 40;
            Map<String, Double> before = new TreeMap<>();
            a.setup = x -> { Bot b = who(x, "WARRIOR", 60); ring(b); };
            a.tick = x -> {
                Bot b = x.bots.get(0);
                if (x.time == 10) { snap(b.p, before); wear(b, e.getValue(), e.getValue().equals("ring") ? 1 : 0, e.getKey()); }
                if (x.time != 30) return;
                Map<String, Double> after = new TreeMap<>();
                snap(b.p, after);
                StringBuilder s = new StringBuilder();
                after.forEach((k, v) -> { if (Math.abs(v - before.get(k)) > 1e-4) s.append(f(" %s %.3f→%.3f", k, before.get(k), v)); });
                boolean on = com.mmorpgcore.compat.CurioCompat.wearsAny(b.p, java.util.List.of(EL + e.getKey()));
                out("道具屬性 " + e.getValue() + " " + e.getKey() + (on ? "" : " (沒戴上)") + ":" + s);
            };
        }
    }
    private static void snap(ServerPlayer p, Map<String, Double> to) { BuiltInRegistries.ATTRIBUTE.holders().forEach(h -> { if (p.getAttribute(h) != null) to.put(h.key().location().getPath().replace("generic.", ""), p.getAttributeValue(h)); }); }
}
