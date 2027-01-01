package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.RelicTest.*;
import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.compat.CurioCompat;
import com.mmorpgcore.entity.TrainingDummy;
import com.mmorpgcore.logic.BurstLimit;
import com.mmorpgcore.logic.Overview;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.network.OverviewPayload;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * 測試用：只拿「整體」分頁上的數字算出一下該打多少，再真的打訓練假人和真的怪，三個數字比。
 * sim part = predict@等級 (每件飾品單獨戴＋隨機五件混戴)、predict@real (真實玩家存檔，環境變數 REALDIR)。
 */
final class PredictCase {
    private PredictCase() {}
    private static final int EACH = 16, HITS = 12;
    private record Load(String name, List<TrinketCase.Item> items, int man) {}

    static void register() { if (System.getenv("SIMDMG") != null) TakeCase.watch();
        RelicTest.listen();
        String w = PART.split("@")[1];
        if (w.equals("real")) { BATCHES.add(() -> { for (int i = 0; i < RealTest.count(); i++) run(RealTest.level(i), RealTest.job(i), List.of(new Load("真實玩家", List.of(), i), new Load("真實玩家", List.of(), i), new Load("真實玩家", List.of(), i))); }); return; }
        if (w.equals("luck")) { // 看運氣的飾品：每種打幾千下
            // 兩種要分開跑：同一個假人先測運氣飾品再穿真實玩家的裝備，幸運一擊率會殘留
            if (!PART.endsWith("@real")) BATCHES.add(() -> { for (String c : new String[] {"WARRIOR", "GUARDIAN", "MAGE"}) luck(60, c, -1); });
            else BATCHES.add(() -> { for (int i = 0; i < RealTest.count(); i++) luck(RealTest.level(i), RealTest.job(i), i); });
            return;
        }
        int lv = Integer.parseInt(w);
        BATCHES.add(() -> { for (String c : new String[] {"GUARDIAN", "WARRIOR", "MAGE", "ARCHER"}) run(lv, c, loads()); });
    }

    private static List<Load> loads() {
        List<TrinketCase.Item> all = TrinketCase.items();
        List<Load> out = new ArrayList<>();
        out.add(new Load("沒戴", List.of(), -1));
        for (var i : all) out.add(new Load("單件", List.of(i), -1));
        Random r = new Random(7);
        var curio = all.stream().filter(i -> i.slot() != null).toList();
        for (int k = 0; k < 80; k++) { List<TrinketCase.Item> five = new ArrayList<>(); for (int j = 0; j < 5; j++) five.add(curio.get(r.nextInt(curio.size()))); out.add(new Load("五件", five, -1)); }
        java.util.Map<String, List<TrinketCase.Item>> sets = new java.util.TreeMap<>(); // L2 Artifacts：最高階五件一套
        for (var i : curio) { var m = java.util.regex.Pattern.compile("(.+)_(head|necklace|body|bracelet|belt)_5").matcher(i.id()); if (m.matches()) sets.computeIfAbsent(m.group(1), k -> new ArrayList<>()).add(i); }
        sets.values().forEach(v -> out.add(new Load("套裝", v, -1)));
        return out;
    }

