package com.mmorpgcore.logic;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgFormat;
import com.mmorpgcore.util.RpgRules;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/**
 * 裝備超過等級時打折：盔甲值、盔甲強度、保護附魔與武器超過該等級上限的部分只發揮一部分。
 * 盔甲直接修改屬性，所以畫面上的護甲條就是實際效果。本模組自己給的護甲 (體質、種族、女僕等級) 不打折。
 */
public final class GearScaling {
    private GearScaling() {}

    private static final ResourceLocation ID = RpgRules.id("gear_limit");

    public static void update(LivingEntity entity, int level) {
        RpgSetting s = RpgSetting.get();
        boolean before = limited(entity, Attributes.ARMOR) || limited(entity, Attributes.ARMOR_TOUGHNESS);
        double[] armor = limit(entity, Attributes.ARMOR, s, s.armorLimit(level));
        double[] tough = limit(entity, Attributes.ARMOR_TOUGHNESS, s, s.toughnessLimit(level));
        boolean now = limited(entity, Attributes.ARMOR) || limited(entity, Attributes.ARMOR_TOUGHNESS);
        if (now && !before && entity instanceof ServerPlayer player) {
            RpgService.actionBar(player, "§e裝備超過目前等級，升級後會發揮全力　§f盔甲 " + show(armor) + "　強度 " + show(tough));
        }
    }

    /** 武器超過等級時的傷害倍率。呼叫前要先排除槍械與法術。original = 還沒扣護甲的傷害。 */
    public static double weaponFactor(LivingEntity attacker, int level, DamageSource source, LivingEntity victim, double original) {
        return weaponFactor(attacker, level, source, victim, original, withoutOwn(attacker, Attributes.ATTACK_DAMAGE), withoutOwn(attacker, Attributes.ATTACK_SPEED));
    }

    /** 同上，但自己指定攻擊力與攻速 (算「沒戴飾品時會打幾折」用)。 */
    static double weaponFactor(LivingEntity attacker, int level, DamageSource source, LivingEntity victim, double original, double attack, double speed) {
        RpgSetting s = RpgSetting.get();
        if (source.getDirectEntity() instanceof Projectile) {
            return original <= 0.0 ? 1.0 : s.limitBow(original, level) / original;
        }
        if (source.getDirectEntity() != attacker || !(attacker.level() instanceof ServerLevel server)) return 1.0;
        if (!source.is(DamageTypes.PLAYER_ATTACK) && !source.is(DamageTypes.MOB_ATTACK) && !source.is(DamageTypes.MOB_ATTACK_NO_AGGRO)
                && !(attacker instanceof net.minecraft.server.level.ServerPlayer p && com.mmorpgcore.event.RpgEventHandlers.ownType(source, p))) return 1.0;
        double power = EnchantmentHelper.modifyDamage(server, attacker.getWeaponItem(), victim, source,
                (float) attack);
        // 慢的武器單下比較痛是正常的；怪物受傷後有無敵時間，所以攻速超過 2 不再加算
        if (attacker instanceof Player) power *= Math.min(2.0, speed) / 1.6;
        return power <= 0.0 ? 1.0 : s.limitWeapon(power, level) / power;
    }

    /** 保護附魔超過等級時，附魔減傷要乘上的倍率。 */
    public static double protectionFactor(LivingEntity entity, int level, DamageSource source) {
        if (!(entity.level() instanceof ServerLevel server)) return 1.0;
        double points = EnchantmentHelper.getDamageProtection(server, entity, source);
        if (points <= 0.0) return 1.0;
        // 原版最多算 20 點；Apothic Attributes 每點 2.5%、最多 85% = 34 點
        double counted = Math.min(points, ModCompat.isLoaded(ModCompat.APOTHIC_ATTRIBUTES) ? 34.0 : 20.0);
        return Math.min(1.0, RpgSetting.get().limitProtection(points, level) / counted);
    }

    /** 屬性值，但不含本模組給的加成 (屬性點、種族等)。 */
    private static double withoutOwn(LivingEntity entity, Holder<Attribute> attribute) {
        AttributeInstance inst = entity.getAttribute(attribute);
        if (inst == null) return 0.0;
        double add = inst.getBaseValue();
        double mulBase = 0.0;
        double mulTotal = 1.0;
        for (AttributeModifier m : inst.getModifiers()) {
            if (m.id().getNamespace().equals(MmorpgCore.MODID)) continue;
            switch (m.operation()) {
                case ADD_VALUE -> add += m.amount();
                case ADD_MULTIPLIED_BASE -> mulBase += m.amount();
                case ADD_MULTIPLIED_TOTAL -> mulTotal *= 1.0 + m.amount();
            }
        }
        return add * (1.0 + mulBase) * mulTotal;
    }

    private static String show(double[] v) {
        return v[0] == v[1] ? RpgFormat.num(v[0]) : RpgFormat.num(v[0]) + " → §c" + RpgFormat.num(v[1]) + "§f";
    }

    private static boolean limited(LivingEntity entity, Holder<Attribute> attribute) {
        AttributeInstance inst = entity.getAttribute(attribute);
        return inst != null && inst.hasModifier(ID);
    }

    /** 回傳 {打折前, 打折後}。 */
    private static double[] limit(LivingEntity entity, Holder<Attribute> attribute, RpgSetting s, double allowed) {
        AttributeInstance inst = entity.getAttribute(attribute);
        if (inst == null) return new double[] {0, 0};
        double add = inst.getBaseValue();
        double mulBase = 0.0;
        double mulTotal = 1.0;
        for (AttributeModifier m : inst.getModifiers()) {
            if (m.id().equals(ID)) continue;
            switch (m.operation()) {
                case ADD_VALUE -> {
                    add += m.amount();
                    if (m.id().getNamespace().equals(MmorpgCore.MODID)) allowed += Math.max(0.0, m.amount());
                }
                case ADD_MULTIPLIED_BASE -> mulBase += m.amount();
                case ADD_MULTIPLIED_TOTAL -> mulTotal *= 1.0 + m.amount();
            }
        }
        double raw = add * (1.0 + mulBase) * mulTotal;
        double result = s.limitGear(raw, allowed);
        double amount = raw > 0.0 ? result / raw - 1.0 : 0.0;
        AttributeModifier old = inst.getModifier(ID);
        if (amount > -1.0E-6) {
            if (old != null) inst.removeModifier(ID);
        } else if (old == null || Math.abs(old.amount() - amount) > 1.0E-6) {
            inst.addOrUpdateTransientModifier(new AttributeModifier(ID, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        return new double[] {raw, result};
    }
}
