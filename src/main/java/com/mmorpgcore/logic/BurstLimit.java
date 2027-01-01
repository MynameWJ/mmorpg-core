package com.mmorpgcore.logic;

import com.mmorpgcore.config.RpgSetting;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/**
 * 每秒傷害標準線。只看「幾秒內對同一個目標打了多少」，不看武器是什麼，
 * 所以沒有特別支援的法術、武器模組也管得到 (槍械另有換算，不經過這裡)。線以內完全不變，超過的部分才打折。
 */
public final class BurstLimit {
    private BurstLimit() {}

    private record Hit(int tick, int victim, double power) {}
    private static final Map<ServerPlayer, ArrayDeque<Hit>> HITS = new WeakHashMap<>();

    /** power = 加完所有加成、還沒扣護甲的傷害。回傳要再乘上的倍率。 */
    public static double factor(ServerPlayer player, LivingEntity victim, double power, double line) {
        RpgSetting s = RpgSetting.get();
        int window = s.burstTicks(), now = player.server.getTickCount();
        if (window <= 0 || power <= 0.0 || line <= 0.0) return 1.0;
        ArrayDeque<Hit> hits = HITS.computeIfAbsent(player, k -> new ArrayDeque<>());
        while (!hits.isEmpty() && (now - hits.peekFirst().tick() >= window || now < hits.peekFirst().tick())) hits.pollFirst();
        hits.addLast(new Hit(now, victim.getId(), power));
        double total = 0.0;
        for (Hit h : hits) if (h.victim() == victim.getId()) total += h.power();
        onTotal.accept(player, total);
        return s.limitBurst(total, line) / total; // 用整段時間的平均倍率，打得越多總量一定越高
    }

    private record Shot(int tick, int victim, double raw, double given) {}
    private static final Map<ServerPlayer, ArrayDeque<Shot>> SHOTS = new WeakHashMap<>();

    /**
     * 其他模組的槍：看最近 5 秒實際打了多少，換算成這一下應該給多少。
     * 每次都用「到目前為止該給的總量 - 已經給過的」，所以霰彈一次八顆、連射、換彈、換目標都不會多算或少算。
     */
    public static double measuredFactor(ServerPlayer player, LivingEntity victim, double raw, int level) {
        if (raw <= 0.0) return 1.0;
        int now = player.server.getTickCount();
        ArrayDeque<Shot> q = SHOTS.computeIfAbsent(player, k -> new ArrayDeque<>());
        while (!q.isEmpty() && (now - q.peekFirst().tick() >= 100 || now < q.peekFirst().tick())) q.pollFirst();
        double total = raw, given = 0.0;
        int first = now;
        // 額度跟著玩家走，換目標不會重新給。同一瞬間打到好幾隻 (爆炸、穿透) 只算打最多的那一隻，不會互相搶額度
        for (int t : q.stream().mapToInt(Shot::tick).distinct().toArray()) {
            Map<Integer, double[]> by = new java.util.HashMap<>();
            for (Shot s : q) if (s.tick() == t && (t != now || s.victim() == victim.getId())) { double[] v = by.computeIfAbsent(s.victim(), k -> new double[2]); v[0] += s.raw(); v[1] += s.given(); }
            total += by.values().stream().mapToDouble(v -> v[0]).max().orElse(0);
            given += by.values().stream().mapToDouble(v -> v[1]).max().orElse(0);
            first = Math.min(first, t);
        }
        double seconds = Math.max(1.0, (now - first + 1) / 20.0), dps = total / seconds;
        double steady = RpgSetting.get().measuredGunFactor(level, dps);
        double hit = Math.min(raw * Math.max(1.0, steady), Math.max(raw * steady * 0.25, dps * steady * seconds - given));
        q.addLast(new Shot(now, victim.getId(), raw, hit));
        return hit / raw;
    }

    private static final Map<ServerPlayer, ArrayDeque<Shot>> CROWD = new WeakHashMap<>(), CROWD_LATE = new WeakHashMap<>();
    /** 超過清怪標準線後，每一下至少還有這麼多，不會完全沒傷害。 */
    private static final double CROWD_FLOOR = 0.1;

    /**
     * 清怪標準線：這幾秒對「所有怪」加起來的傷害，超過線的部分打折。打最多的那一隻永遠算滿，所以打單隻、打 Boss 完全不變。
     * 給近戰與其他模組的槍用，範圍劍技、爆炸一次打一群時才會碰到。power = 加完加成的傷害。
     */
    public static double crowd(ServerPlayer player, LivingEntity victim, double power, double line) { return crowd(CROWD, player, victim, power, line); }
    /** 同一條清怪標準線，但 power 連飾品最後乘的倍數也算進去。兩本帳分開記。 */
    public static double crowdLate(ServerPlayer player, LivingEntity victim, double power, double line) { return crowd(CROWD_LATE, player, victim, power, line); }

    private static double crowd(Map<ServerPlayer, ArrayDeque<Shot>> book, ServerPlayer player, LivingEntity victim, double power, double line) {
        RpgSetting s = RpgSetting.get();
        int window = s.burstTicks(), now = player.server.getTickCount();
        if (window <= 0 || power <= 0.0 || line <= 0.0) return 1.0;
        ArrayDeque<Shot> q = book.computeIfAbsent(player, k -> new ArrayDeque<>());
        while (!q.isEmpty() && (now - q.peekFirst().tick() >= window || now < q.peekFirst().tick())) q.pollFirst();
        Map<Integer, Double> by = new java.util.LinkedHashMap<>();
        double total = power, given = 0.0;
        for (Shot h : q) { by.merge(h.victim(), h.raw(), Double::sum); total += h.raw(); given += h.given(); }
        by.merge(victim.getId(), power, Double::sum);
        int main = victim.getId();
        double most = -1.0;
        for (var e : by.entrySet()) if (e.getValue() > most * 1.0001) { most = e.getValue(); main = e.getKey(); }
        double hit = main == victim.getId() ? power : Math.min(power, Math.max(power * CROWD_FLOOR, Math.max(most, s.limitCrowd(total, line)) - given));
        q.addLast(new Shot(now, victim.getId(), power, hit));
        return hit / power;
    }

    /** 自動測試用：同一瞬間連打很多下量單下傷害時，每一下都重新計算。 */
    public static void clear(ServerPlayer player) { HITS.remove(player); SHOTS.remove(player); CROWD.remove(player); CROWD_LATE.remove(player); }

    /** 自動測試用：每次命中時通知目前這段時間的總傷害。正式版沒有人掛上去。 */
    public static BiConsumer<ServerPlayer, Double> onTotal = (p, v) -> {};
}
