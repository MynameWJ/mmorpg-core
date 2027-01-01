package com.mmorpgcore.compat;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.ItemHandlerHelper;

/** 直接使用車萬女僕 API 的程式，只能透過 MaidCompat 呼叫。 */
final class MaidApi {
    private MaidApi() {}

    static boolean isFeedingAnimals(Entity entity) {
        return entity instanceof EntityMaid maid && maid.getTask().getUid().getPath().equals("feed_animal");
    }

    /** 放進女僕背包，放不下就不給。 */
    static void give(Entity entity, ItemStack stack) {
        if (entity instanceof EntityMaid maid) ItemHandlerHelper.insertItemStacked(maid.getAvailableInv(false), stack, false);
    }
}
