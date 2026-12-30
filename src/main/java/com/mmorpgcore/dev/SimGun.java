package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.compat.GunCompat;
import com.tacz.guns.api.GunProperties;
import com.tacz.guns.api.TimelessAPI;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.attachment.AttachmentType;
import com.tacz.guns.api.item.builder.AttachmentItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import com.tacz.guns.resource.modifier.AttachmentCacheProperty;
import com.tacz.guns.util.AttachmentDataUtils;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;

/** 測試用：裝配件的槍。武器寫 kit:槍ID#配件,配件；grid@kits = 每把槍列出值得實測的配法。 */
final class SimGun {
    private SimGun() {}

    /** 打假人：傷害次數、有打中的拍數、上一次的拍數。 */
    static final Map<UUID, int[]> HITS = new java.util.HashMap<>();
    static void listen() {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post e) -> {
            int[] n = HITS.get(e.getEntity().getUUID());
            if (n == null || e.getNewDamage() <= 0) return;
            n[0]++;
            if (n[2] != server.getTickCount()) { n[1]++; n[2] = server.getTickCount(); }
        });
    }

    static void dummy(Arena x, int lv) {
        Mob m = mob(x, "mmorpgcore:training_dummy", lv, 0, 4);
        m.setNoAi(true);
        m.setSilent(true);
        ((com.mmorpgcore.entity.TrainingDummy) m).setDummyLevel(lv);
        HITS.put(m.getUUID(), new int[] {0, 0, -1});
    }

    static void arm(Bot b, String text) {
        String[] w = text.split("#");
        var data = TimelessAPI.getCommonGunIndex(ResourceLocation.parse(w[0])).orElseThrow().getGunData();
        SimMods.kit = s -> {
            for (String a : w[1].split(",")) if (!put(s, a)) throw new IllegalStateException("裝不上 " + a + " 到 " + w[0]);
            IGun.getIGunOrNull(s).setCurrentAmmoCount(s, AttachmentDataUtils.getAmmoCountWithAttachment(s, data));
        };
        try { SimMods.gunner(b, w[0], data.getAmmoAmount(), data.getFireModeSet().contains(FireMode.AUTO)); } finally { SimMods.kit = null; }
    }

    private static boolean put(ItemStack gun, String id) {
        IGun g = IGun.getIGunOrNull(gun);
        ItemStack a = AttachmentItemBuilder.create().setId(ResourceLocation.parse(id)).build();
        AttachmentType t = TimelessAPI.getCommonAttachmentIndex(ResourceLocation.parse(id)).orElseThrow().getType();
        if (!g.allowAttachmentType(gun, t) || !g.allowAttachment(gun, a)) return false;
        g.installAttachment(level.registryAccess(), gun, a);
        return id.equals(String.valueOf(g.getAttachmentId(gun, t)));
    }

    private record Stat(double damage, int rpm, int mag, double head, double spread, double pierce, double ignore, boolean boom, double blast, boolean fire) {
        /** 只用來篩選，最後哪個配法最強看實測。 */
        double score() { return (damage + (boom ? blast : 0)) * rpm * Math.pow(mag, 0.3) * (1 + 0.05 * head) * (1 + 0.1 * ignore) / (1 + 0.12 * Math.max(0, spread)); }
        String key() { return f("%.2f/%d/%d/%.2f/%.2f/%.1f/%.2f/%s/%.1f/%s", damage, rpm, mag, head, spread, pierce, ignore, boom, blast, fire); }
    }

    private static Stat stat(ItemStack s, com.tacz.guns.resource.pojo.data.gun.GunData d) {
        AttachmentCacheProperty p = new AttachmentCacheProperty();
        p.eval(s, d);
        var dmg = p.getCache(GunProperties.DAMAGE);
        var boom = p.getCache(GunProperties.EXPLOSION);
        var spread = p.getCache(GunProperties.INACCURACY);
        var fire = p.getCache(GunProperties.IGNITE);
        Float v = spread == null ? null : spread.get(com.tacz.guns.resource.pojo.data.gun.InaccuracyType.STAND);
        return new Stat(dmg == null || dmg.isEmpty() ? 0 : dmg.getFirst().getDamage(), p.getCache(GunProperties.ROUNDS_PER_MINUTE), AttachmentDataUtils.getAmmoCountWithAttachment(s, d),
                p.getCache(GunProperties.HEADSHOT_MULTIPLIER), v == null ? 0 : v, p.getCache(GunProperties.PIERCE), p.getCache(GunProperties.ARMOR_IGNORE), boom != null && boom.isExplode(), boom == null ? 0 : boom.getDamage(), fire != null && fire.isIgniteEntity());
    }

    static void kits() {
        Map<AttachmentType, List<String>> all = new LinkedHashMap<>();
        for (var e : TimelessAPI.getAllCommonAttachmentIndex()) all.computeIfAbsent(e.getValue().getType(), t -> new ArrayList<>()).add(e.getKey().toString());
        all.values().forEach(l -> l.sort(null));
        AttachmentType[] rest = {AttachmentType.MUZZLE, AttachmentType.STOCK, AttachmentType.GRIP, AttachmentType.LASER, AttachmentType.SCOPE};
        for (ResourceLocation id : GunCompat.allGuns()) {
            var d = TimelessAPI.getCommonGunIndex(id).orElseThrow().getGunData();
            ItemStack bare = GunItemBuilder.create().setId(id).setAmmoCount(1).setAmmoInBarrel(true).setFireMode(d.getFireModeSet().contains(FireMode.AUTO) ? FireMode.AUTO : FireMode.SEMI).build(level.registryAccess());
            Stat base = stat(bare, d);
            Map<AttachmentType, List<String>> fit = new LinkedHashMap<>();
            for (var e : all.entrySet()) for (String a : e.getValue()) if (put(bare.copy(), a)) fit.computeIfAbsent(e.getKey(), t -> new ArrayList<>()).add(a);
            out(f("槍\t%s\t%s\t%s\t%s", id, GunCompat.gun(id).type(), base.key(), fit.entrySet().stream().map(e -> e.getKey().getSerializedName() + "=" + e.getValue().size()).toList()));
            record Kit(List<String> ids, Stat s) {}
            Map<String, Kit> tries = new LinkedHashMap<>();
            List<String> mags = new ArrayList<>(fit.getOrDefault(AttachmentType.EXTENDED_MAG, List.of()));
            mags.add(null);
            for (String mag : mags) {
                ItemStack s = bare.copy();
                List<String> ids = new ArrayList<>();
                if (mag != null) { put(s, mag); ids.add(mag); }
                List<String> booms = new ArrayList<>();
                for (AttachmentType t : rest) { // 其他部位各選理論最高的；會爆炸的另外列
                    String best = null; double top = stat(s, d).score() * 1.000001; boolean was = stat(s, d).boom;
                    for (String a : fit.getOrDefault(t, List.of())) {
                        ItemStack c = s.copy(); put(c, a); Stat q = stat(c, d);
                        if (q.boom && !was) { booms.add(a); continue; }
                        if (q.score() > top) { top = q.score(); best = a; }
                    }
                    if (best != null) { put(s, best); ids.add(best); }
                }
                Stat q = stat(s, d);
                if (!ids.isEmpty()) tries.putIfAbsent(q.key(), new Kit(List.copyOf(ids), q));
                for (String a : booms) {
                    ItemStack c = bare.copy(); LinkedHashSet<String> own = new LinkedHashSet<>();
                    AttachmentType t = TimelessAPI.getCommonAttachmentIndex(ResourceLocation.parse(a)).orElseThrow().getType();
                    for (String o : ids) if (TimelessAPI.getCommonAttachmentIndex(ResourceLocation.parse(o)).orElseThrow().getType() != t) { put(c, o); own.add(o); }
                    put(c, a); own.add(a);
                    Stat z = stat(c, d);
                    tries.putIfAbsent(z.key(), new Kit(List.copyOf(own), z));
                }
            }
            List<Kit> sorted = new ArrayList<>(tries.values());
            sorted.sort(Comparator.comparingDouble((Kit k) -> -k.s.score()));
            int plain = 0;
            for (Kit k : sorted) {
                if (!k.s.boom && ++plain > 5) continue;
                out(f("配\t%s\t%s\t%s\t%.3f", id, String.join(",", k.ids), k.s.key(), k.s.score() / base.score()));
            }
        }
    }
}
