package com.mmorpgcore.dev;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;

/** 測試用：環境變數 HEALCAP = 飾品回血每秒最多最大血量的幾分之幾 (2 秒一結)，超過的不算。HEALLOG=1 印出總量。 */
final class HealTest {
    private HealTest() {}
    private static final double CAP = Double.parseDouble(System.getenv().getOrDefault("HEALCAP", "-1"));
    private static final Map<ServerPlayer, ArrayDeque<double[]>> BOOK = new WeakHashMap<>();

    static void register() {
        if (CAP < 0) return;
        Sim.out("飾品回血上限 每秒 " + CAP);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (LivingHealEvent e) -> {
            if (!(e.getEntity() instanceof ServerPlayer p) || e.getAmount() <= 0) return;
            if (!StackWalker.getInstance().walk(s -> s.limit(24).anyMatch(x -> x.getClassName().contains("flame_chase")))) return; // 飾品模組叫的回血才算
            var q = BOOK.computeIfAbsent(p, k -> new ArrayDeque<>());
            long now = p.serverLevel().getGameTime();
            while (!q.isEmpty() && (now - q.peek()[0] >= 40 || now < q.peek()[0])) q.poll();
            double used = q.stream().mapToDouble(x -> x[1]).sum(), left = Math.max(0, CAP * 2 * p.getMaxHealth() - used), give = Math.min(e.getAmount(), left);
            if (give > 0) q.add(new double[] {now, give});
            e.setAmount((float) give);
        });
    }
}
