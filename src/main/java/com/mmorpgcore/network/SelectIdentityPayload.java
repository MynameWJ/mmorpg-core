package com.mmorpgcore.network;

import com.mmorpgcore.util.RpgRules;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** C2S：初次選擇種族與職業。 */
public record SelectIdentityPayload(String race, String playerClass) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<SelectIdentityPayload> TYPE =
            new CustomPacketPayload.Type<>(RpgRules.id("select_identity"));

    public static final StreamCodec<ByteBuf, SelectIdentityPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, SelectIdentityPayload::race,
            ByteBufCodecs.STRING_UTF8, SelectIdentityPayload::playerClass,
            SelectIdentityPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
