package com.mmorpgcore.network;

import com.mmorpgcore.util.RpgRules;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** S2C：把伺服器的 setting.toml 內容 (已合併預設值、不含註解) 傳給客戶端，讓面板顯示與伺服器一致。 */
public record SyncSettingPayload(String text) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<SyncSettingPayload> TYPE =
            new CustomPacketPayload.Type<>(RpgRules.id("sync_setting"));

    public static final StreamCodec<ByteBuf, SyncSettingPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.stringUtf8(262144), SyncSettingPayload::text,
            SyncSettingPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
