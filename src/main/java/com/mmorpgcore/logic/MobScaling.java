package com.mmorpgcore.logic;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.Effect;
import com.mmorpgcore.config.RpgMobSetting;
import com.mmorpgcore.data.MobLevelData;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.util.RpgRules;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/**
 * 依 mob_setting.toml 把「怪物屬性點」分配到各屬性，再換算成 AttributeModifier。
 * 平均模式：點數平均分給權重 > 0 的屬性。
 * 隨機模式：前 guaranteed_levels 級的點數平均分配，其餘點數依 weight 權重逐點隨機骰。
 */
public final class MobScaling {
    /** 怪物專用特殊效果：所有傷害的加成 (近戰、箭、爆炸、法術都算)。 */
    public static final String MOB_DAMAGE = "mmorpgcore:mob_damage";

    private MobScaling() {}

    public static void apply(Mob mob, int level, RpgMobSetting ms) {
        List<RpgMobSetting.MobStat> active = new ArrayList<>();
        for (RpgMobSetting.MobStat s : ms.stats()) {
            if (s.weight() > 0.0) active.add(s);
        }

        clear(mob);
        RpgMobSetting.TierDef tier = ms.tierDef(mob.getType());
        double strength = ms.strengthFactor(mob.getType());
        double damage = 1.0;
        AttributeInstance health = mob.getAttribute(Attributes.MAX_HEALTH);
        // 原版血量 (含其他模組與裝備的加成) 越高，等級加的比例越少
        double healthShare = health == null ? 1.0 : ms.growthShare(uncapped(health), tier.healthReference());

        if (!active.isEmpty() && level > 1) {
            double[] points = distribute(mob, level, ms, active);

            // 同一個屬性 + 同一種運算方式的效果先加總，再各建立一個 modifier
            Map<String, Double> sums = new LinkedHashMap<>();
            Map<String, Effect> samples = new LinkedHashMap<>();
            for (int i = 0; i < active.size(); i++) {
                for (Effect e : active.get(i).effects()) {
                    if (e.isVirtual() && !e.attributeId().equals(MOB_DAMAGE)) continue;
                    String key = e.attributeId() + "|" + e.op().name();
                    sums.merge(key, e.totalFor(points[i]), Double::sum);
                    samples.putIfAbsent(key, e);
                }
            }
            for (Map.Entry<String, Double> en : sums.entrySet()) {
                double amount = en.getValue();
                if (amount == 0.0) continue;
                Effect sample = samples.get(en.getKey());
                if (sample.attributeId().equals(MOB_DAMAGE)) {
                    damage += amount * tier.damageGrowthAt(level);
                    continue;
                }
                if (sample.attributeId().equals("minecraft:generic.max_health")) amount *= tier.healthGrowth() * healthShare;
                Holder<Attribute> holder = sample.attribute().orElse(null);
                if (holder == null) continue;
                AttributeInstance inst = mob.getAttribute(holder);
                if (inst == null) continue;
                String path = "mob_level/" + sample.attributeId().replaceAll("[^a-z0-9_.-]", "/")
                        + "/" + sample.op().name().toLowerCase(Locale.ROOT);
                inst.addOrReplacePermanentModifier(new AttributeModifier(RpgRules.id(path), amount, sample.op()));
            }
        }

        MobLevelData data = mob.getData(ModAttachments.MOB_DATA);
        double body = data.getBody() * ms.bodyVariance(mob.getType());
        data.setDamage(Math.max(0.0, damage * strength * tier.lateDamageAt(level) * (1.0 - body)));
        data.setGrowth(damage);
        data.setGuard(1.0);
        if (health != null) {
            health.addOrReplacePermanentModifier(new AttributeModifier(RpgRules.id("mob_level/strength"),
                    strength * tier.lateHealthAt(level) * (1.0 + body) - 1.0, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            data.setGuard(Math.max(1.0, uncapped(health) / Math.max(1.0, health.getValue())));
        }
        mob.setHealth(mob.getMaxHealth());
    }

    /**
     * 這一下攻擊的傷害倍率。用「原始傷害」判斷，所以穿裝、鑽石劍、力量附魔、模組怪寫死的招式都算在內：
     * 普通攻擊完整吃到等級成長，本來就很痛的攻擊只多一點。
     */
    public static double hitFactor(Mob mob, MobLevelData data, double raw, boolean onPlayer, RpgMobSetting ms) {
        double growth = data.getGrowth();
        if (growth <= 1.0 || raw <= 0.0) return data.getDamage();
        double reference = ms.tierDef(mob.getType()).damageReference();
        if (onPlayer && mob.level().getDifficulty() == Difficulty.HARD) reference *= 1.5; // 困難模式原版就乘過 1.5
        return data.getDamage() / growth * (1.0 + (growth - 1.0) * ms.growthShare(raw, reference) * ms.weakShare(mob.getType(), raw, reference));
    }

    /** 單下傷害上限：一半以內照算，越接近上限增加得越慢。直接截斷的話，鐵裝和鑽裝被打會一樣痛。 */
    public static double softLimit(double damage, double limit) {
        double knee = limit / 2.0;
        return damage <= knee ? damage : knee + knee * (1.0 - Math.exp(-(damage - knee) / knee));
    }

    /** 設定變更後重新計算：等級不變 (只夾在新的上下限內)，血量維持原本的百分比。 */
    public static void refresh(Mob mob, RpgMobSetting ms) {
        MobLevelData data = mob.getData(ModAttachments.MOB_DATA);
        float ratio = mob.getHealth() / Math.max(1.0F, mob.getMaxHealth());
        data.setLevel(Mth.clamp(data.getLevel(), ms.minLevel(), ms.maxLevel()));
        apply(mob, data.getLevel(), ms);
        mob.setHealth(mob.getMaxHealth() * ratio);
    }

    /** 移除本模組加在怪物身上的所有數值。 */
    public static void clear(Mob mob) {
        for (Holder.Reference<Attribute> holder : BuiltInRegistries.ATTRIBUTE.holders().toList()) {
            AttributeInstance inst = mob.getAttribute(holder);
            if (inst == null) continue;
            for (AttributeModifier m : List.copyOf(inst.getModifiers())) {
                if (m.id().getNamespace().equals(MmorpgCore.MODID) && m.id().getPath().startsWith("mob_level/")) {
                    inst.removeModifier(m.id());
                }
            }
        }
    }

    /** 不受遊戲上限 (1024) 限制時的屬性值。 */
    /** 本模組讓這隻怪的血量變成原本的幾倍。 */
    public static double healthGrowth(LivingEntity mob) {
        AttributeInstance health = mob.getAttribute(Attributes.MAX_HEALTH);
        if (health == null) return 1.0;
        double base = health.getBaseValue(), mulBase = 0.0, mulTotal = 1.0;
        for (AttributeModifier m : health.getModifiers()) {
            if (m.id().getNamespace().equals(com.mmorpgcore.MmorpgCore.MODID)) continue;
            switch (m.operation()) {
                case ADD_VALUE -> base += m.amount();
                case ADD_MULTIPLIED_BASE -> mulBase += m.amount();
                case ADD_MULTIPLIED_TOTAL -> mulTotal *= 1.0 + m.amount();
            }
        }
        double own = base * (1.0 + mulBase) * mulTotal;
        return own <= 0.0 ? 1.0 : Math.max(1.0, uncapped(health) / own);
    }

    private static double uncapped(AttributeInstance inst) {
        double base = inst.getBaseValue();
        double mulBase = 0.0;
        double mulTotal = 1.0;
        for (AttributeModifier m : inst.getModifiers()) {
            switch (m.operation()) {
                case ADD_VALUE -> base += m.amount();
                case ADD_MULTIPLIED_BASE -> mulBase += m.amount();
                case ADD_MULTIPLIED_TOTAL -> mulTotal *= 1.0 + m.amount();
            }
        }
        return base * (1.0 + mulBase) * mulTotal;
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
