package com.mmorpgcore.network;

import com.mmorpgcore.data.MaidRpgData;
import com.mmorpgcore.util.RpgRules;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** S2C：女僕的等級資料，讓客戶端看著女僕時能顯示。 */
public record SyncMaidPayload(int entityId, MaidRpgData data) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<SyncMaidPayload> TYPE =
            new CustomPacketPayload.Type<>(RpgRules.id("sync_maid"));

    public static final StreamCodec<ByteBuf, SyncMaidPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, SyncMaidPayload::entityId,
            ByteBufCodecs.fromCodec(MaidRpgData.CODEC), SyncMaidPayload::data,
            SyncMaidPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
