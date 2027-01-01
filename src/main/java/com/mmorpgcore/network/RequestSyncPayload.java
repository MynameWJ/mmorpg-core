package com.mmorpgcore.network;

import com.mmorpgcore.util.RpgRules;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** C2S：開啟面板時請求伺服器重新同步 (熟練度經驗平常不會每次同步)。 */
public record RequestSyncPayload() implements CustomPacketPayload {
    public static final RequestSyncPayload INSTANCE = new RequestSyncPayload();

    public static final CustomPacketPayload.Type<RequestSyncPayload> TYPE =
            new CustomPacketPayload.Type<>(RpgRules.id("request_sync"));

    public static final StreamCodec<ByteBuf, RequestSyncPayload> STREAM_CODEC = StreamCodec.unit(INSTANCE);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
