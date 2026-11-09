package com.mmorpgcore.logic;

import com.mmorpgcore.config.Effect;
import com.mmorpgcore.config.RpgMobSetting;
import com.mmorpgcore.util.RpgRules;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;

/**
 * 依 mob_setting.toml 把「怪物屬性點」分配到各屬性，再換算成 AttributeModifier。
 * 平均模式：點數平均分給權重 > 0 的屬性。
 * 隨機模式：前 guaranteed_levels 級的點數平均分配，其餘點數依 weight 權重逐點隨機骰。
 */
public final class MobScaling {
    private MobScaling() {}

    public static void apply(Mob mob, int level, RpgMobSetting ms) {
        List<RpgMobSetting.MobStat> active = new ArrayList<>();
        for (RpgMobSetting.MobStat s : ms.stats()) {
            if (s.weight() > 0.0) active.add(s);
        }

        if (!active.isEmpty() && level > 1) {
            double[] points = distribute(mob, level, ms, active);

            // 同一個屬性 + 同一種運算方式的效果先加總，再各建立一個 modifier
            Map<String, Double> sums = new LinkedHashMap<>();
            Map<String, Effect> samples = new LinkedHashMap<>();
            for (int i = 0; i < active.size(); i++) {
                for (Effect e : active.get(i).effects()) {
                    if (e.isVirtual()) continue;
                    String key = e.attributeId() + "|" + e.op().name();
                    sums.merge(key, e.totalFor(points[i]), Double::sum);
                    samples.putIfAbsent(key, e);
                }
            }
            for (Map.Entry<String, Double> en : sums.entrySet()) {
                double amount = en.getValue();
                if (amount == 0.0) continue;
                Effect sample = samples.get(en.getKey());
                Holder<Attribute> holder = sample.attribute().orElse(null);
                if (holder == null) continue;
                AttributeInstance inst = mob.getAttribute(holder);
                if (inst == null) continue;
                String path = "mob_level/" + sample.attributeId().replaceAll("[^a-z0-9_.-]", "/")
                        + "/" + sample.op().name().toLowerCase(Locale.ROOT);
                inst.addOrReplacePermanentModifier(new AttributeModifier(RpgRules.id(path), amount, sample.op()));
            }
        }
        mob.setHealth(mob.getMaxHealth());
    }

    private static double[] distribute(Mob mob, int level, RpgMobSetting ms, List<RpgMobSetting.MobStat> active) {
        int n = active.size();
        double[] pts = new double[n];
        double total = (level - 1) * ms.pointsPerLevel();

        if (!ms.randomDistribution()) {
            Arrays.fill(pts, total / n);
            return pts;
        }

        // 隨機模式：保證段平均分配
        double guaranteed = Math.max(0.0, (Math.min(level, ms.guaranteedLevels()) - 1) * ms.pointsPerLevel());
        guaranteed = Math.min(guaranteed, total);
        Arrays.fill(pts, guaranteed / n);

        // 其餘點數：一點一點依權重骰
        double remaining = total - guaranteed;
        int draws = (int) Math.floor(remaining);
        double frac = remaining - draws;
        double sumWeight = 0.0;
        for (RpgMobSetting.MobStat s : active) sumWeight += s.weight();

        for (int d = 0; d < draws; d++) {
            double r = mob.getRandom().nextDouble() * sumWeight;
            int pick = n - 1;
            double acc = 0.0;
            for (int i = 0; i < n; i++) {
                acc += active.get(i).weight();
                if (r < acc) {
                    pick = i;
                    break;
                }
            }
            pts[pick] += 1.0;
        }
        if (frac > 0.0) {
            for (int i = 0; i < n; i++) pts[i] += frac / n;
        }
        return pts;
    }
}
