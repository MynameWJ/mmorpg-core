package com.mmorpgcore.logic;

import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.compat.GunCompat;
import com.mmorpgcore.compat.ManaCompat;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.entity.TrainingDummy;
import com.mmorpgcore.mixin.LivingAccessor;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** 主職能力。數值來自 [class.XXX] 與 [ability]；只在伺服器執行緒使用。 */
public final class ClassAbilities {
    private ClassAbilities() {}

    /** 戰鬥中的暫時狀態，不存檔。 */
    private static final class State {
        final Map<Integer, int[]> combos = new HashMap<>(); // 目標 → {連打次數, 最近一次的 tick}
        final Map<Integer, Integer> lastHit = new HashMap<>(); // 目標 → 最近一次打到的 tick
        final Map<UUID, Integer> reflected = new HashMap<>();
        final Map<Integer, int[]> spread = new HashMap<>(); // 怪物 → {最後打到的 tick, 這一波的第幾隻}
        int sneakUntil = -1;
        int combat = -100000;
        int healed = -100000; // 最近一次被牧師補到
        int rescued = -100000;
        int guardWindow = -100000; // 這一秒從哪個 tick 開始算
        double guarded;
    }

    private static final Map<UUID, State> STATES = new HashMap<>();
    private static boolean reflecting;

    private static State state(Entity p) { return STATES.computeIfAbsent(p.getUUID(), k -> new State()); }
    private static int now(ServerPlayer p) { return p.server.getTickCount(); }
    public static void clear() { STATES.clear(); }
    public static void forget(UUID id) { STATES.remove(id); }

    /** 正在結算盾牌反彈的傷害：不再套用任何加成。 */
    public static boolean reflecting() { return reflecting; }

    private static double bonus(ServerPlayer p, String name) { return RpgSetting.get().virtualBonus(RpgService.data(p), name); }

    public static double standardHealth(ServerPlayer p) { return ConfigManager.mob().standardHealth(RpgService.data(p).getLevel()); }

    /** 會給經驗的怪物才會觸發擊殺類能力，避免拿雞羊刷。 */
    public static boolean isFoe(Entity e) {
        return e instanceof LivingEntity && !(e instanceof Player) && !(e instanceof TrainingDummy)
                && (e instanceof Enemy || e.hasData(ModAttachments.MOB_DATA) && e.getData(ModAttachments.MOB_DATA).isInitialized());
    }

    // ------------------------------------------------------------------ 攻擊
    /** 倍率與是否必定暴擊。 */
    public record Strike(double multiplier, boolean crit) {}

    /** 近戰：連打與偷襲。 */
    public static Strike melee(ServerPlayer p, PlayerRpgData data, LivingEntity victim) {
        RpgSetting s = RpgSetting.get();
        State st = state(p);
        int now = now(p);
        double multiplier = 1.0;
        boolean crit = false;

        double combo = s.virtualBonus(data, "combo");
        if (combo > 0.0) {
            int[] c = st.combos.computeIfAbsent(victim.getId(), k -> new int[] {0, now});
            if (now - c[1] > s.ability("combo_seconds") * 20) c[0] = 0;
            multiplier *= 1.0 + Math.min(combo, c[0] * s.ability("combo_step"));
            if (c[0] == 0 || now - c[1] >= 8) { // 連點與橫掃不會一下疊好幾層
                c[0]++;
                c[1] = now;
            }
            if (st.combos.size() > 32) st.combos.values().removeIf(v -> now - v[1] > s.ability("combo_seconds") * 20);
        }

        double sneak = s.virtualBonus(data, "sneak_attack");
        if (sneak > 0.0) {
            Integer last = st.lastHit.put(victim.getId(), now);
            LivingEntity target = victim instanceof Mob m ? m.getTarget() : null;
            boolean unaware = victim instanceof Mob && target != p
                    && (target != null || last == null || now - last > s.ability("sneak_memory") * 20);
            boolean again = now <= st.sneakUntil;
            if (unaware || again) {
                if (!unaware) st.sneakUntil = -1;
                multiplier *= 1.0 + sneak;
                crit = s.virtualBonus(data, "sneak_crit") > 0.0;
                p.serverLevel().sendParticles(ParticleTypes.CRIT, victim.getX(), victim.getY(0.6), victim.getZ(), 12, 0.3, 0.3, 0.3, 0.3);
                p.serverLevel().playSound(null, victim.blockPosition(), SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.PLAYERS, 0.7F, 1.5F);
            }
            if (st.lastHit.size() > 64) st.lastHit.values().removeIf(v -> now - v > s.ability("sneak_memory") * 20);
        }
        return new Strike(multiplier, crit);
    }

