package com.mmorpgcore.item;

import com.mmorpgcore.MmorpgCore;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** 蓋在料理上的「廚師製作」標記：誰做的、當時的能力等級 (只記 10、20… 解鎖點，同一位廚師的料理才疊得起來)。 */
public record ChefMark(String name, int level) {
    public static final Codec<ChefMark> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("name").forGetter(ChefMark::name),
            Codec.INT.fieldOf("level").forGetter(ChefMark::level)).apply(i, ChefMark::new));
    private static final StreamCodec<RegistryFriendlyByteBuf, ChefMark> STREAM = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, ChefMark::name, ByteBufCodecs.VAR_INT, ChefMark::level, ChefMark::new);

    public static final DeferredRegister<DataComponentType<?>> COMPONENTS = DeferredRegister.create(Registries.DATA_COMPONENT_TYPE, MmorpgCore.MODID);
    public static final DeferredHolder<DataComponentType<?>, DataComponentType<ChefMark>> TYPE = COMPONENTS.register("chef_mark",
            () -> DataComponentType.<ChefMark>builder().persistent(CODEC).networkSynchronized(STREAM).build());
}
