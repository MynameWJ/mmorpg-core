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

    private static final String BOOK_TAG = "mmorpgcore_handbook";

    /** 每個人第一次進這個世界時送一本冒險手冊 (死亡、換維度都不會再送)。 */
    public static void giveHandbook(ServerPlayer player) {
        if (!RpgSetting.get().giveHandbook() || !isRealPlayer(player)) return;
        net.minecraft.nbt.CompoundTag all = player.getPersistentData(), kept = all.getCompound(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG);
        if (kept.getBoolean(BOOK_TAG)) return;
        kept.putBoolean(BOOK_TAG, true);
        all.put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG, kept);
        net.minecraft.world.item.ItemStack book = new net.minecraft.world.item.ItemStack(com.mmorpgcore.item.ModItems.HANDBOOK.get());
        if (!player.getInventory().add(book)) player.drop(book, false);
    }

    public static void actionBar(ServerPlayer player, String text) {
        player.displayClientMessage(com.mmorpgcore.util.Tr.to(player, text), true);
    }

    /** 依主職倍率、種族加成、加倍券計算並給予角色經驗，回傳實際獲得的經驗值。生活經驗在 LifeService。 */
    public static double grantXp(ServerPlayer player, double baseXp, XpSource source) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = data(player);

        double multiplier = s.classMultiplier(d.getPlayerClass(), source)
                * (1.0 + s.virtualBonus(d, "xp_bonus"));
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
            player.sendSystemMessage(com.mmorpgcore.util.Tr.to(player, 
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
            player.sendSystemMessage(com.mmorpgcore.util.Tr.to(player, 
                    "§6[RPG] §b" + RpgRules.profDisplayName(key) + "熟練度提升至 Lv." + after));
            return true;
        }
        return false;
    }

    /**
     * 登入與重新載入設定時呼叫：
     * 1.x 的存檔 → 主職、副職免費重選，屬性點全部退還 (只做一次)；
     * 模組有增減 → 沒開放的主職免費重選，用不到的智力退還。
     */
    public static void migrate(ServerPlayer player) {
        var health = player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
        if (health != null) health.removeModifier(RpgRules.id("dish_health")); // 2.0.2 的料理血量加成已取消，玩家檔裡可能還留著
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = data(player);
        if (d.getVersion() < PlayerRpgData.VERSION) {
            boolean played = !RpgRules.NONE.equals(d.getPlayerClass()) || d.getLevel() > 1;
            d.setStatusPoints(d.getStatusPoints() + d.spentPoints());
            d.resetStats();
            d.setPlayerClass(RpgRules.NONE);
            d.setFocus(RpgRules.NONE);
            d.setVersion(PlayerRpgData.VERSION);
            if (played) player.sendSystemMessage(com.mmorpgcore.util.Tr.to(player, "§6[RPG] §f已更新到 2.0：職業改成§a主職＋副職§f，免費重選一次。"
                    + "屬性點退還 §b" + d.getStatusPoints() + "§f 點，等級與熟練度都保留。請按 §aO§f 開始選擇"));
            return;
        }
        String cls = d.getPlayerClass();
        if (!RpgRules.NONE.equals(cls) && !s.isActiveClass(cls)) {
            d.setPlayerClass(RpgRules.NONE);
            player.sendSystemMessage(com.mmorpgcore.util.Tr.to(player, "§6[RPG] §f伺服器沒有開放「" + s.className(cls) + "」，請按 §aO§f 免費重選主職"));
        }
        for (String stat : List.of(RpgRules.INT, RpgRules.DEX)) {
            int have = d.getStat(stat);
            if (have <= 0 || s.isValidStat(stat)) continue;
            d.setStat(stat, 0);
            d.setStatusPoints(d.getStatusPoints() + have);
            player.sendSystemMessage(com.mmorpgcore.util.Tr.to(player, "§6[RPG] §f" + (stat.equals(RpgRules.INT) ? "智力" : "靈巧") + "目前用不到，已退還 §b" + have + "§f 點"));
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
