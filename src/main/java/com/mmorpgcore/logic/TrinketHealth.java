package com.mmorpgcore.logic;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.compat.CurioCompat;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;

/**
 * 其他模組的飾品加的最大血量：跟「拿掉那些飾品」比，超過幾倍的部分打折。
 * 飾品給的狀態效果 (包括旁邊隊友的光環) 也算。七咒類道具、食物、裝備與本模組自己的加成都不算在內。
 */
public final class TrinketHealth {
    private TrinketHealth() {}

    private static final ResourceLocation LIMIT = ResourceLocation.fromNamespaceAndPath(MmorpgCore.MODID, "trinket_health");
    private static final double AURA = 32.0;

    public static void update(ServerPlayer player) {
        AttributeInstance health = player.getAttribute(Attributes.MAX_HEALTH);
        if (health == null) return;
        List<String> known = ConfigManager.mob().trinketMods();
        Set<String> sources = new HashSet<>(CurioCompat.otherSources(player, known));
        for (Player near : player.level().players()) {
            if (near != player && near.distanceToSqr(player) <= AURA * AURA) for (String s : CurioCompat.otherSources(near, known)) if (s.indexOf(':') < 0) sources.add(s);
        }
        double amount = 0.0, gained = 1.0;
        if (!sources.isEmpty()) {
            double with = total(health, Set.of()), without = total(health, sources);
            if (without > 0.0 && with > without) {
                double times = with / without;
                gained = RpgSetting.get().limitHealth(times);
                amount = gained / times - 1.0;
            }
        }
        if (gained > 1.0) GAINED.put(player, gained); else GAINED.remove(player);
        shield(player, sources);
        AttributeModifier old = health.getModifier(LIMIT);
        if (amount > -1.0E-4) {
            if (old != null) health.removeModifier(LIMIT);
        } else if (old == null || Math.abs(old.amount() - amount) > 1.0E-4) {
            health.addOrUpdateTransientModifier(new AttributeModifier(LIMIT, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            if (player.getHealth() > player.getMaxHealth()) player.setHealth(player.getMaxHealth());
        }
    }

    private static final java.util.Map<ServerPlayer, Double> GAINED = new java.util.WeakHashMap<>();
    /** 飾品把最大血量變成幾倍 (打折後)。 */
    static double gained(ServerPlayer player) { return GAINED.getOrDefault(player, 1.0); }

    private static final ResourceLocation SHIELD = ResourceLocation.fromNamespaceAndPath(MmorpgCore.MODID, "trinket_shield");

    /** 飾品給的吸收護盾 (黃心) 最多是最大血量的幾成。自己吃金蘋果得到的不算。 */
    private static void shield(ServerPlayer player, Set<String> from) {
        AttributeInstance most = player.getAttribute(Attributes.MAX_ABSORPTION);
        if (most == null) return;
        double share = RpgSetting.get().trinketShield(), amount = 0.0;
        if (share < 1.0 && !from.isEmpty() && !CurioCompat.cursed(player)) {
            Set<String> sources = new HashSet<>(from);
            if (TrinketHeal.gifted(player, net.minecraft.world.effect.MobEffects.ABSORPTION)) sources.add("minecraft:effect.absorption");
            double with = total(most, Set.of()), without = total(most, sources), cap = without + Math.max(Math.min(share, 0.1), share - (gained(player) - 1.0)) * player.getMaxHealth();
            if (with > cap) amount = cap / with - 1.0;
        }
        AttributeModifier old = most.getModifier(SHIELD);
        if (amount > -1.0E-4) {
            if (old != null) most.removeModifier(SHIELD);
        } else if (old == null || Math.abs(old.amount() - amount) > 1.0E-4) {
            most.addOrUpdateTransientModifier(new AttributeModifier(SHIELD, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        if (amount < 0.0 && player.getAbsorptionAmount() > player.getMaxAbsorption()) player.setAbsorptionAmount(player.getMaxAbsorption());
    }

    /** 其他模組的飾品 (含它給的力量、急迫) 讓普攻變成幾倍：{攻擊力, 每秒能打中幾下 (受傷無敵時間，最多 2 下)}。沒戴 = 1。 */
    public static double[] power(ServerPlayer player, int level, net.minecraft.world.damagesource.DamageSource source, net.minecraft.world.entity.LivingEntity target) {
        Set<String> sources = new HashSet<>(CurioCompat.otherSources(player, ConfigManager.mob().trinketMods()));
        if (sources.isEmpty()) return new double[] {1.0, 1.0};
        if (TrinketHeal.gifted(player, net.minecraft.world.effect.MobEffects.DAMAGE_BOOST)) sources.add("minecraft:effect.strength");
        if (TrinketHeal.gifted(player, net.minecraft.world.effect.MobEffects.DIG_SPEED)) sources.add("minecraft:effect.haste");
        AttributeInstance attack = player.getAttribute(Attributes.ATTACK_DAMAGE), speed = player.getAttribute(Attributes.ATTACK_SPEED);
        double times = 1.0, fast = 1.0;
        if (attack != null) { double without = total(attack, sources); if (without > 0.0) times = Math.max(1.0, total(attack, Set.of()) / without); }
        if (speed != null) { double without = Math.min(2.0, total(speed, sources)); if (without > 0.0) fast = Math.max(1.0, Math.min(2.0, total(speed, Set.of())) / without); }
        if (attack != null && speed != null && (times > 1.0 || total(speed, sources) < total(speed, Set.of()))) { // 武器超過等級本來就會打折，飾品加的那段已經被扣過的不重複扣
            Set<String> plain = new HashSet<>(sources);
            plain.add(MmorpgCore.MODID);
            double with = GearScaling.weaponFactor(player, level, source, target, 1.0), without = GearScaling.weaponFactor(player, level, source, target, 1.0, total(attack, plain), total(speed, plain));
            if (without > 0.0) times *= with / without;
        }
        return new double[] {times, fast};
    }

    /** 照原版的順序算屬性，跳過 skip 裡的來源 (模組代號，或飾品欄位的 modifier 代號)。 */
    static double total(AttributeInstance health, Set<String> skip) {
        double add = health.getBaseValue(), base = 0.0, times = 1.0;
        for (AttributeModifier m : health.getModifiers()) {
            if (m.id().equals(LIMIT) || m.id().equals(SHIELD) || skip.contains(m.id().getNamespace()) || skip.contains(m.id().toString())) continue;
            switch (m.operation()) {
                case ADD_VALUE -> add += m.amount();
                case ADD_MULTIPLIED_BASE -> base += m.amount();
                case ADD_MULTIPLIED_TOTAL -> times *= 1.0 + m.amount();
            }
        }
        return add * (1.0 + base) * times;
    }
}