    private static void run(int lv, String cls, List<Load> loads) {
        Arena a = arena("預測");
        a.endless = true;
        a.limit = 180 + loads.size() * EACH;
        double[][] now = new double[4][];
        a.setup = x -> {
            Bot b = loads.get(0).man >= 0 ? RealTest.make(x, loads.get(0).man) : bot(x, cls, lv);
            b.brain = null;
            Set<String> slots = new HashSet<>();
            for (Load l : loads) for (var i : l.items) if (i.slot() != null && slots.add(i.slot())) cmd(b.p, "curios set " + i.slot() + " @s 5");
            for (String t : new String[] {"mmorpgcore:training_dummy", "mmorpgcore:training_dummy", "minecraft:zombie", "minecraft:warden"}) {
                Mob m = mob(x, t, lv, 0, 2);
                m.setNoAi(true); m.setSilent(true);
                if (m instanceof TrainingDummy d) { d.setDummyLevel(lv); d.setBoss(x.mobs.size() == 2); }
                m.getAttribute(Attributes.ARMOR).setBaseValue(0);
            }
        };
        a.tick = x -> {
            Bot b = x.bots.get(0);
            for (Mob m : x.mobs) m.setHealth(m.getMaxHealth());
            b.p.setHealth(b.p.getMaxHealth());
            int t = (int) x.time - 140;
            if (t < 0 && x.time > 20) for (int i = 0; i < 4; i++) hit(b, x, i, cls); // 戰士連打先疊滿
            if (t < 0 || t / EACH >= loads.size()) return;
            if (t % EACH == 0) for (int i = 0; i < 4; i++) if (x.mobs.get(i).isRemoved()) throw new IllegalStateException("怪不見了 " + i + " " + loads.get(Math.max(0, t / EACH - 1)));
            Load l = loads.get(t / EACH);
            boolean real = l.man >= 0;
            switch (t % EACH) {
                case 0 -> { if (!real || t == 0) TrinketCase.clear(b); }
                case 1, 3, 5 -> {
                    if (real) { RealTest.wear(b, l.man); if (t >= EACH * 2) b.p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY); } // 第三輪改空手
                    else if (t % EACH == 1) for (int i = 0; i < l.items.size(); i++) {
                        var w = l.items.get(i);
                        if (w.slot() == null) TrinketCase.equip(b, w); else cmd(b.p, "curios replace " + w.slot() + " " + i + " @s with " + w.id());
                    }
                }
                case 7, 8, 9 -> { for (int i = 0; i < 2; i++) hit(b, x, i, cls); } // 會越打越強的飾品要先打到穩定
                case 10 -> { CurioCompat.forget(); for (int i = 0; i < 2; i++) hit(b, x, i, cls); } // 先打幾下，面板才量得到
                case 11 -> now[0] = expect(b, cls);
                case 12 -> now[1] = new double[] {hit(b, x, 0, cls), hit(b, x, 1, cls)};
                case 13 -> now[2] = new double[] {hit(b, x, 2, cls), hit(b, x, 3, cls)};
                case 14 -> {
                    now[3] = expect(b, cls);
                    for (int i = 0; i < 2; i++) out(f("預測\t%s\t%s\t%s\t%s\t%.2f\t%.2f\t%.2f\t%.2f", cls, i == 0 ? "小怪" : "Boss", l.name, String.join("+", l.items.stream().map(TrinketCase.Item::id).toList()), now[0][i], now[1][i], now[2][i], now[0][2 + i]));
                }
                default -> { }
            }
        };
        a.end = x -> { TrinketCase.clear(x.bots.get(0)); cmd(x.bots.get(0).p, "curios reset @s"); };
    }

    private static final int ROUNDS = 50, SWINGS = 60;
    private static final String F = FcaTest.M + ":";
    private static final String[][] LUCKY = {{"沒戴"}, {"隨機骰", "random_dice"}, {"特權隨機骰", "privilege_random_dice"}, {"特權隨機骰兩顆", "privilege_random_dice", "privilege_random_dice"},
            {"特權隨機骰三顆", "privilege_random_dice", "privilege_random_dice", "privilege_random_dice"}, {"特權追星", "privilege_chasing_stars"}, {"特權高頻電鋸", "privilege_high_frequency_chainsaw"}, {"特權反衛星狙擊槍", "privilege_anti_satellite_sniper_rifle"},
            {"特權熱血拳", "privilege_hot_blooded_fist"}, {"特權以牙還牙甲", "privilege_tooth_for_tooth_armor"}, {"特權勝利旗", "privilege_flag_of_victory"}, {"特權瘋狂笑話引擎", "privilege_mad_joke_engine"},
            {"骰子＋電鋸＋狙擊槍", "privilege_random_dice", "privilege_high_frequency_chainsaw", "privilege_anti_satellite_sniper_rifle"}};

    /** 每一輪：打假人 60 下 (剛好填滿面板的紀錄)，讀一次面板，再打真的怪 60 下。 */
    private static void luck(int lv, String cls, int man) {
        String[][] sets = man < 0 ? LUCKY : new String[][] {{"原本裝備"}, {"原本裝備＋特權隨機骰", "privilege_random_dice"}};
        Arena a = arena("運氣");
        int each = ROUNDS + 40, warm = 100; // 戰士連打先疊滿
        a.endless = true;
        a.limit = 300 + sets.length * each;
        double[][] sum = new double[2][8]; // 面板總和、最小、最大、假人、真怪、面板次數、面板寫的加傷
        a.setup = x -> {
            Bot b = man >= 0 ? RealTest.make(x, man) : bot(x, cls, lv);
            b.brain = null;
            cmd(b.p, "curios set currency_wars_curios @s 9");
            for (String t : new String[] {"mmorpgcore:training_dummy", "mmorpgcore:training_dummy", "minecraft:zombie", "minecraft:warden"}) {
                Mob m = mob(x, t, lv, 0, 2);
                m.setNoAi(true); m.setSilent(true);
                if (m instanceof TrainingDummy d) { d.setDummyLevel(lv); d.setBoss(x.mobs.size() == 2); }
                m.getAttribute(Attributes.ARMOR).setBaseValue(0);
            }
        };
        a.tick = x -> {
            Bot b = x.bots.get(0);
            for (Mob m : x.mobs) m.setHealth(m.getMaxHealth());
            b.p.setHealth(b.p.getMaxHealth());
            int t = (int) x.time - 40 - warm;
            if (t < 0 && x.time > 20) for (int i = 0; i < 4; i++) hit(b, x, i, cls);
            if (t < 0 || t / each >= sets.length) return;
            String[] w = sets[t / each];
            int k = t % each;
            if (k == 0) { if (man < 0) TrinketCase.clear(b); else if (t == 0) TrinketCase.clear(b); for (double[] v : sum) { java.util.Arrays.fill(v, 0); v[1] = 1e9; } }
            if (man >= 0 && t < each && (k == 1 || k == 3 || k == 5 || k == 9)) RealTest.wear(b, man);
            if (k == 12) for (int i = 1; i < w.length; i++) cmd(b.p, "curios replace currency_wars_curios " + (man < 0 ? i - 1 : 8) + " @s with " + F + w[i]);
            if (k == 10) cmd(b.p, "curios set currency_wars_curios @s 9"); // 穿真實裝備時會把欄位縮回去
            if (k == 18) {
                CurioCompat.forget();
                for (int i = 1; i < w.length; i++) if (!CurioCompat.wornItems(b.p).contains(F + w[i])) out("FAIL 沒戴上 " + cls + " " + w[i]);
            }
            if (k >= 18 && k < 40) for (int i = 0; i < 4; i++) hit(b, x, i, cls); // 連打與會疊層的先疊滿
            if (k < 40) return;
            for (int i = 0; i < 2; i++) {
                double[] v = sum[i];
                v[3] += hit(b, x, i, cls, SWINGS);
                double[] e = expect(b, cls); // 這時候打開 O 面板會看到的數字
                v[0] += e[i]; v[1] = Math.min(v[1], e[i]); v[2] = Math.max(v[2], e[i]); v[6] += e[2 + i];
                v[4] += hit(b, x, 2 + i, cls, SWINGS);
            }
            if (k == each - 1) for (int i = 0; i < 2; i++) { double[] v = sum[i]; out(f("運氣\t%s\t%s\t%s\t%.2f\t%.2f\t%.2f\t%.2f\t%.2f\t%.3f", cls + (man < 0 ? "" : "真"), w[0], i == 0 ? "小怪" : "Boss", v[0] / ROUNDS, v[1], v[2], v[3] / ROUNDS, v[4] / ROUNDS, v[6] / ROUNDS)); }
        };
        a.end = x -> { TrinketCase.clear(x.bots.get(0)); cmd(x.bots.get(0).p, "curios reset @s"); };
    }

    /** 只看面板上的數字。{小怪, Boss, 面板寫的飾品加傷 小怪, Boss} */
    static double[] expect(Bot b, String cls) {
        OverviewPayload o = Overview.of(b.p);
        Function<String, Double> row = k -> o.rows().stream().filter(r -> r.key().equals(k)).findFirst().map(OverviewPayload.Row::value).orElse(Double.NaN);
        String kind = switch (cls) { case "MAGE" -> "damage:MAGIC"; case "ARCHER", "GUNNER" -> "damage:RANGED"; default -> null; };
        double full = 1 + com.mmorpgcore.config.RpgSetting.get().virtualBonus(RpgService.data(b.p), "combo") * (b.p.getMainHandItem().isEmpty() ? 0 : 1); // 戰士連打疊滿 (面板說明有寫)
        if (kind == null) return new double[] {full * row.apply("swing:mob"), full * row.apply("swing:boss"), o.mob().given(), o.boss().given()};
        return new double[] {10 * row.apply(kind) * o.mob().given(), 10 * row.apply(kind) * o.boss().given(), o.mob().given(), o.boss().given()};
    }

    /** 真的打，回傳平均一下多少：假人看它自己顯示的總和，真的怪看扣的傷害。 */
    private static double hit(Bot b, Arena x, int which, String cls) { return hit(b, x, which, cls, HITS); }
    static double hit(Bot b, Arena x, int which, String cls, int n) {
        Mob m = x.mobs.get(which);
        for (int i = 0; i < 4; i++) x.mobs.get(i).setPos(i == which ? b.p.position().add(0, 0, 2) : b.p.position().add(0, 60 + i * 25, 0));
        TrainingDummy d = m instanceof TrainingDummy t ? t : null;
        if (d != null) d.reset();
        double sum = 0;
        for (int i = 0; i < n; i++) {
            full(m); m.invulnerableTime = 0; m.removeAllEffects(); BurstLimit.clear(b.p); b.p.setHealth(b.p.getMaxHealth()); ready(b.p);
            b.p.getMainHandItem().setDamageValue(0); // 打幾千下不要把武器打壞
            b.p.getRandom().setSeed(TrinketCase.seed(i));
            sum += one(m, () -> {
                switch (cls) {
                    case "MAGE" -> m.hurt(src(b.p, "minecraft:indirect_magic"), 10);
                    case "ARCHER", "GUNNER" -> m.hurt(b.p.damageSources().arrow(new Arrow(b.p.serverLevel(), b.p, new ItemStack(Items.ARROW), new ItemStack(Items.BOW)), b.p), 10);
                    default -> b.p.attack(m);
                }
            });
        }
        var data = m.getData(com.mmorpgcore.data.ModAttachments.MOB_DATA);
        return (d != null ? d.total(b.p.getUUID()) : sum * Math.max(1, data.getGuard())) / n;
    }
}
