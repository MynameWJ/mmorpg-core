package com.mmorpgcore.network;

import com.mmorpgcore.util.RpgRules;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** S2C：兩份設定檔的目前內容，給管理介面顯示。open = true 時開啟介面，否則只更新已開啟的介面。 */
public record AdminConfigPayload(String setting, String mob, String message, boolean open) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<AdminConfigPayload> TYPE =
            new CustomPacketPayload.Type<>(RpgRules.id("admin_config"));

    public static final StreamCodec<ByteBuf, AdminConfigPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(262144), AdminConfigPayload::setting,
            ByteBufCodecs.stringUtf8(262144), AdminConfigPayload::mob,
            ByteBufCodecs.stringUtf8(4096), AdminConfigPayload::message,
            ByteBufCodecs.BOOL, AdminConfigPayload::open,
            AdminConfigPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
