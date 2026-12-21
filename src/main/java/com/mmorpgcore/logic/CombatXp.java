package com.mmorpgcore.logic;

import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgMobSetting;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.MobLevelData;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.util.RpgRules.XpSource;
import com.mmorpgcore.util.RpgSync;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Function;
import java.util.function.ToDoubleFunction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;

/** 擊殺經驗：依造成的傷害分給所有參與的玩家與女僕，隊友另外有平分與人數加成。只在伺服器執行緒使用。 */
public final class CombatXp {
    private CombatXp() {}

    private static final Map<LivingEntity, Map<UUID, Double>> DAMAGE = new WeakHashMap<>();

    /** amount = 實際扣掉的血量 (不含溢出)。同時記進隊伍總表與 Boss 傷害表，女僕的傷害算主人的。 */
    public static void record(LivingEntity victim, Entity attacker, double amount) {
        if (victim instanceof com.mmorpgcore.entity.TrainingDummy) return; // 假人不給經驗，也不算進傷害表
        if (!(amount > 0.0) || !(victim.level() instanceof ServerLevel level)) return;
        DAMAGE.computeIfAbsent(victim, k -> new LinkedHashMap<>()).merge(attacker.getUUID(), amount, Double::sum);
        UUID player = playerOf(attacker);
        boolean boss = ConfigManager.mob().tier(victim.getType()) == RpgMobSetting.Tier.BOSS;
        if (player == null || !(victim instanceof Enemy || boss)) return;
        PartyService.addDamage(level.getServer(), player, amount);
        if (!boss) return;
        ServerPlayer online = level.getServer().getPlayerList().getPlayer(player);
        BossBoard.record(level.getServer(), victim, player, online == null ? "離線玩家" : online.getScoreboardName(), amount);
    }

    /** 玩家自己，或女僕、寵物的主人；都不是時回傳 null。 */
    public static UUID playerOf(Entity e) {
        return e instanceof ServerPlayer ? e.getUUID() : e instanceof OwnableEntity pet ? pet.getOwnerUUID() : null;
    }

    /** 每個人可以拿到幾倍的擊殺經驗 (女僕也算一位)。party = 該成員附近的隊友 (含自己)，heal = 補血換算成的傷害，只影響隊伍內部怎麼分。 */
    public static Map<UUID, Double> shares(Map<UUID, Double> damage, UUID killer, Function<UUID, List<UUID>> party,
                                         ToDoubleFunction<UUID> heal, ToDoubleFunction<UUID> even, RpgSetting s) {
        if (damage.values().stream().mapToDouble(Double::doubleValue).sum() <= 0.0) {
            damage = Map.of(killer, 1.0); // 沒有紀錄到傷害 (例如被其他模組直接殺死)，全部給補刀的人
        }
        double total = damage.values().stream().mapToDouble(Double::doubleValue).sum();
        // 先依隊伍合併，整隊打的傷害太少就不算；補刀的人一定有
        Map<List<UUID>, Double> groups = new LinkedHashMap<>();
        Set<UUID> grouped = new HashSet<>();
        for (UUID id : damage.keySet()) {
            if (grouped.contains(id)) continue;
            List<UUID> members = party.apply(id);
            double sum = 0.0;
            for (UUID m : members) sum += damage.getOrDefault(m, 0.0);
            grouped.addAll(members);
            if (sum / total >= s.partyMinShare() || members.contains(killer)) groups.put(members, sum);
        }
        double valid = groups.values().stream().mapToDouble(Double::doubleValue).sum();
        Map<UUID, Double> out = new LinkedHashMap<>();
        for (Map.Entry<List<UUID>, Double> g : groups.entrySet()) {
            List<UUID> members = g.getKey();
            double pool = g.getValue() / valid * (1.0 + s.partyBonus() * (members.size() - 1));
            double healed = members.size() == 1 ? 0.0 : members.stream().mapToDouble(heal).sum();
            double flat = even.applyAsDouble(members.get(0));
            double effort = g.getValue() + healed;
            for (UUID m : members) {
                double own = members.size() == 1 ? 1.0 : (damage.getOrDefault(m, 0.0) + heal.applyAsDouble(m)) / effort;
                out.put(m, pool * (flat / members.size() + (1.0 - flat) * own));
            }
        }
        return out;
    }

