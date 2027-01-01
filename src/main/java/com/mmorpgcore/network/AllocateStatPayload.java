package com.mmorpgcore.network;

import com.mmorpgcore.util.RpgRules;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** C2S：配點 (statName = STR/INT/AGI/VIT, amount = 點數)。 */
public record AllocateStatPayload(String statName, int amount) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<AllocateStatPayload> TYPE =
            new CustomPacketPayload.Type<>(RpgRules.id("allocate_stat"));

    public static final StreamCodec<ByteBuf, AllocateStatPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, AllocateStatPayload::statName,
            ByteBufCodecs.VAR_INT, AllocateStatPayload::amount,
            AllocateStatPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
