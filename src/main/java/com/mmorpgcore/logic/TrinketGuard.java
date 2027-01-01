package com.mmorpgcore.logic;

import com.mmorpgcore.config.RpgSetting;
import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;

/**
 * 其他模組飾品的減傷與閃避：最近 10 秒內，加起來最多替玩家擋掉幾成傷害 (trinket_guard)。
 * 看的是「本模組算完之後又少了多少」，不管是減傷還是整下閃掉都一樣。
 * 戰鬥中飾品補的血也用同一份額度 (heal)，不然擋一點再補一點，合起來會多撐好幾倍。
 * 沒擋的時候額度會存起來，存夠了還是能整下閃掉，只是不能一直閃。
 */
public final class TrinketGuard {
    private TrinketGuard() {}

    private static final int WINDOW = 200;

    private record Hit(long time, double full, double cut) {}
    private static final Map<ServerPlayer, ArrayDeque<Hit>> BOOK = new WeakHashMap<>();

    /** 這個人的額度：飾品已經把最大血量加成幾倍，減傷就少給一點，合起來的耐打程度才會一樣。至少留 5%。 */
    private static double most(ServerPlayer player) {
        double most = RpgSetting.get().trinketGuard();
        return most <= 0.0 ? 0.0 : Math.min(most, Math.max(0.05, 1.0 - (1.0 - most) * TrinketHealth.gained(player)));
    }

    /** full = 沒有飾品時這一下多痛，left = 飾品擋完剩多少。回傳應該受到的傷害。 */
    public static double limit(ServerPlayer player, double full, double left) {
        double most = most(player);
        if (most <= 0.0 || full <= 0.0) return left;
        ArrayDeque<Hit> book = BOOK.computeIfAbsent(player, k -> new ArrayDeque<>());
        long now = player.level().getGameTime();
        while (!book.isEmpty() && (now - book.peek().time >= WINDOW || now < book.peek().time)) book.poll();
        double all = full, used = 0.0;
        for (Hit h : book) { all += h.full; used += h.cut; }
        double want = Math.max(0.0, full - left);
        double cut = Math.min(want, Math.max(0.0, most * all - used));
        book.add(new Hit(now, full, cut));
        return left < full ? full - cut : left;
    }

    /** 戰鬥中飾品想補 want 點血，額度還剩多少就補多少。 */
    public static double heal(ServerPlayer player, double want) {
        double most = most(player);
        if (most <= 0.0 || want <= 0.0) return want;
        ArrayDeque<Hit> book = BOOK.computeIfAbsent(player, k -> new ArrayDeque<>());
        long now = player.level().getGameTime();
        while (!book.isEmpty() && (now - book.peek().time >= WINDOW || now < book.peek().time)) book.poll();
        double all = 0.0, used = 0.0;
        for (Hit h : book) { all += h.full; used += h.cut; }
        if (all <= 0.0) return want; // 最近沒挨打，只受每秒回血上限管
        double give = Math.min(want, Math.max(0.0, most * all - used));
        if (give > 0.0) book.add(new Hit(now, 0.0, give));
        return give;
    }

    /** 自動測試用：重新計算。 */
    public static void clear(ServerPlayer player) { BOOK.remove(player); }
}
