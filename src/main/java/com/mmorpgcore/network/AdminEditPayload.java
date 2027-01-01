package com.mmorpgcore.network;

import com.mmorpgcore.util.RpgRules;
import io.netty.buffer.ByteBuf;
import java.util.List;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** C2S：管理介面按下「套用」時送出的修改。空清單 = 要求開啟介面。伺服器會重新檢查權限與每個數值。 */
public record AdminEditPayload(List<Edit> edits) implements CustomPacketPayload {
    public static final int MAX_EDITS = 1024;

    public record Edit(boolean mob, String section, String key, String value) {
        static final StreamCodec<ByteBuf, Edit> CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Edit::mob,
                ByteBufCodecs.stringUtf8(256), Edit::section,
                ByteBufCodecs.stringUtf8(256), Edit::key,
                ByteBufCodecs.stringUtf8(16384), Edit::value,
                Edit::new);
    }

    public static final CustomPacketPayload.Type<AdminEditPayload> TYPE =
            new CustomPacketPayload.Type<>(RpgRules.id("admin_edit"));

    public static final StreamCodec<ByteBuf, AdminEditPayload> STREAM_CODEC = StreamCodec.composite(
            Edit.CODEC.apply(ByteBufCodecs.list(MAX_EDITS)), AdminEditPayload::edits,
            AdminEditPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
