package com.mmorpgcore.logic;

import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

/** 屬性頁顯示的「對同級怪的實際減傷」：gear = 護甲與保護附魔 (含打折)，job = 主職的最後減傷，total = 合計。都是 0~1。 */
public record Mitigation(float gear, float job, float total) {
    public static final Mitigation NONE = new Mitigation(0F, 0F, 0F);
    public static final StreamCodec<ByteBuf, Mitigation> CODEC = StreamCodec.composite(ByteBufCodecs.FLOAT, Mitigation::gear,
            ByteBufCodecs.FLOAT, Mitigation::job, ByteBufCodecs.FLOAT, Mitigation::total, Mitigation::new);

    /** 客戶端目前收到的數值。 */
    public static volatile Mitigation current = NONE;

    /** 以「同級一般怪的一下，約標準血量的四分之一」來算，和實際戰鬥用同樣的公式。 */
    public static Mitigation of(ServerPlayer p) {
        int level = RpgService.data(p).getLevel();
        double hit = ConfigManager.mob().standardHealth(level) * 0.4;
        double armor = Math.min(30.0, p.getAttributeValue(Attributes.ARMOR));
        double tough = p.getAttributeValue(Attributes.ARMOR_TOUGHNESS);
        double left = 1.0 - Math.max(armor / 5.0, Math.min(20.0, armor - hit / (2.0 + tough / 4.0))) / 25.0;
        DamageSource source = p.damageSources().generic();
        double points = Math.min(20.0, EnchantmentHelper.getDamageProtection(p.serverLevel(), p, source));
        left *= 1.0 - points / 25.0 * GearScaling.protectionFactor(p, level, source);
        double gear = ConfigManager.mob().playerGearBlock(1.0 - left);
        double job = 1.0 - ClassAbilities.ownReduction(p, false);
        return new Mitigation((float) gear, (float) job, (float) (1.0 - (1.0 - gear) * (1.0 - job)));
    }
}
