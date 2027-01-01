package com.mmorpgcore.network;

import com.mmorpgcore.util.RpgRules;
import java.util.List;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** S2C：面板「整體」分頁。每一列能力由哪些來源組成，只供顯示。 */
public record OverviewPayload(List<Row> rows, List<Component> silent, int kind, Late mob, Late boss) implements CustomPacketPayload {
    /** 打中時的加傷是誰給的：NOBODY = 不用顯示。 */
    public static final int NOBODY = 0, BY_TRINKET = 1, BY_GEAR = 2, BY_BOTH = 3;
    public boolean trinkets() { return kind != NOBODY; }
    public static final int GEAR = 0, TRINKET = 1, STAT = 2, OTHER = 3;
    /** 算法：(base + ADD 總和) × (1 + BASE 總和) × 每個 (1 + TIMES) × (1 + CLASS 總和) × (1 + DEALT 總和)。 */
    public static final int ADD = 0, BASE = 1, TIMES = 2, CLASS = 3, DEALT = 4;
    public static final String DAMAGE = "damage:", CUT = "cut", SWING = "swing:", BARE = "空手或拿工具，沒有近戰傷害加成";

    public record Part(int group, Component name, int op, double amount) {
        static final StreamCodec<RegistryFriendlyByteBuf, Part> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Part::group,
                ComponentSerialization.TRUSTED_STREAM_CODEC, Part::name, ByteBufCodecs.VAR_INT, Part::op, ByteBufCodecs.DOUBLE, Part::amount, Part::new);
    }

    /** key = 屬性代號、damage:MELEE… 或 cut。value = 遊戲裡真正的數值 (可能被屬性上限擋住)。 */
    public record Row(String key, double base, double value, List<Part> parts) {
        static final StreamCodec<RegistryFriendlyByteBuf, Row> CODEC = StreamCodec.composite(ByteBufCodecs.STRING_UTF8, Row::key,
                ByteBufCodecs.DOUBLE, Row::base, ByteBufCodecs.DOUBLE, Row::value, Part.CODEC.apply(ByteBufCodecs.list(256)), Row::parts, Row::new);

        /** 照算法算一次；without = 不算哪一組，-1 = 全部都算。 */
        public double total(int without) {
            double add = base, mul = 1, times = 1, cls = 1, dealt = 1;
            for (Part p : parts) {
                if (p.group == without) continue;
                switch (p.op) {
                    case ADD -> add += p.amount;
                    case BASE -> mul += p.amount;
                    case CLASS -> cls += p.amount;
                    case DEALT -> dealt += p.amount;
                    default -> times *= 1 + p.amount;
                }
            }
            return add * mul * times * cls * Math.max(0, dealt);
        }
    }

    /** 飾品打中時多乘的倍數，最近幾下的平均：raw = 打折前、given = 打折後、free = 幾倍以內不打折 (0 = 不打折)，low～high = 打折後單一下最低到最高。 */
    public record Late(int hits, double raw, double given, double free, double low, double high) {
        public static final Late NONE = new Late(0, 1, 1, 0, 1, 1);
        static final StreamCodec<RegistryFriendlyByteBuf, Late> CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, Late::hits,
                ByteBufCodecs.DOUBLE, Late::raw, ByteBufCodecs.DOUBLE, Late::given, ByteBufCodecs.DOUBLE, Late::free, ByteBufCodecs.DOUBLE, Late::low, ByteBufCodecs.DOUBLE, Late::high, Late::new);
    }

    public static final OverviewPayload EMPTY = new OverviewPayload(List.of(), List.of(), NOBODY, Late.NONE, Late.NONE);
    public static final CustomPacketPayload.Type<OverviewPayload> TYPE = new CustomPacketPayload.Type<>(RpgRules.id("overview"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OverviewPayload> STREAM_CODEC = StreamCodec.composite(
            Row.CODEC.apply(ByteBufCodecs.list(256)), OverviewPayload::rows,
            ComponentSerialization.TRUSTED_STREAM_CODEC.apply(ByteBufCodecs.list(256)), OverviewPayload::silent,
            ByteBufCodecs.VAR_INT, OverviewPayload::kind, Late.CODEC, OverviewPayload::mob, Late.CODEC, OverviewPayload::boss, OverviewPayload::new);

    /** 客戶端目前收到的資料。 */
    public static volatile OverviewPayload current = EMPTY;

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() { return TYPE; }
}
