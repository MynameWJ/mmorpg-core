package com.mmorpgcore.logic;

import java.util.List;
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
        addXp(player, finalXp, s.maxLevelsPerGain());
        return finalXp;
    }

    /** 直接加經驗 (不套用倍率與單次升等上限)，給管理員指令使用。 */
    public static void addRawXp(ServerPlayer player, double amount) { addXp(player, amount, 0); }

    /** 加經驗並處理連續升級，最多升 cap 級 (0 = 不限制)。不負責同步，由呼叫端決定同步時機。 */
    private static void addXp(ServerPlayer player, double amount, int cap) {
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
        int stop = cap > 0 ? Math.min(maxLv, d.getLevel() + cap) : maxLv;
        while (d.getLevel() < stop && d.getXp() >= s.requiredXp(cls, d.getLevel())) {
            d.setXp(d.getXp() - s.requiredXp(cls, d.getLevel()));
            d.setLevel(d.getLevel() + 1);
            d.setStatusPoints(d.getStatusPoints() + s.pointsForReaching(d.getLevel()));
            leveled = true;
        }
        if (d.getLevel() >= maxLv || d.getXp() >= s.requiredXp(cls, d.getLevel())) {
            d.setXp(0.0D); // 滿級，或達到單次升等上限：多出來的不保留
        }
        if (leveled) {
            AttributeUpdater.reapply(player); // 每級自動獲得的基礎能力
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
     * 加裝或移除魔法、槍械模組後，把舊角色已消失的職業與屬性轉換成目前開放的，點數完整保留。
     * 登入與 /rpg reload 時呼叫。
     */
    public static void migrateMode(ServerPlayer player) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = data(player);
        String oldClass = d.getPlayerClass();
        String newClass = replacement(s, oldClass);
        boolean changed = !newClass.equals(oldClass);
        if (changed) d.setPlayerClass(newClass);

        String points = "";
        for (String stat : List.of(RpgRules.INT, RpgRules.DEX)) {
            String target = stat.equals(RpgRules.INT) ? RpgRules.DEX : RpgRules.INT;
            int have = d.getStat(stat);
            if (have <= 0 || s.isValidStat(stat) || !s.isValidStat(target)) continue;
            d.addStat(target, have);
            d.setStat(stat, 0);
            points = stat.equals(RpgRules.INT) ? "智力已轉為靈巧" : "靈巧已轉為智力";
        }
        if (changed) {
            player.sendSystemMessage(Component.literal("§6[RPG] §f安裝的模組有變動，" + s.className(oldClass)
                    + "已自動轉換為§a" + s.className(newClass)));
        }
        if (!points.isEmpty()) player.sendSystemMessage(Component.literal("§6[RPG] §f" + points + "，點數完整保留"));
    }

    /** 職業沒有開放時的替代職業：同為遠程的優先。 */
    private static String replacement(RpgSetting s, String cls) {
        if (RpgRules.NONE.equals(cls) || s.isActiveClass(cls)) return cls;
        for (String id : List.of(RpgRules.GUNNER, RpgRules.ARCHER, RpgRules.MAGE)) {
            if (s.isActiveClass(id)) return id;
        }
        return cls;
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
