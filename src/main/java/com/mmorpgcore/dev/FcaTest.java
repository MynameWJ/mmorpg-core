package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.RelicTest.*;
import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.event.RpgEventHandlers;
import com.mmorpgcore.logic.BurstLimit;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/**
 * 測試用：Flame Chase Artifacts 每一件飾品。同一個人戴之前、戴之後各量一次，
 * 再跟「作者自己的程式」算出來的倍數比 (直接呼叫它的 HurtEvent)。sim part = fca@等級@對象@血量比例。
 */
final class FcaTest {
    private FcaTest() {}
    static final String M = "flame_chase_artifacts";
    private static final String[] SLOTS = {"currency_wars_curios", "chrysos_heirs_curios", "titan_inscription", "hatred_inundate", "back", "body", "charm", "head", "feet", "hands"};
    private static java.lang.reflect.Method AUTHOR;

    static double author(LivingEntity victim, DamageSource s, double amount) {
        try {
            if (AUTHOR == null) AUTHOR = Class.forName("com.inolia_zaicek.flame_chase_artifacts.event.HurtEvent").getMethod("hurt", LivingDamageEvent.Pre.class);
            var e = new LivingDamageEvent.Pre(victim, new DamageContainer(s, (float) amount));
            AUTHOR.invoke(null, e);
            return e.getNewDamage();
        } catch (ReflectiveOperationException x) { throw new RuntimeException(x); }
    }

    /** 每一下之前：冷卻歸零、擊殺層數給滿、血量固定，條件才會一樣。 */
    private static void state(Bot b, Mob m, double hp) {
        CompoundTag t = b.p.getPersistentData();
        for (String k : new String[] {"death_curios_cooldown", "substance_decomposition_liquid_time"}) t.putInt(M + ":" + k, 0);
        t.putInt(M + ":kill_red_eye_number", 5); t.putInt(M + ":kill_red_eye_time", 200);
        t.putInt(M + ":deepest_dark_number", 4);
        full(m);
        b.p.setAbsorptionAmount(0);
        b.p.setHealth((float) (b.p.getMaxHealth() * hp));
        BurstLimit.clear(b.p);
    }

    private static final Holder<Attribute>[] ATTR = new Holder[] {Attributes.MAX_HEALTH, Attributes.ATTACK_SPEED, Attributes.ATTACK_DAMAGE, Attributes.ARMOR, Attributes.MOVEMENT_SPEED};

    /** 揮劍、箭、魔法、被打、回血，再接五個屬性。 */
    private static double[] measure(Bot b, Mob m, double hp) {
        double[] v = new double[5 + ATTR.length];
        int n = 60;
        for (int i = 0; i < 25; i++) { state(b, m, hp); ready(b.p); m.invulnerableTime = 0; b.p.attack(m); } // 先打 25 下，把會疊層的疊滿
        for (int i = 0; i < n; i++) { state(b, m, hp); ready(b.p); v[0] += one(m, () -> b.p.attack(m)) / n; }
        for (int i = 0; i < n; i++) { state(b, m, hp); v[1] += one(m, () -> m.hurt(src(b.p, "minecraft:arrow"), 10)) / n; }
        for (int i = 0; i < n; i++) { state(b, m, hp); v[2] += one(m, () -> m.hurt(src(b.p, "minecraft:indirect_magic"), 10)) / n; }
        for (int i = 0; i < n; i++) { state(b, m, hp); RpgEventHandlers.clearHits(b.p); v[3] += one(b.p, () -> b.p.hurt(src(m, "minecraft:mob_attack"), 20)) / n; }
        for (int i = 0; i < n; i++) { state(b, m, 0.3); float h = b.p.getHealth(); b.p.heal(2); v[4] += (b.p.getHealth() - h) / n; }
        for (int i = 0; i < ATTR.length; i++) v[5 + i] = b.p.getAttributeValue(ATTR[i]);
        full(b.p); full(m);
        return v;
    }

    private static void wash(Bot b, Mob m) {
        for (LivingEntity e : new LivingEntity[] {b.p, m}) {
            e.removeAllEffects(); e.clearFire();
            for (String k : List.copyOf(e.getPersistentData().getAllKeys())) if (k.startsWith(M)) e.getPersistentData().remove(k);
        }
    }

