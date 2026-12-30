package com.mmorpgcore.dev;

import com.mmorpgcore.compat.GunCompat;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import com.tacz.guns.api.entity.IGunOperator;
import com.tacz.guns.api.entity.ShootResult;
import com.tacz.guns.api.item.IGun;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import java.util.List;
import java.util.Locale;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** 用真的 TaC Zero 開槍測試 (只在有安裝時載入)。 */
final class GunTest {
    private GunTest() {}

    static Mob target;
    static int startTick, shots, ammoStart;
    static double expStart;
    static String lastResult = "";

    static ItemStack gun(ServerPlayer p, String id, int ammo) {
        ResourceLocation rl = ResourceLocation.fromNamespaceAndPath("tacz", id);
        FireMode mode = List.of("ak47", "m249").contains(id) ? FireMode.AUTO : FireMode.SEMI;
        return GunItemBuilder.create().setId(rl).setAmmoCount(ammo).setAmmoInBarrel(true).setFireMode(mode).build(p.registryAccess());
    }

    static ItemStack ammo(String gun, int n) {
        return AmmoItemBuilder.create().setId(GunCompat.gun(ResourceLocation.fromNamespaceAndPath("tacz", gun)).ammo()).setCount(n).build();
    }

    static void hold(LivingEntity shooter, ItemStack stack) {
        shooter.setItemInHand(InteractionHand.MAIN_HAND, stack);
        IGunOperator.fromLivingEntity(shooter).draw(shooter::getMainHandItem);
    }

    /** 每 tick 嘗試開一槍，需要上膛或換彈時自動處理。 */
    static boolean fire(LivingEntity shooter, LivingEntity at) {
        Vec3 d = at.getBoundingBox().getCenter().subtract(shooter.getEyePosition());
        float yaw = (float) -Math.toDegrees(Math.atan2(d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance()));
        shooter.setYRot(yaw);
        shooter.setXRot(pitch);
        IGunOperator op = IGunOperator.fromLivingEntity(shooter);
        ShootResult r = op.shoot(() -> pitch, () -> yaw);
        lastResult = r.name();
        if (r == ShootResult.NEED_BOLT) op.bolt();
        if (r == ShootResult.NO_AMMO) op.reload();
        return r == ShootResult.SUCCESS;
    }

    static void gunner(ServerPlayer p, int level) {
        AutoTest.set(p, "GUNNER", null, 0);
        PlayerRpgData d = RpgService.data(p);
        d.setRace("NONE");
        d.setLevel(level);
        int pts = 3 * (level - 1);
        d.setStat("DEX", pts / 2);
        d.setStat("AGI", pts * 17 / 100);
        d.setStat("VIT", pts / 3);
        d.addProficiencyExp("RANGED", -d.getProficiencyExp("RANGED"));
        if (level >= 60) d.addProficiencyExp("RANGED", RpgSetting.get().profThreshold(30));
        AttributeUpdater.reapply(p);
    }

