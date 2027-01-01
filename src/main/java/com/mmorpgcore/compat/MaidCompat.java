package com.mmorpgcore.compat;

import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgRules;
import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.ItemStack;

/** 車萬女僕 (Touhou Little Maid) 的安全入口：沒安裝或版本不相容時不會崩潰。 */
public final class MaidCompat {
    private MaidCompat() {}

    private static final ResourceLocation MAID = RpgRules.rl(ModCompat.MAID, "maid");
    private static boolean broken;

    /** 模組啟動時呼叫一次。 */
    public static void init() {
        if (!ModCompat.isLoaded(ModCompat.MAID)) return;
        try {
            MaidStorage.register();
        } catch (LinkageError e) {
            LogUtils.getLogger().error("[MMORPG Core] 這個版本的車萬女僕不完全相容：收進膠片時無法保存等級", e);
        }
    }

    public static boolean isMaid(EntityType<?> type) {
        return ModCompat.isLoaded(ModCompat.MAID) && BuiltInRegistries.ENTITY_TYPE.getKey(type).equals(MAID);
    }

    public static boolean isFeedingAnimals(Entity maid) {
        if (broken || !isMaid(maid.getType())) return false;
        try {
            return MaidApi.isFeedingAnimals(maid);
        } catch (LinkageError e) {
            fail(e);
            return false;
        }
    }

    public static void give(Entity maid, ItemStack stack) {
        if (broken || stack.isEmpty() || !isMaid(maid.getType())) return;
        try {
            MaidApi.give(maid, stack);
        } catch (LinkageError e) {
            fail(e);
        }
    }

    private static void fail(LinkageError e) {
        broken = true;
        LogUtils.getLogger().error("[MMORPG Core] 這個版本的車萬女僕不完全相容：餵養經驗與彈藥回收已停用", e);
    }
}