    static List<String[]> items() {
        List<String[]> all = new ArrayList<>();
        for (var i : BuiltInRegistries.ITEM) {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(i);
            if (!id.getNamespace().equals(M)) continue;
            for (String s : SLOTS) if (new ItemStack(i).is(TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("curios", s)))) { all.add(new String[] {id.getPath(), s}); break; }
        }
        return all;
    }

    private static void trinket(String[] it, int lv, String foe, double hp) {
        Arena a = arena("飾品");
        a.endless = true;
        a.limit = 300;
        double[][] v = new double[3][];
        a.setup = x -> {
            Bot b = bot(x, "WARRIOR", lv);
            b.brain = null;
            cmd(b.p, "curios clear @s"); cmd(b.p, "curios reset @s");
            for (String s : SLOTS) cmd(b.p, "curios set " + s + " @s 1");
            RpgService.data(b.p).setStat("AGI", 0);
            AttributeUpdater.reapply(b.p);
            b.p.setExperienceLevels(30);
            Mob m = mob(x, foe, lv, 0, 9);
            m.setNoAi(true); m.setSilent(true);
            m.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        };
        a.tick = x -> {
            Bot b = x.bots.get(0);
            Mob m = x.mobs.get(0);
            full(m); full(b.p);
            if (x.time == 10) wash(b, m);
            if (x.time == 40) {
                v[0] = measure(b, m, hp);
                wash(b, m);
                cmd(b.p, "curios replace " + it[1] + " 0 @s with " + M + ":" + it[0]);
            }
            if (x.time != 285) return;
            com.mmorpgcore.compat.CurioCompat.forget();
            boolean worn = com.mmorpgcore.compat.CurioCompat.wearsAny(b.p, List.of(M + ":" + it[0]));
            v[1] = measure(b, m, hp);
            double[] w = new double[2];
            for (int i = 0; i < 100; i++) { state(b, m, hp); w[0] += author(m, src(b.p, "minecraft:player_attack"), v[0][0]) / 100; }
            for (int i = 0; i < 100; i++) { state(b, m, hp); w[1] += author(b.p, src(m, "minecraft:mob_attack"), v[0][3]) / 100; }
            StringBuilder s = new StringBuilder("FCA\t" + it[0] + "\t" + it[1] + "\t" + lv + "\t" + foe + "\t" + hp + "\t" + (worn ? "有戴" : "沒戴上") + f("\t%.3f\t%.3f", w[0] / v[0][0], w[1] / v[0][3]));
            for (int i = 0; i < v[0].length; i++) s.append(f("\t%.3f/%.3f", v[0][i], v[1][i]));
            out(s.toString());
            cmd(b.p, "curios clear @s"); cmd(b.p, "curios reset @s");
            wash(b, m);
        };
    }

    /** 真的打 Boss：什麼都沒戴、蓄能帆、三件特權增傷、黃泉、能戴的全戴。 */
    private static final String[][] SETS = {{}, {"currency_wars_curios 0 energy_sail"},
            {"currency_wars_curios 0 privilege_meteor_fragment_slashing_ship", "currency_wars_curios 1 privilege_orbital_ark", "currency_wars_curios 2 privilege_weapon_master"},
            {"back 0 acheron"},
            {"currency_wars_curios 0 privilege_meteor_fragment_slashing_ship", "currency_wars_curios 1 privilege_orbital_ark", "currency_wars_curios 2 privilege_weapon_master", "back 0 acheron",
             "titan_inscription 0 lance_of_fury", "head 0 evernight", "body 0 cerces", "charm 0 coin_of_whimsy", "feet 0 permansor_terrae", "hands 0 hand_of_shadow"},
            {"currency_wars_curios 0 anti_grav_boots", "currency_wars_curios 1 absolute_heat", "currency_wars_curios 2 firestorm_surge"},
            {"currency_wars_curios 0 privilege_anti_grav_boots", "currency_wars_curios 1 privilege_absolute_heat", "currency_wars_curios 2 firestorm_surge"},
            {"currency_wars_curios 0 firestorm_surge", "currency_wars_curios 1 privilege_weapon_master", "currency_wars_curios 2 privilege_perpetual_motion_machine"}};
    private static List<Integer> CHOSEN = List.of(0, 1, 2, 3, 4);

    private static void fights(int lv, String foe) {
        for (String cls : new String[] {"WARRIOR", "ARCHER", "MAGE", "GUNNER"}) for (int set : CHOSEN) for (int n = 0; n < 3; n++) {
            Arena a = arena("Boss");
            int st = set;
            int[] worn = {0};
            a.limit = 20 * 120;
            a.setup = x -> {
                Bot b = bot(x, cls, lv);
                b.p.removeAllEffects();
                for (String k : List.copyOf(b.p.getPersistentData().getAllKeys())) if (k.startsWith(M)) b.p.getPersistentData().remove(k);
                cmd(b.p, "curios clear @s"); cmd(b.p, "curios reset @s");
                mob(x, foe, lv, 0, 9);
            };
            a.tick = x -> {
                if (x.time != 5) return;
                Bot b = x.bots.get(0);
                for (String s : SETS[st]) { String[] q = s.split(" "); cmd(b.p, "curios replace " + q[0] + " " + q[1] + " @s with " + M + ":" + q[2]); if (com.mmorpgcore.compat.CurioCompat.wearsAny(b.p, List.of(M + ":" + q[2]))) worn[0]++; }
            };
            a.end = x -> { Bot b = x.bots.get(0); double left = x.mobs.stream().filter(LivingEntity::isAlive).mapToDouble(LivingEntity::getHealth).sum() / x.mobHealth;
                out(f("FCA王\t%s\t%d\t%s\t%d\t%d/%d\t%.3f\t%.1f\t%.1f\t%b", foe, lv, cls, st, worn[0], SETS[st].length, left, x.time / 20.0, b.dealt / Math.max(0.05, x.time / 20.0), b.diedAt >= 0));
                cmd(b.p, "curios clear @s"); };
        }
    }

    /** 環境變數 FCA：大表、每級測試時全隊戴哪一組。0 = 不戴。 */
    private static final int KIT = Integer.parseInt(System.getenv().getOrDefault("FCA", "0"));
    private static final String[][] KITS = {{}, {"firestorm_surge", "kill_red_eye", "blooming_step_by_step"},
            {"privilege_meteor_fragment_slashing_ship", "privilege_orbital_ark", "privilege_weapon_master"},
            {"firestorm_surge", "privilege_weapon_master", "privilege_perpetual_motion_machine"},
            {"privilege_absolute_heat", "privilege_anti_grav_boots", "firestorm_surge"},
            {"hatred_inundate/hatred_inundate", "chrysos_heirs_curios/law_curios", "chrysos_heirs_curios/death_curios", "chrysos_heirs_curios/strife_curios", "chrysos_heirs_curios/earth_curios", "chrysos_heirs_curios/time_curios", "chrysos_heirs_curios/passage_curios", "chrysos_heirs_curios/romance_curios", "chrysos_heirs_curios/worldbearing_curios"}};
    static void bare(Bot b) {
        if (KIT == 0) return;
        cmd(b.p, "curios clear @s"); cmd(b.p, "curios reset @s");
        for (String k : List.copyOf(b.p.getPersistentData().getAllKeys())) if (k.startsWith(M)) b.p.getPersistentData().remove(k);
        com.mmorpgcore.compat.CurioCompat.forget();
    }
    private static int missed;
    /** 欄位要過幾拍才會準備好，沒戴上就再戴一次。 */
    static void late(Arena x) {
        if (KIT == 0 || x.time != 2 && x.time != 4 && x.time != 8 && x.time != 14) return;
        for (Bot b : x.bots) for (int i = 0; i < KITS[KIT].length; i++) {
            String[] q = KITS[KIT][i].split("/");
            String slot = q.length > 1 ? q[0] : "currency_wars_curios";
            int at = q.length > 1 ? Math.max(0, i - 1) : i;
            if (KIT == 5 && i == 0 && x.time == 2) cmd(b.p, "curios set chrysos_heirs_curios @s " + (KITS[KIT].length - 1));
            List<String> id = List.of(M + ":" + q[q.length - 1]);
            if (com.mmorpgcore.compat.CurioCompat.wearsAny(b.p, id)) continue;
            cmd(b.p, "curios replace " + slot + " " + at + " @s with " + id.get(0));
            if (x.time == 14 && !com.mmorpgcore.compat.CurioCompat.wearsAny(b.p, id)) out("沒戴上 " + ++missed + " " + b.cls + " " + id.get(0));
        }
    }

    static void register() {
        if (PART.startsWith("fcaboss@")) { String[] q = PART.replace("..", ":").split("@"); if (q.length > 3) CHOSEN = java.util.Arrays.stream(q[3].split(",")).map(Integer::valueOf).toList(); for (String foe : q[2].split(",")) BATCHES.add(() -> fights(Integer.parseInt(q[1]), foe)); return; }
        String[] w = PART.replace("..", ":").split("@"); // fca@60@minecraft:zombie@1.0
        listen();
        BATCHES.add(() -> { var l = items(); out("飾品 " + l.size() + " 件"); });
        for (int from = w.length > 4 ? Integer.parseInt(w[4]) : 0; from < 120; from += 30) {
            int f0 = from;
            BATCHES.add(() -> { var l = items(); for (int i = f0; i < Math.min(l.size(), f0 + 30); i++) trinket(l.get(i), Integer.parseInt(w[1]), w[2], Double.parseDouble(w[3])); });
        }
    }
}
