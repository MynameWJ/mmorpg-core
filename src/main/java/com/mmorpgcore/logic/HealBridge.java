package com.mmorpgcore.logic;

import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/** 法術補血的轉接：魔法模組先告訴這裡「誰正在補血」，等 NeoForge 的補血事件發生時再加成。模組沒裝時完全不會用到。 */
public final class HealBridge {
    private HealBridge() {}

    private static ServerPlayer healer;
    private static UUID target; // null = 這段期間補到的都算
    private static int tick;

    public static void begin(ServerPlayer who, LivingEntity to) {
        healer = who;
        target = to == null ? null : to.getUUID();
        tick = who.server.getTickCount();
    }

    public static void end() { healer = null; }

    /** 這次補血是哪位玩家的法術；不是法術時回傳 null。指定對象的只算一次。 */
    public static ServerPlayer take(LivingEntity healed) {
        ServerPlayer h = healer;
        if (h == null || h.server.getTickCount() != tick || target != null && !target.equals(healed.getUUID())) return null;
        if (target != null) healer = null;
        return h;
    }
}
