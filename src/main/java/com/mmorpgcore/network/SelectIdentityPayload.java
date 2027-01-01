package com.mmorpgcore.network;

import com.mmorpgcore.util.RpgRules;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** C2S：選擇種族、主職、副職專精。還沒決定的填 NONE，可以一步一步選。 */
public record SelectIdentityPayload(String race, String playerClass, String focus) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<SelectIdentityPayload> TYPE =
            new CustomPacketPayload.Type<>(RpgRules.id("select_identity"));

    public static final StreamCodec<ByteBuf, SelectIdentityPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, SelectIdentityPayload::race,
            ByteBufCodecs.STRING_UTF8, SelectIdentityPayload::playerClass,
            ByteBufCodecs.STRING_UTF8, SelectIdentityPayload::focus,
            SelectIdentityPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
