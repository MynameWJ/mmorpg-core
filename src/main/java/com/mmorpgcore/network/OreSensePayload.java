package com.mmorpgcore.network;

import com.mmorpgcore.util.RpgRules;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** S2C：礦脈感應，這些位置的礦石亮幾刻。 */
public record OreSensePayload(List<BlockPos> ores, int ticks) implements CustomPacketPayload {
    public static final int MAX = 128;
    public static final CustomPacketPayload.Type<OreSensePayload> TYPE = new CustomPacketPayload.Type<>(RpgRules.id("ore_sense"));
    public static final StreamCodec<ByteBuf, OreSensePayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list(MAX)), OreSensePayload::ores,
            ByteBufCodecs.VAR_INT, OreSensePayload::ticks, OreSensePayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