    /** 範圍法術：半秒內打到很多隻時，第 5 隻以後打折。同一隻一直被打到時順位不變。 */
    public static double spread(ServerPlayer p, LivingEntity victim) {
        RpgSetting s = RpgSetting.get();
        int now = now(p);
        Map<Integer, int[]> hit = state(p).spread;
        hit.values().removeIf(v -> now - v[0] > 10 || now < v[0]);
        int[] v = hit.computeIfAbsent(victim.getId(), k -> new int[] {now, hit.size() + 1});
        v[0] = now;
        return v[1] <= s.ability("spread_targets") ? 1.0 : Math.max(0.0, Math.min(1.0, s.ability("spread_rate")));
    }

    /** 弓箭：離目標越遠越痛。 */
    public static double distance(PlayerRpgData data, ServerPlayer p, LivingEntity victim) {
        RpgSetting s = RpgSetting.get();
        double max = s.virtualBonus(data, "distance_damage");
        if (max <= 0.0) return 1.0;
        double from = s.ability("distance_start"), full = Math.max(from + 0.1, s.ability("distance_full"));
        return 1.0 + max * Math.max(0.0, Math.min(1.0, (p.distanceTo(victim) - from) / (full - from)));
    }

    /** 打倒怪物：回血、回魔、回填彈匣、可以再偷襲。 */
    public static void onKill(ServerPlayer p, LivingEntity victim) {
        if (!isFoe(victim) || !p.isAlive()) return;
        PlayerRpgData data = RpgService.data(p);
        RpgSetting s = RpgSetting.get();
        double heal = s.virtualBonus(data, "kill_heal");
        if (heal > 0.0) p.heal((float) (heal * standardHealth(p)));
        double mana = s.virtualBonus(data, "kill_mana");
        if (mana > 0.0) ManaCompat.restore(p, mana);
        double reload = s.virtualBonus(data, "kill_reload");
        if (reload > 0.0) GunCompat.refill(p, reload);
        double again = s.virtualBonus(data, "sneak_reset");
        if (again > 0.0) state(p).sneakUntil = now(p) + (int) (again * 20);
    }

    // ------------------------------------------------------------------ 防守
    /** 玩家要受到的傷害 (護甲、單下上限、等級壓制都算完了)：先扣自己的最後減傷，再由守護者分擔。回傳剩下的傷害。 */
    public static double defend(ServerPlayer victim, DamageSource source, double damage) {
        if (damage <= 0.0 || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY) || source.is(DamageTypeTags.BYPASSES_EFFECTS)) return damage;
        damage *= ownReduction(victim, true);
        Entity attacker = source.getEntity();
        if (attacker == null || attacker == victim) return damage; // 摔落、火燒不能分擔
        ServerPlayer guard = guardOf(victim);
        if (guard == null) return damage;

