package com.mmorpgcore.network;

import com.mmorpgcore.util.RpgRules;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * S2C：自己的隊伍 (第一位是隊長，沒有隊伍時為空)、待回覆的邀請 (邀請人名稱，沒有時為空字串)、
 * 友傷開關、平均分的比例 (%)、目前的組隊經驗加成、最近一場 Boss 戰的傷害表。
 */
public record PartyPayload(List<Member> members, String inviter, boolean friendlyFire, int even, float bonus, Boss boss)
        implements CustomPacketPayload {
    public static final int OFFLINE = 0, FAR = 1, NEAR = 2;

    /** health = 血量比例，maxHealth = 最大血量，cls = 主職，damage = 總傷害，heal = 補給隊友的血，state = OFFLINE / FAR (分不到經驗) / NEAR。 */
    public record Member(UUID id, String name, String cls, int level, float health, float maxHealth, float damage, float heal, int state) {
        static final StreamCodec<ByteBuf, Member> CODEC = StreamCodec.of((buf, m) -> {
            UUIDUtil.STREAM_CODEC.encode(buf, m.id);
            ByteBufCodecs.STRING_UTF8.encode(buf, m.name);
            ByteBufCodecs.STRING_UTF8.encode(buf, m.cls);
            ByteBufCodecs.VAR_INT.encode(buf, m.level);
            buf.writeFloat(m.health).writeFloat(m.maxHealth).writeFloat(m.damage).writeFloat(m.heal).writeByte(m.state);
        }, buf -> new Member(UUIDUtil.STREAM_CODEC.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf), ByteBufCodecs.STRING_UTF8.decode(buf),
                ByteBufCodecs.VAR_INT.decode(buf), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readByte()));
    }

    public record Hit(String name, float damage) {
        static final StreamCodec<ByteBuf, Hit> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Hit::name, ByteBufCodecs.FLOAT, Hit::damage, Hit::new);
    }

    public record Boss(String name, float health, float maxHealth, List<Hit> hits) {
        public static final Boss NONE = new Boss("", 0F, 0F, List.of());
        static final StreamCodec<ByteBuf, Boss> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Boss::name, ByteBufCodecs.FLOAT, Boss::health,
                ByteBufCodecs.FLOAT, Boss::maxHealth, Hit.CODEC.apply(ByteBufCodecs.list(64)), Boss::hits, Boss::new);
    }

    public static final PartyPayload EMPTY = new PartyPayload(List.of(), "", false, 0, 0F, Boss.NONE);
    public static final CustomPacketPayload.Type<PartyPayload> TYPE = new CustomPacketPayload.Type<>(RpgRules.id("party"));

    public static final StreamCodec<ByteBuf, PartyPayload> STREAM_CODEC = StreamCodec.composite(
            Member.CODEC.apply(ByteBufCodecs.list(64)), PartyPayload::members,
            ByteBufCodecs.STRING_UTF8, PartyPayload::inviter,
            ByteBufCodecs.BOOL, PartyPayload::friendlyFire,
            ByteBufCodecs.VAR_INT, PartyPayload::even,
            ByteBufCodecs.FLOAT, PartyPayload::bonus,
            Boss.CODEC, PartyPayload::boss, PartyPayload::new);

    /** 客戶端目前收到的資料，給面板顯示。登入時伺服器一定會重送。 */
    public static volatile PartyPayload current = EMPTY;

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