    /** 怪物死亡時分配經驗。killer 必須是玩家或女僕。 */
    public static void distribute(LivingEntity victim, Entity killer) {
        Map<UUID, Double> damage = DAMAGE.remove(victim);
        if (!(victim.level() instanceof ServerLevel level)) return;
        MobLevelData mob = victim.hasData(ModAttachments.MOB_DATA) ? victim.getData(ModAttachments.MOB_DATA) : null;
        if (mob != null && !mob.isInitialized()) mob = null;
        Achievements.kill(victim, mob == null ? 1 : mob.getLevel(), killer instanceof ServerPlayer p ? p : null, damage);
        if (!(victim instanceof Enemy) && !(mob != null && ConfigManager.mob().nonHostileGivesXp())) return;

        RpgSetting s = RpgSetting.get();
        Map<UUID, Double> near = new LinkedHashMap<>();
        double total = damage == null ? 0.0 : damage.values().stream().mapToDouble(Double::doubleValue).sum();
        // 認真打過的玩家 (達到最低傷害門檻) 就算死了、重生在遠方或還在跑回來，也照樣有份；距離只限制沒動手的隊友
        Function<UUID, Entity> eligible = id -> {
            Entity e = find(level, victim, killer, id, s);
            boolean fought = total > 0.0 && damage.getOrDefault(id, 0.0) / total >= Math.max(s.partyMinShare(), 1.0E-6);
            ServerPlayer online = fought && e == null ? level.getServer().getPlayerList().getPlayer(id) : null;
            return online != null ? online : e;
        };
        if (damage != null) damage.forEach((id, v) -> { if (eligible.apply(id) != null) near.put(id, v); });
        double health = victim.getAttributeBaseValue(Attributes.MAX_HEALTH); // 不含等級加成的基礎血量
        int mobLevel = mob == null ? 1 : mob.getLevel();
        double tier = mob == null ? 1.0 : ConfigManager.mob().tierDef(victim.getType()).xp();

        Function<UUID, List<UUID>> party = id -> {
            List<UUID> out = new ArrayList<>();
            for (UUID m : PartyService.members(level.getServer(), id)) {
                if (m.equals(id) || near.containsKey(m)
                        || eligible.apply(m) instanceof ServerPlayer p && p.isAlive() && !p.isSpectator()) out.add(m);
            }
            return List.copyOf(out);
        };
        // 補滿一個標準血量的隊友，等於打掉怪物 heal_weight 比例的血
        double perHeal = s.partyHealWeight() * victim.getMaxHealth();
        shares(near, killer.getUUID(), party, id -> perHeal <= 0.0 ? 0.0
                : PartyService.recentHeal(level.getServer(), id) / ConfigManager.mob().standardHealth(mobLevel) * perHeal,
                id -> PartyService.evenShare(level.getServer(), id), s).forEach((id, share) -> {
            Entity e = eligible.apply(id);
            if (e instanceof ServerPlayer p && RpgService.isRealPlayer(p)) {
                double gained = RpgService.grantXp(p, s.combatXp(health, mobLevel, RpgService.data(p).getLevel()) * tier * share, XpSource.COMBAT);
                String part = Math.abs(share - 1.0) < 0.005 ? "" : String.format(" §7(分到 %.0f%%)", share * 100);
                RpgService.actionBar(p, String.format("§c擊殺 §f+§a%.1f §fXP%s", gained, part));
                RpgSync.sync(p);
            } else if (e instanceof Mob maid && MaidService.data(maid) != null) {
                MaidService.grantXp(maid, s.combatXp(health, mobLevel, MaidService.data(maid).getLevel()) * tier * share, XpSource.COMBAT);
            }
        });
    }

    /** 同維度、範圍內的玩家或女僕；太遠、離線或在別的維度時回傳 null。補刀的人不受距離限制。 */
    private static Entity find(ServerLevel level, LivingEntity victim, Entity killer, UUID id, RpgSetting s) {
        if (id.equals(killer.getUUID())) return killer;
        Entity e = level.getEntity(id);
        return e != null && e.distanceToSqr(victim) <= s.partyRange() * s.partyRange() ? e : null;
    }
}
