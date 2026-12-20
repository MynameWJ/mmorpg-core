package com.mmorpgcore.logic;

import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.RpgRules;
import com.mmorpgcore.util.RpgRules.XpSource;
import com.mmorpgcore.util.RpgSync;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.util.FakePlayer;

/** 經驗、升級、熟練度的核心邏輯 (事件處理器與指令共用)。數值全部來自 RpgSetting。 */
public final class RpgService {
    private RpgService() {}

    public static PlayerRpgData data(Player player) {
        return player.getData(ModAttachments.PLAYER_DATA);
    }

    /** 排除 FakePlayer (自動礦機、農場機器人)，防止被用來掛機刷經驗。 */
    public static boolean isRealPlayer(Entity entity) {
        return entity instanceof ServerPlayer && !(entity instanceof FakePlayer);
    }

    public static void actionBar(ServerPlayer player, String text) {
        player.displayClientMessage(Component.literal(text), true);
    }

    /** 依職業倍率、種族加成、生活熟練度加成、加倍券計算並給予經驗，回傳實際獲得的經驗值。 */
    public static double grantXp(ServerPlayer player, double baseXp, XpSource source) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = data(player);

        double multiplier = s.classMultiplier(d.getPlayerClass(), source)
                * (1.0 + s.virtualBonus(d, "xp_bonus"));
        if (source != XpSource.COMBAT) {
            multiplier *= 1.0 + d.getProficiencyLevel(RpgRules.CRAFT_LIFE) * s.profBonusPerLevel(RpgRules.CRAFT_LIFE);
        }
        multiplier *= d.activeBoostMultiplier(); // 經驗加倍券 (x1 / x2 / x3 / x5)

        double finalXp = Math.max(0.0, baseXp * multiplier);
        addRawXp(player, finalXp);
        return finalXp;
    }

    /** 直接加經驗 (不套用倍率)，處理連續升級。不負責同步，由呼叫端決定同步時機。 */
    public static void addRawXp(ServerPlayer player, double amount) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = data(player);
        String cls = d.getPlayerClass();
        int maxLv = s.maxLevelFor(cls);

        if (d.getLevel() >= maxLv) {
            d.setXp(0.0D);
            return;
        }
        d.setXp(d.getXp() + amount);
        boolean leveled = false;
        while (d.getLevel() < maxLv && d.getXp() >= s.requiredXp(cls, d.getLevel())) {
            d.setXp(d.getXp() - s.requiredXp(cls, d.getLevel()));
            d.setLevel(d.getLevel() + 1);
            d.setStatusPoints(d.getStatusPoints() + s.pointsForReaching(d.getLevel()));
            leveled = true;
        }
        if (d.getLevel() >= maxLv) {
            d.setXp(0.0D);
        }
        if (leveled) {
            player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_LEVELUP,
                    SoundSource.PLAYERS, 1.0F, 1.0F);
            player.sendSystemMessage(Component.literal(
                    "§6[RPG] §e升級！§f你現在是 §aLv." + d.getLevel()
                            + "§f，剩餘屬性點 §b" + d.getStatusPoints() + "§f (按 O 開啟面板)"));
        }
    }

    /** 增加熟練度經驗；回傳「熟練度等級是否提升」(用來決定是否需要同步)。 */
    public static boolean addProficiency(ServerPlayer player, String key, double exp) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = data(player);
        int before = d.getProficiencyLevel(key);
        if (before >= s.profMaxLevel() || exp <= 0.0) return false;
        d.addProficiencyExp(key, exp);
        int after = d.getProficiencyLevel(key);
        if (after > before) {
            player.sendSystemMessage(Component.literal(
                    "§6[RPG] §b" + RpgRules.profDisplayName(key) + "熟練度提升至 Lv." + after));
            return true;
        }
        return false;
    }

    /**
     * 法師 / 智力 與 弓箭手 / 靈巧 互換：加裝或移除魔法模組後，舊角色的職業與點數會自動轉換。
     * 登入與 /mmorpg reload 時呼叫。
     */
    public static void migrateMode(ServerPlayer player) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = data(player);
        String oldClass = s.magicMode() ? RpgRules.ARCHER : RpgRules.MAGE;
        String newClass = s.magicMode() ? RpgRules.MAGE : RpgRules.ARCHER;
        String oldStat = s.magicMode() ? RpgRules.DEX : RpgRules.INT;
        String newStat = s.magicMode() ? RpgRules.INT : RpgRules.DEX;

        boolean changed = false;
        if (oldClass.equals(d.getPlayerClass())) {
            d.setPlayerClass(newClass);
            changed = true;
        }
        int points = d.getStat(oldStat);
        if (points > 0 && s.isValidStat(newStat)) {
            d.addStat(newStat, points);
            d.setStat(oldStat, 0);
            changed = true;
        }
        if (changed) {
            player.sendSystemMessage(Component.literal("§6[RPG] §f" + (s.magicMode() ? "偵測到魔法模組" : "沒有偵測到魔法模組")
                    + "，原本的" + s.className(oldClass) + "路線已自動轉換為§a" + s.className(newClass) + "§f路線，點數完整保留"));
        }
    }

    /** /mmorpg setlevel：設定等級並重算點數 (若已花費點數超過應得點數，則退還全部配點)。 */
    public static void setLevel(ServerPlayer player, int level) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = data(player);
        d.setLevel(Mth.clamp(level, 1, s.maxLevel()));
        d.setXp(0.0D);
        int earned = s.totalPointsForLevel(d.getLevel());
        if (d.spentPoints() > earned) {
            d.resetStats();
        }
        d.setStatusPoints(earned - d.spentPoints());
        AttributeUpdater.reapply(player);
        RpgSync.sync(player);
    }
}