        RpgSetting s = RpgSetting.get();
        double standard = standardHealth(guard);
        State st = state(guard);
        int now = now(guard);
        if (now - st.guardWindow >= 20 || now < st.guardWindow) {
            st.guardWindow = now;
            st.guarded = 0.0;
        }
        double cut = finalReduction(guard);
        double room = guard.getHealth() + guard.getAbsorptionAmount() - guard.getMaxHealth() * s.ability("guard_stop");
        double part = Math.min(damage * bonus(guard, "guard_share"), standard * s.ability("guard_hit_cap"));
        part = Math.min(part, Math.max(0.0, standard * s.ability("guard_second_cap") - st.guarded));
        part = Math.min(part, room / Math.max(0.05, 1.0 - cut)); // 不會把守護者扣到停扛血量以下，所以也不會因此死亡
        if (part <= 0.0) return damage;
        st.guarded += part;
        take(guard, part * (1.0 - cut));
        guard.serverLevel().sendParticles(ParticleTypes.ENCHANTED_HIT, guard.getX(), guard.getY(0.6), guard.getZ(), 4, 0.3, 0.4, 0.3, 0.05);
        onGuard.accept(guard, part);
        return damage - part;
    }

    /** 自動測試用：每次分擔時通知 (守護者, 分擔的量)。正式版沒有人掛上去。 */
    public static java.util.function.BiConsumer<ServerPlayer, Double> onGuard = (p, v) -> {};

    /** 直接扣血 (黃心先扣)，不觸發受傷事件，所以不會再反彈、分擔或擊退。 */
    private static void take(ServerPlayer p, double amount) {
        float left = (float) amount;
        float absorb = Math.min(left, p.getAbsorptionAmount());
        if (absorb > 0F) p.setAbsorptionAmount(p.getAbsorptionAmount() - absorb);
        left -= absorb;
        if (left > 0F) p.setHealth(Math.max(1.0F, p.getHealth() - left));
        state(p).combat = now(p);
    }

    private static double finalReduction(ServerPlayer p) { return Math.max(0.0, Math.min(0.9, bonus(p, "final_reduction"))); }

    /** 自己的減傷倍率 (1 = 不減)。 */
    public static double ownReduction(ServerPlayer p, boolean lone) {
        double keep = 1.0 - finalReduction(p);
        double alone = lone ? bonus(p, "lone_reduction") : 0.0;
        if (alone > 0.0 && teammates(p, RpgSetting.get().ability("guard_range")).isEmpty()) keep *= 1.0 - Math.min(0.9, alone);
        return keep;
    }

    /** 最近的、還扛得住的守護者。 */
    private static ServerPlayer guardOf(ServerPlayer victim) {
        RpgSetting s = RpgSetting.get();
        ServerPlayer best = null;
        for (ServerPlayer p : teammates(victim, s.ability("guard_range"))) {
            if (bonus(p, "guard_share") <= 0.0 || p.isCreative() || p.getHealth() < p.getMaxHealth() * s.ability("guard_stop")) continue;
            State st = state(p);
            if (now(p) - st.guardWindow < 20 && st.guarded >= standardHealth(p) * s.ability("guard_second_cap") - 1.0E-6) continue; // 這一秒扛滿了，換下一個
            if (best == null || p.distanceToSqr(victim) < best.distanceToSqr(victim)) best = p;
        }
        return best;
    }

    /** 同隊、同維度、活著、在距離內的其他玩家。 */
    public static List<ServerPlayer> teammates(ServerPlayer p, double range) {
        List<ServerPlayer> out = new ArrayList<>();
        for (UUID id : PartyService.members(p.server, p.getUUID())) {
            ServerPlayer o = id.equals(p.getUUID()) ? null : p.server.getPlayerList().getPlayer(id);
            if (o != null && o.isAlive() && !o.isSpectator() && o.level() == p.level() && o.distanceToSqr(p) <= range * range) out.add(o);
        }
        return out;
    }

    /** 守護者舉盾擋下近戰攻擊：把一部分還給怪物。 */
    public static void onBlock(ServerPlayer p, DamageSource source, double blocked) {
        double share = bonus(p, "shield_reflect");
        double cap = RpgSetting.get().ability("reflect_cap") * standardHealth(p);
        if (share <= 0.0 || cap <= 0.0 || blocked <= 0.0 || reflecting) return;
        if (!(source.getDirectEntity() instanceof LivingEntity foe) || foe != source.getEntity() || !isFoe(foe)) return;
        State st = state(p);
        int now = now(p);
        Integer last = st.reflected.get(foe.getUUID());
        if (last != null && now - last < 20) return;
        if (st.reflected.size() > 64) st.reflected.values().removeIf(t -> now - t >= 20);
        st.reflected.put(foe.getUUID(), now);
        int wait = foe.invulnerableTime;
        float before = ((LivingAccessor) foe).mmorpgcore$getLastHurt();
        foe.invulnerableTime = 0;
        reflecting = true;
        try {
            foe.hurt(p.damageSources().thorns(p), (float) Math.min(cap, blocked * share));
        } finally {
            reflecting = false;
            foe.invulnerableTime = wait; // 不佔用無敵時間，隊友的下一下照樣打得到
            ((LivingAccessor) foe).mmorpgcore$setLastHurt(before);
        }
    }

    // ------------------------------------------------------------------ 牧師
    public static void markCombat(ServerPlayer p) { state(p).combat = now(p); }

    private static boolean fighting(ServerPlayer p) { return now(p) - state(p).combat <= RpgSetting.get().ability("combat_seconds") * 20; }

    public static void tick(MinecraftServer server) {
        RpgSetting s = RpgSetting.get();
        int every = Math.max(1, (int) Math.round(s.ability("heal_seconds") * 20));
        if (server.getTickCount() % every != 0) return;
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            if (RpgService.isRealPlayer(p) && p.isAlive() && !p.isSpectator() && bonus(p, "party_heal") > 0.0) heal(p, every);
        }
    }

    /** 牧師每次補多少血。 */
    public static double healAmount(ServerPlayer p) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData data = RpgService.data(p);
        double share = s.virtualBonus(data, "party_heal") + (s.magicMode() ? 0.0 : s.virtualBonus(data, "party_heal_plain"));
        for (var e : s.classEffects(data)) { // 體質加成
            if (e.virtualName().equals("party_heal_vit")) share += e.totalFor(s.statPoints(data, "VIT"));
        }
        return share * standardHealth(p);
    }

    private static void heal(ServerPlayer p, int every) {
        RpgSetting s = RpgSetting.get();
        List<ServerPlayer> near = teammates(p, bonus(p, "party_heal_range"));
        if (!fighting(p) && near.stream().noneMatch(ClassAbilities::fighting)) return;
        int now = now(p);
        double amount = healAmount(p);
        int count = Math.max(1, (int) Math.round(bonus(p, "heal_targets")));
        List<ServerPlayer> hurt = new ArrayList<>(near);
        hurt.removeIf(o -> o.getHealth() >= o.getMaxHealth() - 0.05F || now - state(o).healed < every); // 兩個牧師不疊加
        hurt.sort(Comparator.comparingDouble(o -> o.getHealth() / o.getMaxHealth()));
        for (ServerPlayer o : hurt.subList(0, Math.min(count, hurt.size()))) {
            state(o).healed = now;
            give(p, o, amount);
        }
        if (hurt.isEmpty() && p.getHealth() < p.getMaxHealth()) give(p, p, amount * s.ability("heal_self"));
    }

    private static void give(ServerPlayer healer, ServerPlayer target, double amount) {
        float before = target.getHealth();
        target.heal((float) amount);
        double got = target.getHealth() - before;
        if (got <= 0.0) return;
        PartyService.addHeal(healer, target, got);
        target.serverLevel().sendParticles(ParticleTypes.HEART, target.getX(), target.getY(1.0) + 0.2, target.getZ(), 1, 0.2, 0.1, 0.2, 0.0);
    }

    /** 受傷後還活著但快死了：附近的牧師立刻補一大口。被一下打死的救不回來。 */
    public static void rescue(ServerPlayer target) {
        RpgSetting s = RpgSetting.get();
        if (!target.isAlive() || target.getHealth() > target.getMaxHealth() * s.ability("near_death_at")) return;
        State st = state(target);
        int now = now(target);
        if (now - st.rescued < s.ability("near_death_seconds") * 20) return;
        for (ServerPlayer p : teammates(target, 64)) {
            double share = bonus(p, "near_death");
            double range = bonus(p, "party_heal_range");
            if (share <= 0.0 || p.distanceToSqr(target) > range * range) continue;
            st.rescued = now;
            give(p, target, share * target.getMaxHealth());
            Vec3 at = target.position();
            ((ServerLevel) target.level()).sendParticles(ParticleTypes.HAPPY_VILLAGER, at.x, at.y + 1, at.z, 20, 0.4, 0.7, 0.4, 0.0);
            target.level().playSound(null, target.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 1.4F);
            RpgService.actionBar(target, "§a" + p.getScoreboardName() + " 的瀕死急救！");
            return;
        }
    }
}
