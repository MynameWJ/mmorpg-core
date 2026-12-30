package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.logic.ClassAbilities;
import com.mmorpgcore.logic.BurstLimit;
import java.util.List;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Mob;

/** 測試用：各模組飾品每秒回多少血。sim part = heal@等級。戰鬥中 / 沒在戰鬥各 20 秒，血量固定在三成。 */
final class HealCase {
    private HealCase() {}
    private static final String F = FcaTest.M + ":", C = "currency_wars_curios ";
    private static final String[][] CASES = {
            {"沒戴飾品"}, {"逐火 特權絕對熱量＋特權反重力靴＋烈焰風暴", C + "0 " + F + "privilege_absolute_heat", C + "1 " + F + "privilege_anti_grav_boots", C + "2 " + F + "firestorm_surge"},
            {"逐火 絕對熱量", C + "0 " + F + "absolute_heat"}, {"Artifacts 吸血手套", "hands 0 artifacts:vampiric_glove"}, {"Aether 再生石", "accessories 0 aether:regeneration_stone"},
            {"＋再生藥水（戴逐火 擊殺紅眼）", C + "0 " + F + "kill_red_eye"}, {"＋本模組回血（戴逐火 擊殺紅眼）", C + "0 " + F + "kill_red_eye"}, {"＋自然回血（戴逐火 擊殺紅眼）", C + "0 " + F + "kill_red_eye"}};

    static void register() {
        int lv = Integer.parseInt(PART.split("@")[1]);
        for (int c = 0; c < CASES.length; c++) for (boolean fight : new boolean[] {true, false}) { int k = c; BATCHES.add(() -> run(k, lv, fight)); }
    }

    private static boolean equip(Bot b, String id) {
        try {
            Class<?> c = Class.forName("io.wispforest.accessories.api.AccessoriesCapability");
            Object cap = c.getMethod("get", net.minecraft.world.entity.LivingEntity.class).invoke(null, b.p);
            return c.getMethod("attemptToEquipAccessory", net.minecraft.world.item.ItemStack.class).invoke(cap, new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(id)))) != null;
        } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }

    private static void run(int k, int lv, boolean fight) {
        String[] w = CASES[k];
        Arena a = arena("回血");
        a.endless = true;
        a.limit = 480;
        double[] sum = {0};
        int[] worn = {0};
        a.setup = x -> {
            Bot b = bot(x, "WARRIOR", lv);
            b.brain = null;
            b.p.removeAllEffects();
            for (String key : List.copyOf(b.p.getPersistentData().getAllKeys())) if (key.startsWith(FcaTest.M)) b.p.getPersistentData().remove(key);
            cmd(b.p, "curios clear @s"); cmd(b.p, "curios reset @s");
            Mob m = mob(x, "minecraft:zombie", lv, 0, 2);
            m.setNoAi(true); m.setSilent(true);
        };
        a.tick = x -> {
            Bot b = x.bots.get(0);
            Mob m = x.mobs.get(0);
            m.setHealth(m.getMaxHealth());
            if (x.time == 5 || x.time == 12) for (int i = 1; i < w.length; i++) { String[] q = w[i].split(" "); if (q[0].equals("accessories")) { worn[0] += equip(b, q[2]) ? 1 : 0; continue; } cmd(b.p, "curios replace " + q[0] + " " + q[1] + " @s with " + q[2]); }
            if (x.time < 60) { b.p.setHealth(b.p.getMaxHealth() * 0.3F); return; }
            if (x.time == 60) { com.mmorpgcore.compat.CurioCompat.forget(); for (int i = 1; i < w.length; i++) if (com.mmorpgcore.compat.CurioCompat.wearsAny(b.p, List.of(w[i].split(" ")[2]))) worn[0]++; }
            if (x.time >= 460) return;
            b.p.getFoodData().setFoodLevel(k == 7 ? 20 : 10); b.p.getFoodData().setSaturation(k == 7 ? 5 : 0);
            if (k == 5 && x.time == 61) b.p.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 600, 2));
            if (k == 6 && x.time % 20 == 0) b.p.heal(b.p.getMaxHealth() * 0.05F);
            if (fight) { ClassAbilities.markCombat(b.p); if (x.time % 12 == 0) { BurstLimit.clear(b.p); m.invulnerableTime = 0; b.p.attack(m); } }
            sum[0] += Math.max(0, b.p.getHealth() - b.p.getMaxHealth() * 0.3) / b.p.getMaxHealth();
            b.p.setHealth(b.p.getMaxHealth() * 0.3F);
        };
        a.end = x -> { Bot b = x.bots.get(0); out(f("格回\t%s\t%s\t戴%d/%d\t每秒%.2f%%", w[0], fight ? "戰鬥中" : "脫戰", worn[0], w.length - 1, 100 * sum[0] / 20)); cmd(b.p, "curios clear @s"); cmd(b.p, "curios reset @s"); };
    }
}