    static void steps() {
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            List<ResourceLocation> all = GunCompat.allGuns();
            RpgSetting s = RpgSetting.get();
            double min = 1e9, max = 0;
            for (ResourceLocation id : all) {
                GunCompat.Gun g = GunCompat.gun(id);
                double v = g.dps() * s.gunFactor(1, g) / 9;
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
            AutoTest.check("讀取所有槍械", all.size() > 40 && min >= 0.35 && max <= 3.0,
                    String.format(Locale.ROOT, "%d 把，強度落差 %.2f~%.2f", all.size(), min, max));
        }));
        for (int level : new int[] {1, 60}) {
            for (String id : List.of("ak47", "glock_17", "m870", "ai_awp", "rpg7")) kill(id, level);
        }
        damage("rpg7", false);
        damage("rpg7", true);
    }

    private static void arm(ServerPlayer p, String id, int level) {
        p.getInventory().clearContent();
        p.setInvulnerable(true);
        p.removeAllEffects();
        gunner(p, level);
        GunCompat.Gun g = GunCompat.gun(ResourceLocation.fromNamespaceAndPath("tacz", id));
        int max = ammo(id, 1).getMaxStackSize();
        for (int i = 0; i < 3; i++) p.getInventory().setItem(10 + i, ammo(id, max));
        hold(p, gun(p, id, id.equals("ak47") ? 30 : id.equals("glock_17") ? 17 : id.equals("rpg7") ? 0 : 5));
        ammoStart = count(p, g.ammo());
        shots = 0;
        expStart = RpgService.data(p).getProficiencyExp("RANGED");
    }

    static int count(ServerPlayer p, ResourceLocation ammo) {
        int n = 0;
        for (ItemStack s : p.getInventory().items) {
            if (ItemStack.isSameItemSameComponents(s, AmmoItemBuilder.create().setId(ammo).setCount(1).build())) n += s.getCount();
        }
        return n;
    }

    /** 實際開槍打死同級殭屍要多久。 */
    private static void kill(String id, int level) {
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            AutoTest.flatten(p);
            arm(p, id, level);
            target = AutoTest.spawn(p, EntityType.ZOMBIE, level);
            startTick = -1;
        }));
        AutoTest.step(30, () -> { }); // 等拔槍
        AutoTest.when(() -> {
            AutoTest.srv(p -> {
                if (fire(p, target)) {
                    if (startTick < 0) startTick = p.tickCount;
                    shots++;
                }
            });
            return !target.isAlive();
        }, () -> AutoTest.srv(p -> {
            double sec = (p.tickCount - startTick) / 20.0;
            boolean dead = !target.isAlive();
            double exp = RpgService.data(p).getProficiencyExp("RANGED") - expStart;
            int back = count(p, GunCompat.gun(ResourceLocation.fromNamespaceAndPath("tacz", id)).ammo());
            AutoTest.check("實彈 Lv." + level + " " + id, dead && (sec >= 0.2 || shots == 1) && sec <= 9.5 && exp > 0 && exp < 3 * (sec + 3),
                    String.format(Locale.ROOT, "%.1f 秒、%d 發、剩餘血 %.0f、熟練 +%.1f、備彈 %d → %d %s",
                            sec, shots, target.getHealth(), exp, ammoStart, back, dead ? "" : lastResult));
            target.discard();
        }));
    }

    /** 火箭筒：爆炸傷害也要被平衡，換掉武器也躲不掉。 */
    private static void damage(String id, boolean swap) {
        boolean[] fired = new boolean[1];
        AutoTest.step(20, () -> AutoTest.srv(p -> {
            AutoTest.flatten(p);
            arm(p, id, 1);
            p.getMainHandItem().getItem();
            IGun.getIGunOrNull(p.getMainHandItem()).setCurrentAmmoCount(p.getMainHandItem(), 1);
            target = EntityType.COW.create(p.serverLevel());
            target.moveTo(p.getX(), p.getY(), p.getZ() + 9);
            target.setNoAi(true);
            p.serverLevel().addFreshEntity(target);
            target.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
            target.setHealth(1000);
        }));
        AutoTest.step(40, () -> { });
        AutoTest.when(() -> {
            AutoTest.srv(p -> {
                if (fired[0]) return;
                fired[0] = fire(p, target);
                if (fired[0] && swap) p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            });
            return target.getHealth() < 1000;
        }, () -> { });
        AutoTest.step(15, () -> AutoTest.srv(p -> {
            double lost = 1000 - target.getHealth();
            GunCompat.Gun g = GunCompat.gun(ResourceLocation.fromNamespaceAndPath("tacz", id));
            double expect = g.shot() * RpgSetting.get().gunFactor(1, g) * RpgSetting.get().gunEarly(1) * 1.15;
            AutoTest.check("爆炸傷害有平衡" + (swap ? " (發射後換手)" : ""), lost > 1 && lost <= expect * 1.6,
                    String.format(Locale.ROOT, "原始 %.0f → 實際 %.1f (預期最多約 %.1f) %s", g.shot(), lost, expect, lastResult));
            target.discard();
        }));
    }
}
