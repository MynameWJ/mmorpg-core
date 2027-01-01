package com.mmorpgcore.logic;

import com.mmorpgcore.network.PartyPayload;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;

/** 每隻 Boss 的傷害表：所有打到牠的玩家各打了多少 (不管有沒有組隊)。不存檔，只在伺服器執行緒使用。 */
public final class BossBoard {
    private BossBoard() {}

    private static final class Fight {
        final LivingEntity boss;
        final Map<UUID, String> names = new LinkedHashMap<>();
        final Map<UUID, Double> damage = new HashMap<>();
        int lastTick;
        Fight(LivingEntity boss) { this.boss = boss; }
    }

    /** 玩家 → 最近一場 Boss 戰。 */
    private static final Map<UUID, Fight> LAST = new HashMap<>();

    public static void record(MinecraftServer server, LivingEntity boss, UUID player, String name, double amount) {
        Fight fight = null;
        for (Fight f : LAST.values()) if (f.boss == boss) fight = f;
        if (fight == null) fight = new Fight(boss);
        fight.names.put(player, name);
        fight.damage.merge(player, amount, Double::sum);
        fight.lastTick = server.getTickCount();
        LAST.put(player, fight);
        // 沒動手的隊友 (補師、坦克) 也看得到，除非他自己正在打別隻
        for (UUID mate : PartyService.members(server, player)) {
            Fight other = LAST.get(mate);
            if (other == null || !other.damage.containsKey(mate) || other.lastTick < fight.lastTick - 200) LAST.put(mate, fight);
        }
    }

    /** 每位玩家對這隻 Boss 的總傷害 (女僕、寵物算主人的)。 */
    static Map<UUID, Double> damage(LivingEntity boss) {
        for (Fight f : LAST.values()) if (f.boss == boss) return Map.copyOf(f.damage);
        return Map.of();
    }

    /** 這場戰鬥還在進行 (30 秒內有人打到)，面板需要持續更新。 */
    static boolean active(UUID player, int now) {
        Fight f = LAST.get(player);
        return f != null && now - f.lastTick < 600;
    }

    static PartyPayload.Boss view(UUID player) {
        Fight f = LAST.get(player);
        if (f == null) return PartyPayload.Boss.NONE;
        List<PartyPayload.Hit> hits = new ArrayList<>();
        f.names.forEach((id, name) -> hits.add(new PartyPayload.Hit(name, f.damage.get(id).floatValue())));
        hits.sort((a, b) -> Float.compare(b.damage(), a.damage()));
        boolean dead = f.boss.isDeadOrDying();
        String name = (f.boss.hasCustomName() ? f.boss.getCustomName() : f.boss.getType().getDescription()).getString();
        return new PartyPayload.Boss(name, dead ? 0F : f.boss.getHealth(), f.boss.getMaxHealth(),
                List.copyOf(hits.subList(0, Math.min(hits.size(), 40))));
    }

    /** 關閉世界時清空，單人模式換存檔才不會看到上一個世界的資料。 */
    public static void clear() { LAST.clear(); }
}
