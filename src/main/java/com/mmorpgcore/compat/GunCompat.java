package com.mmorpgcore.compat;

import com.mmorpgcore.util.ModCompat;
import com.mojang.logging.LogUtils;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/** 槍械模組的安全入口：沒安裝 TaC Zero，或它的版本不相容時，一律當作沒有槍，不會崩潰。 */
public final class GunCompat {
    private GunCompat() {}

    /** shot = 一發 (含全部彈丸與爆炸) 的原始傷害；dps = 綜合每秒傷害。 */
    public record Gun(ResourceLocation id, ResourceLocation ammo, double shot, double dps, boolean explosive) {}

    private static boolean broken;

    private static <T> T call(Supplier<T> action, T fallback) {
        if (broken || !ModCompat.gunInstalled()) return fallback;
        try {
            return action.get();
        } catch (LinkageError e) {
            broken = true;
            LogUtils.getLogger().error("[MMORPG Core] 這個版本的 TaC Zero 不相容，槍械平衡已停用", e);
            return fallback;
        }
    }

    public static void onSpawn(Entity entity) {
        call(() -> {
            TaczCompat.onSpawn(entity);
            return null;
        }, null);
    }

    /** 這次傷害是哪一把槍造成的；不是槍械傷害時回傳 null。 */
    public static Gun fromSource(DamageSource source, LivingEntity shooter) {
        return call(() -> TaczCompat.fromSource(source, shooter), null);
    }

    public static Gun gun(ResourceLocation id) { return call(() -> TaczCompat.gun(id), null); }

    public static List<ResourceLocation> allGuns() { return call(TaczCompat::allGuns, List.of()); }

    public static ItemStack ammo(Gun gun) { return call(() -> TaczCompat.ammo(gun), ItemStack.EMPTY); }
}
