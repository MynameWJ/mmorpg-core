package com.mmorpgcore.compat;

import com.mojang.logging.LogUtils;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.resource.index.CommonGunIndex;
import com.tacz.guns.resource.pojo.data.gun.Bolt;
import com.tacz.guns.resource.pojo.data.gun.BulletData;
import com.tacz.guns.resource.pojo.data.gun.BurstData;
import com.tacz.guns.resource.pojo.data.gun.ExplosionData;
import com.tacz.guns.resource.pojo.data.gun.ExtraDamage;
import com.tacz.guns.resource.pojo.data.gun.FeedType;
import com.tacz.guns.resource.pojo.data.gun.GunData;
import com.tacz.guns.resource.pojo.data.gun.GunReloadData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/** 直接使用 TaC Zero API 的程式。只能透過 GunCompat 呼叫，沒安裝 TaC Zero 時這個類別不會被載入。 */
final class TaczCompat {
    private TaczCompat() {}

    /** 半自動槍以每分鐘最多 400 次點擊計算。 */
    private static final double CLICK_INTERVAL = 60.0 / 400.0;
    private static final long EXPLOSION_MEMORY = 20L * 30;

    private record Fired(ResourceLocation gun, long time) {}

    private static final Map<CommonGunIndex, GunCompat.Gun> CACHE = new WeakHashMap<>(); // 槍包重新載入後會是新的物件
    private static Map<String, Double> medians = Map.of();
    private static Object mediansKey; // 槍包重新載入後索引會是新的物件，用第一把槍的索引判斷要不要重算
    private static int mediansSize = -1;
    private static final Map<UUID, Fired> LAST_EXPLOSIVE = new HashMap<>();

    /** 爆炸的傷害來源只記錄開槍的人、不記錄子彈，所以發射時先記住是哪一把槍。 */
    static void onSpawn(Entity entity) {
        if (entity.level().isClientSide() || !(entity instanceof EntityKineticBullet bullet) || !(bullet.getOwner() instanceof LivingEntity shooter)) return;
        GunCompat.Gun gun = gun(bullet.getGunId());
        if (gun != null && gun.explosive()) {
            LAST_EXPLOSIVE.put(shooter.getUUID(), new Fired(bullet.getGunId(), shooter.level().getGameTime()));
        }
    }

    static GunCompat.Gun fromSource(DamageSource source, LivingEntity shooter) {
        if (source.getDirectEntity() instanceof EntityKineticBullet bullet) return gun(bullet.getGunId());
        if (source.is(DamageTypeTags.IS_EXPLOSION) && source.getDirectEntity() == shooter) {
            Fired f = LAST_EXPLOSIVE.get(shooter.getUUID());
            long age = f == null ? Long.MAX_VALUE : shooter.level().getGameTime() - f.time();
            if (age >= 0 && age <= EXPLOSION_MEMORY) return gun(f.gun());
        }
        return null;
    }

    static GunCompat.Gun gun(ResourceLocation id) {
        CommonGunIndex index = TimelessAPI.getCommonGunIndex(id).orElse(null);
        if (index == null) return null;
        synchronized (CACHE) {
            return CACHE.computeIfAbsent(index, i -> measure(id, i));
        }
    }

    static double typeMedian(String type) {
        var all = TimelessAPI.getAllCommonGunIndex();
        Object key = all.isEmpty() ? null : all.iterator().next().getValue();
        synchronized (CACHE) {
            if (key != mediansKey || all.size() != mediansSize) {
                Map<String, List<Double>> byType = new HashMap<>();
                for (Map.Entry<ResourceLocation, CommonGunIndex> e : all) {
                    GunCompat.Gun g = CACHE.computeIfAbsent(e.getValue(), i -> measure(e.getKey(), i));
                    byType.computeIfAbsent(g.type(), t -> new ArrayList<>()).add(g.dps());
                }
                Map<String, Double> out = new HashMap<>();
                byType.forEach((t, list) -> {
                    list.sort(null);
                    int n = list.size();
                    out.put(t, n % 2 == 1 ? list.get(n / 2) : (list.get(n / 2 - 1) + list.get(n / 2)) / 2.0);
                });
                medians = out;
                mediansKey = key;
                mediansSize = all.size();
            }
            return medians.getOrDefault(type, 0.0);
        }
    }

    static Object packKey() {
        typeMedian(""); // 需要時會重算
        synchronized (CACHE) { return medians; }
    }

