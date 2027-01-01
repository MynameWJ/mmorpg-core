package com.mmorpgcore.logic;

import com.mmorpgcore.compat.MaidCompat;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.MaidRpgData;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.network.SyncMaidPayload;
import com.mmorpgcore.util.RpgRules;
import com.mmorpgcore.util.RpgRules.XpSource;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.network.PacketDistributor;

/** 女僕的等級：升級公式與上限和玩家相同，但沒有種族、職業與配點，能力隨等級自動成長。 */
public final class MaidService {
    private MaidService() {}

    /** 有開啟女僕等級時的女僕。 */
    public static boolean isMaid(Entity entity) {
        return entity instanceof Mob && MaidCompat.isMaid(entity.getType()) && RpgSetting.get().maidEnabled();
    }

    /** 不是女僕 (或功能關閉) 時回傳 null。 */
    public static MaidRpgData data(Entity entity) {
        return isMaid(entity) ? entity.getData(ModAttachments.MAID_DATA) : null;
    }

    /** 進入世界或設定變更後：骰資質、清掉怪物等級，並依等級套用血量與護甲。 */
    public static void refresh(Mob maid) {
        if (!MaidCompat.isMaid(maid.getType())) return;
        if (maid.hasData(ModAttachments.MOB_DATA)) { // 舊版曾把女僕當成怪物給等級
            MobScaling.clear(maid);
            maid.removeData(ModAttachments.MOB_DATA);
            if (maid.hasCustomName() && maid.getCustomName().getString().startsWith("[Lv.")) maid.setCustomName(null);
        }
        RpgSetting s = RpgSetting.get();
        MaidRpgData d = maid.getData(ModAttachments.MAID_DATA);
        if (!d.hasRolls()) d.roll(maid.getRandom());
        int grown = s.maidEnabled() ? d.getLevel() - 1 : 0;
        float ratio = maid.getHealth() / Math.max(1.0F, maid.getMaxHealth());
        modify(maid, Attributes.MAX_HEALTH, "maid_level/health", grown * s.maidHealthPerLevel());
        modify(maid, Attributes.ARMOR, "maid_level/armor", grown * s.maidArmorPerLevel());
        if (maid.isAlive()) maid.setHealth(Math.max(1.0F, maid.getMaxHealth() * ratio));
        sync(maid);
    }

    private static void modify(Mob maid, Holder<Attribute> attribute, String path, double amount) {
        AttributeInstance inst = maid.getAttribute(attribute);
        if (inst == null) return;
        if (amount == 0.0D) inst.removeModifier(RpgRules.id(path));
        else inst.addOrReplacePermanentModifier(
                new AttributeModifier(RpgRules.id(path), amount, AttributeModifier.Operation.ADD_VALUE));
    }

    /** 依這隻女僕的資質給經驗，回傳實際獲得的經驗值。 */
    public static double grantXp(Mob maid, double baseXp, XpSource source) {
        MaidRpgData d = data(maid);
        if (d == null) return 0.0D;
        double amount = Math.max(0.0D, baseXp * d.multiplier(source));
        addXp(maid, amount, RpgSetting.get().maxLevelsPerGain());
        return amount;
    }

    public static void addRawXp(Mob maid, double amount) { addXp(maid, amount, 0); }

    private static void addXp(Mob maid, double amount, int cap) {
        MaidRpgData d = data(maid);
        if (d == null) return;
        RpgSetting s = RpgSetting.get();
        int before = d.getLevel();
        d.setXp(d.getXp() + amount);
        int stop = cap > 0 ? Math.min(s.maxLevel(), before + cap) : s.maxLevel();
        while (d.getLevel() < stop && d.getXp() >= s.requiredXp(RpgRules.NONE, d.getLevel())) {
            d.setXp(d.getXp() - s.requiredXp(RpgRules.NONE, d.getLevel()));
            d.setLevel(d.getLevel() + 1);
        }
        if (d.getLevel() >= s.maxLevel() || d.getXp() >= s.requiredXp(RpgRules.NONE, d.getLevel())) d.setXp(0.0D);
        if (d.getLevel() == before) {
            sync(maid);
            return;
        }
        refresh(maid);
        maid.level().playSound(null, maid.blockPosition(), SoundEvents.PLAYER_LEVELUP, SoundSource.NEUTRAL, 0.6F, 1.4F);
        if (maid instanceof OwnableEntity pet && pet.getOwner() instanceof ServerPlayer owner) {
            owner.sendSystemMessage(com.mmorpgcore.util.Tr.to(owner, "§6[RPG] §d").append(maid.getDisplayName())
                    .append(com.mmorpgcore.util.Tr.to(owner, " §f升級了！現在是 §aLv." + d.getLevel())));
        }
    }

    public static void setLevel(Mob maid, int level) {
        MaidRpgData d = data(maid);
        if (d == null) return;
        d.setLevel(Math.min(level, RpgSetting.get().maxLevel()));
        d.setXp(0.0D);
        refresh(maid);
    }

    /** 挖礦 / 農業 / 飲食經驗隨等級成長，和玩家相同。 */
    public static double lifeScale(Mob maid) {
        MaidRpgData d = data(maid);
        return d == null ? 1.0D : 1.0D + (d.getLevel() - 1) * RpgSetting.get().lifeXpPerLevel();
    }

    private static void sync(Mob maid) {
        if (!maid.level().isClientSide()) PacketDistributor.sendToPlayersTrackingEntity(maid, payload(maid));
    }

    public static SyncMaidPayload payload(Mob maid) {
        return new SyncMaidPayload(maid.getId(), maid.getData(ModAttachments.MAID_DATA).snapshot());
    }
}
