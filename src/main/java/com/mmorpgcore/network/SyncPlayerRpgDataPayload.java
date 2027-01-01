package com.mmorpgcore.network;

import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.Mitigation;
import com.mmorpgcore.util.RpgRules;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** S2C：把玩家的完整 RPG 資料同步給客戶端。 */
public record SyncPlayerRpgDataPayload(PlayerRpgData data, Mitigation mitigation) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<SyncPlayerRpgDataPayload> TYPE =
            new CustomPacketPayload.Type<>(RpgRules.id("sync_player_data"));

    public static final StreamCodec<ByteBuf, SyncPlayerRpgDataPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.fromCodec(PlayerRpgData.CODEC), SyncPlayerRpgDataPayload::data,
            Mitigation.CODEC, SyncPlayerRpgDataPayload::mitigation,
            SyncPlayerRpgDataPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
