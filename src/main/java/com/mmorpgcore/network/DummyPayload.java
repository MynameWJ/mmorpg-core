package com.mmorpgcore.network;

import com.mmorpgcore.util.RpgRules;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** C2S：調整訓練假人。 */
public record DummyPayload(int entityId, int action, int value) implements CustomPacketPayload {
    public static final int LEVEL = 0, ARMOR = 1, RESET = 2, PICK_UP = 3, BOSS = 4;
    public static final CustomPacketPayload.Type<DummyPayload> TYPE = new CustomPacketPayload.Type<>(RpgRules.id("dummy"));
    public static final StreamCodec<ByteBuf, DummyPayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, DummyPayload::entityId, ByteBufCodecs.VAR_INT, DummyPayload::action,
            ByteBufCodecs.VAR_INT, DummyPayload::value, DummyPayload::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
