package com.mmorpgcore.util;

import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;

/**
 * 伺服器 → 客戶端同步入口。
 * 第 1~3 部分只呼叫 RpgSync.sync(player)；第 4 部分的 ModPayloads 會呼叫 setHandler(...) 掛上實際的 S2C 封包發送。
 * 這樣前三部分可獨立編譯與測試。
 */
public final class RpgSync {
    private RpgSync() {}

    private static Consumer<ServerPlayer> handler = player -> {};

    public static void setHandler(Consumer<ServerPlayer> newHandler) {
        handler = newHandler;
    }

    public static void sync(ServerPlayer player) {
        handler.accept(player);
    }
}
