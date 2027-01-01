package com.mmorpgcore.compat;

import com.github.tartaricacid.touhoulittlemaid.api.event.MaidAndItemTransformEvent;
import com.mmorpgcore.data.MaidRpgData;
import com.mmorpgcore.data.ModAttachments;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.neoforged.neoforge.common.NeoForge;

/**
 * 女僕收進膠片、魂符等物品時保存等級。膠片放出女僕時只會還原原版資料，不含本模組附加的資料，
 * 所以另外寫一份到物品裡。只在有安裝車萬女僕時載入。
 */
final class MaidStorage {
    private MaidStorage() {}

    private static final String KEY = "mmorpgcore_maid";

    static void register() {
        NeoForge.EVENT_BUS.addListener(MaidStorage::onStore);
        NeoForge.EVENT_BUS.addListener(MaidStorage::onRelease);
    }

    private static void onStore(MaidAndItemTransformEvent.ToItem event) {
        MaidRpgData.CODEC.encodeStart(NbtOps.INSTANCE, event.getMaid().getData(ModAttachments.MAID_DATA))
                .ifSuccess(tag -> event.getData().put(KEY, tag));
    }

    private static void onRelease(MaidAndItemTransformEvent.ToMaid event) {
        CompoundTag data = event.getData();
        if (!data.contains(KEY)) return;
        MaidRpgData.CODEC.parse(NbtOps.INSTANCE, data.get(KEY))
                .ifSuccess(d -> event.getMaid().setData(ModAttachments.MAID_DATA, d));
    }
}