    static void register() {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((com.tacz.guns.api.event.common.EntityHurtByGunEvent.Pre e) -> {
            if (!e.isHeadShot() || e.getAttacker() == null || e.getAttacker().level().isClientSide()) return;
            if (!(e.getAttacker() instanceof net.minecraft.world.entity.player.Player) && !MaidCompat.isMaid(e.getAttacker().getType())) return;
            GunCompat.Gun gun = gun(e.getGunId());
            if (gun != null) e.setHeadshotMultiplier((float) (e.getHeadshotMultiplier() * com.mmorpgcore.config.RpgSetting.get().gunHeadFactor(gun)));
        });
    }

    static List<ResourceLocation> allGuns() {
        return TimelessAPI.getAllCommonGunIndex().stream().map(Map.Entry::getKey).sorted().toList();
    }

    static void refill(net.minecraft.server.level.ServerPlayer player, double share) {
        ItemStack stack = player.getMainHandItem();
        var gun = com.tacz.guns.api.item.IGun.getIGunOrNull(stack);
        if (gun == null) return;
        CommonGunIndex index = TimelessAPI.getCommonGunIndex(gun.getGunId(stack)).orElse(null);
        if (index == null) return;
        int max = com.tacz.guns.util.AttachmentDataUtils.getAmmoCountWithAttachment(stack, index.getGunData());
        int now = gun.getCurrentAmmoCount(stack);
        if (now < max) gun.setCurrentAmmoCount(stack, Math.min(max, now + Math.max(1, (int) Math.round(max * share))));
    }

    static ItemStack ammo(GunCompat.Gun gun) {
        return AmmoItemBuilder.create().setId(gun.ammo()).setCount(1).build();
    }

    // ------------------------------------------------------------------ 從槍包資料估算威力
    private static GunCompat.Gun measure(ResourceLocation id, CommonGunIndex index) {
        GunData d = index.getGunData();
        String type = index.getType() == null ? "" : index.getType();
        BulletData b = d.getBulletData();
        double shot = b.getDamageAmount();
        ExtraDamage extra = b.getExtraDamage();
        if (extra != null && extra.getDamageAdjust() != null && !extra.getDamageAdjust().isEmpty()) {
            shot = extra.getDamageAdjust().getFirst().getDamage(); // 近距離傷害
        }
        ExplosionData boom = b.getExplosionData();
        boolean explosive = boom != null && boom.isExplode();
        double blast = explosive ? boom.getDamage() : 0.0;
        shot = Math.max(0.1, shot + blast);
        double head = extra == null ? 1.0 : Math.max(0.0, extra.getHeadShotMultiplier());

        double interval = interval(d);
        int mag = Math.max(1, d.getAmmoAmount());
        double burst = shot / interval;
        double sustained = shot * mag / (mag * interval + reload(d, mag));
        // 打小怪靠爆發、打 Boss 靠持續輸出，取幾何平均當作這把槍的綜合威力
        double dps = Math.sqrt(burst * sustained);
        LogUtils.getLogger().debug("[MMORPG Core] 槍械 {} 每發 {} 爆發 {} 持續 {}", id, shot, burst, sustained);
        return new GunCompat.Gun(id, d.getAmmoId(), shot, dps, explosive, type, head, Math.max(0.0, Math.min(1.0, blast / shot)));
    }

    private static double interval(GunData d) {
        double interval = 60.0 / Math.max(1, d.getRoundsPerMinute());
        if (d.getBolt() == Bolt.MANUAL_ACTION) return interval + Math.max(0, d.getBoltActionTime());
        List<FireMode> modes = d.getFireModeSet();
        if (modes == null || modes.contains(FireMode.AUTO)) return interval;
        BurstData burst = d.getBurstData();
        if (modes.contains(FireMode.BURST) && burst != null) {
            int count = Math.max(1, burst.getCount());
            return ((count - 1) * 60.0 / Math.max(1, burst.getBpm()) + Math.max(0.05, burst.getMinInterval())) / count;
        }
        return Math.max(interval, CLICK_INTERVAL);
    }

    private static double reload(GunData d, int mag) {
        Map<String, Object> script = d.getScriptParam();
        if (script != null && script.get("loop") instanceof Number loop) { // 一發一發裝填的槍
            return param(script, "intro_empty") + loop.doubleValue() * (mag - 1) + param(script, "ending");
        }
        GunReloadData r = d.getReloadData();
        if (r == null || r.getType() == FeedType.INVENTORY) return 0;
        double time = r.getCooldown() == null ? 0 : r.getCooldown().getEmptyTime();
        if (time <= 0 && r.getFeed() != null) time = r.getFeed().getEmptyTime();
        return Math.max(0, time);
    }

    private static double param(Map<String, Object> script, String key) {
        return script.get(key) instanceof Number n ? n.doubleValue() : 0;
    }
}
