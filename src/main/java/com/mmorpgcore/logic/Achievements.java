package com.mmorpgcore.logic;

import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgMobSetting;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.util.RpgRules;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/** 原版成就 (data/mmorpgcore/advancement)。只跳成就，沒有任何獎勵；拿過的不會再跳。 */
public final class Achievements {
    private Achievements() {}

    public static void award(ServerPlayer p, String id) {
        if (!RpgService.isRealPlayer(p) || p.connection == null) return;
        AdvancementHolder a = p.server.getAdvancements().get(RpgRules.id(id));
        if (a != null && !p.getAdvancements().getOrStartProgress(a).isDone()) p.getAdvancements().award(a, "done");
    }

    /** 等級、職業、屬性、熟練度。每次同步資料時檢查，所以指令改等級、舊角色登入也會補上。 */
    public static void progress(ServerPlayer p) {
        PlayerRpgData d = RpgService.data(p);
        award(p, "root");
        if (!RpgRules.NONE.equals(d.getRace()) && !RpgRules.NONE.equals(d.getPlayerClass())) award(p, "identity");
        for (int lv = 10; lv <= d.getLevel(); lv += 10) award(p, "level_" + lv);
        for (String s : List.of("STR", "INT", "DEX", "AGI", "VIT")) if (d.getStat(s) >= 50) award(p, "stat_50");
        for (String job : RpgRules.JOBS) {
            int lv = RpgSetting.get().jobLevel(d, job);
            if (lv >= 10) award(p, "job_10");
            if (lv >= 30) award(p, "job_30");
            if (lv >= RpgSetting.get().jobFocusMax()) award(p, "job_max");
        }
        if (RpgRules.JOBS.stream().allMatch(j -> RpgSetting.get().jobLevel(d, j) >= RpgSetting.get().jobOtherMax())) award(p, "job_all");
        for (String s : List.of(RpgRules.MELEE, RpgRules.RANGED, RpgRules.MAGIC)) {
            if (d.getProficiencyLevel(s) >= RpgSetting.get().profMaxLevel()) award(p, "proficiency_max");
        }
    }

    public static void hit(ServerPlayer p, double damage) { if (damage >= 100) award(p, "big_hit"); }

    /** 怪物死亡，在發經驗之前呼叫 (要用升級前的等級比)。damage = 每個攻擊者的傷害。 */
    public static void kill(LivingEntity victim, int mobLevel, ServerPlayer killer, Map<UUID, Double> damage) {
        double total = damage == null ? 0 : damage.values().stream().mapToDouble(Double::doubleValue).sum();
        if (killer != null && total > 0 && damage.getOrDefault(killer.getUUID(), 0.0) >= total / 2) { // 自己打了一半以上才算
            int gap = mobLevel - RpgService.data(killer).getLevel();
            if (gap >= 10) award(killer, "underdog");
            if (gap >= 20) award(killer, "giant_slayer");
        }
        if (ConfigManager.mob().tier(victim.getType()) == RpgMobSetting.Tier.BOSS) boss(victim);
    }

    private static void boss(LivingEntity boss) {
        Map<UUID, Double> damage = BossBoard.damage(boss);
        double total = damage.values().stream().mapToDouble(Double::doubleValue).sum();
        if (total <= 0) return;
        MinecraftServer server = boss.getServer();
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            double own = damage.getOrDefault(p.getUUID(), 0.0) / total;
            boolean near = near(p, boss);
            // 在場的隊友：有動手，或活著待在範圍內
            List<UUID> team = PartyService.members(server, p.getUUID()).stream()
                    .filter(id -> damage.containsKey(id) || near(server.getPlayerList().getPlayer(id), boss)).toList();
            if (own > 0) {
                award(p, "boss");
                if (damage.size() == 1 && team.size() == 1) award(p, "boss_solo");
                if (near && p.getHealth() <= 4) award(p, "boss_clutch");
            }
            if (team.size() < 2 || !team.contains(p.getUUID())) continue;
            award(p, "boss_party");
            if (own >= 0.95) award(p, "boss_carry");
            if (own < 0.05 && near) award(p, "boss_cheer");
            if (team.stream().allMatch(id -> damage.getOrDefault(id, 0.0) / total >= 0.8 / team.size())) award(p, "boss_teamwork");
        }
    }

    private static boolean near(ServerPlayer p, LivingEntity e) {
        double r = RpgSetting.get().partyRange();
        return p != null && p.isAlive() && !p.isSpectator() && p.level() == e.level() && p.distanceToSqr(e) <= r * r;
    }
}
