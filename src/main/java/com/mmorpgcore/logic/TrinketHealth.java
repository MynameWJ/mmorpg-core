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
        double amount = 0.0;
        if (!sources.isEmpty()) {
            double with = total(health, Set.of()), without = total(health, sources);
            if (without > 0.0 && with > without) {
                double times = with / without;
                amount = RpgSetting.get().limitHealth(times) / times - 1.0;
            }
        }
        AttributeModifier old = health.getModifier(LIMIT);
        if (amount > -1.0E-4) {
            if (old != null) health.removeModifier(LIMIT);
        } else if (old == null || Math.abs(old.amount() - amount) > 1.0E-4) {
            health.addOrUpdateTransientModifier(new AttributeModifier(LIMIT, amount, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            if (player.getHealth() > player.getMaxHealth()) player.setHealth(player.getMaxHealth());
        }
    }

    /** 照原版的順序算最大血量，跳過 skip 裡的來源 (模組代號，或飾品欄位的 modifier 代號)。 */
    private static double total(AttributeInstance health, Set<String> skip) {
        double add = health.getBaseValue(), base = 0.0, times = 1.0;
        for (AttributeModifier m : health.getModifiers()) {
            if (m.id().equals(LIMIT) || skip.contains(m.id().getNamespace()) || skip.contains(m.id().toString())) continue;
            switch (m.operation()) {
                case ADD_VALUE -> add += m.amount();
                case ADD_MULTIPLIED_BASE -> base += m.amount();
                case ADD_MULTIPLIED_TOTAL -> times *= 1.0 + m.amount();
            }
        }
        return add * (1.0 + base) * times;
    }
}
