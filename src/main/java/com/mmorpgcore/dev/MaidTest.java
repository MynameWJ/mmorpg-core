package com.mmorpgcore.dev;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import com.github.tartaricacid.touhoulittlemaid.item.ItemFilm;
import com.mmorpgcore.compat.GunCompat;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.MaidRpgData;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.logic.MaidService;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgRules.XpSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

/** 用真的車萬女僕測試 (只在有安裝時載入)。 */
final class MaidTest {
    private MaidTest() {}

    private static EntityMaid maid;
    private static double mark;
    private static int shots;

    private static EntityMaid spawn(ServerPlayer p, double dz) {
        EntityMaid m = new EntityMaid(p.serverLevel());
        m.moveTo(p.getX(), p.getY(), p.getZ() + dz, 180, 0);
        m.tame(p);
        m.setNoAi(true);
        p.serverLevel().addFreshEntity(m);
        return m;
    }

    private static MaidRpgData data() { return MaidService.data(maid); }
    private static boolean near(double a, double b) { return Math.abs(a - b) < Math.max(0.02, Math.abs(b) * 0.005); }

    /** 打多次取最小值，排除 Apothic 的隨機暴擊。 */
    private static double least(java.util.function.DoubleSupplier once) {
        double min = Double.MAX_VALUE;
        for (int i = 0; i < 30; i++) min = Math.min(min, once.getAsDouble());
        return min;
    }

    private static double hit(Mob target, float amount) { return least(() -> hitOnce(target, amount)); }

    private static double hurtMaid(Mob by, float amount) { return least(() -> hurtOnce(by, amount)); }

    private static double hitOnce(Mob target, float amount) {
        target.setHealth(target.getMaxHealth());
        target.invulnerableTime = 0;
        target.hurt(target.damageSources().mobAttack(maid), amount);
        return target.getMaxHealth() - target.getHealth();
    }

    static void steps() {
        AutoTest.step(5, () -> AutoTest.srv(MaidTest::basics));
        AutoTest.step(2, () -> AutoTest.srv(p -> { // 真的吃下去
            maid.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 2));
            mark = data().getXp();
            maid.startUsingItem(InteractionHand.MAIN_HAND);
        }));
        AutoTest.step(45, () -> AutoTest.srv(p -> {
            double got = data().getXp() - mark;
            AutoTest.check("女僕吃麵包得到經驗", got > 0 && near(got, RpgSetting.get().foodXp(5, 6) * data().multiplier(XpSource.FOOD)),
                    String.format(Locale.ROOT, "+%.2f (資質 x%.2f)", got, data().multiplier(XpSource.FOOD)));
            mark = data().getXp();
            maid.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BREAD, 2));
            maid.startUsingItem(InteractionHand.MAIN_HAND);
        }));
        AutoTest.step(45, () -> AutoTest.srv(p -> {
            AutoTest.check("女僕重複吃同一種沒有經驗", data().getXp() == mark && maid.getMainHandItem().getCount() == 1,
                    "剩 " + maid.getMainHandItem().getCount() + " 個");
            growth(p);
        }));
        // 準心對著女僕，檢查顯示
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            p.getInventory().clearContent();
            maid.moveTo(p.getX(), p.getY(), p.getZ() + 2.2, 180, 0);
            p.connection.teleport(p.getX(), p.getY(), p.getZ(), 0, 25);
        }));
        AutoTest.step(20, () -> {
            boolean synced = AutoTest.mc().crosshairPickEntity instanceof EntityMaid m
                    && m.getData(ModAttachments.MAID_DATA).getLevel() == data().getLevel();
            AutoTest.check("客戶端看得到女僕等級", synced, String.valueOf(AutoTest.mc().crosshairPickEntity));
            AutoTest.shot("13_maid_hud");
        });
        if (ModCompat.gunInstalled()) gunSteps();
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            for (EntityMaid m : p.serverLevel().getEntitiesOfClass(EntityMaid.class, p.getBoundingBox().inflate(40))) m.discard();
        }));
    }

    private static void basics(ServerPlayer p) {
        for (Mob m : p.serverLevel().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(60))) m.discard();
        AutoTest.flatten(p);
        RpgSetting s = RpgSetting.get();
        List<Double> seen = new ArrayList<>();
        boolean range = true;
        for (int i = 0; i < 20; i++) {
            EntityMaid m = spawn(p, 6);
            MaidRpgData d = MaidService.data(m);
            for (XpSource src : XpSource.values()) {
                range &= d.multiplier(src) >= 0.5 && d.multiplier(src) <= 0.8;
                seen.add(d.multiplier(src));
            }
            m.discard();
        }
        AutoTest.check("每隻女僕的資質各自骰", range && seen.stream().distinct().count() > 70,
                String.format(Locale.ROOT, "%.2f~%.2f", seen.stream().min(Double::compare).get(), seen.stream().max(Double::compare).get()));

        maid = spawn(p, 5);
        AutoTest.check("女僕沒有怪物等級", !maid.hasData(ModAttachments.MOB_DATA) && !maid.hasCustomName() && data().getLevel() == 1, "");

        double before = data().getXp();
        Mob z = AutoTest.spawn(p, EntityType.ZOMBIE, 1);
        z.setHealth(0.5F);
        z.hurt(z.damageSources().mobAttack(maid), 10);
        double want = s.combatXp(20, 1, 1) * data().multiplier(XpSource.COMBAT);
        AutoTest.check("女僕擊殺得到經驗", near(data().getXp() - before, want),
                String.format(Locale.ROOT, "+%.2f (預期 %.2f)", data().getXp() - before, want));

        BlockPos pos = p.blockPosition().offset(3, 0, 0);
        double crop = destroy(p, pos, ((CropBlock) Blocks.WHEAT).getStateForAge(7));
        double young = destroy(p, pos, ((CropBlock) Blocks.WHEAT).getStateForAge(3));
        double ore = destroy(p, pos, Blocks.IRON_ORE.defaultBlockState());
        double dirt = destroy(p, pos, Blocks.DIRT.defaultBlockState());
        AutoTest.check("女僕收成與挖礦得到經驗", near(crop, s.farmingXp() * data().multiplier(XpSource.FARMING)) && young == 0
                && near(ore, s.miningXp(false) * data().multiplier(XpSource.MINING)) && dirt == 0,
                String.format(Locale.ROOT, "小麥 %.2f、未成熟 %.0f、鐵礦 %.2f、泥土 %.0f", crop, young, ore, dirt));

        maid.setTask(TaskManager.findTask(ResourceLocation.fromNamespaceAndPath("touhou_little_maid", "feed_animal")).orElseThrow());
        double f0 = data().getXp();
        Cow a = EntityType.COW.create(p.serverLevel()), b = EntityType.COW.create(p.serverLevel());
        a.moveTo(maid.position());
        b.moveTo(maid.position());
        a.spawnChildFromBreeding(p.serverLevel(), b);
        double breed = data().getXp() - f0;
        AutoTest.check("女僕繁殖動物得到經驗", near(breed, s.breedingXp() * data().multiplier(XpSource.FARMING)),
                String.format(Locale.ROOT, "+%.2f", breed));
        for (Cow c : p.serverLevel().getEntitiesOfClass(Cow.class, p.getBoundingBox().inflate(30))) c.discard();
        maid.setTask(TaskManager.getIdleTask());
    }

    private static double destroy(ServerPlayer p, BlockPos pos, BlockState state) {
        p.serverLevel().setBlockAndUpdate(pos.below(), Blocks.FARMLAND.defaultBlockState());
        p.serverLevel().setBlock(pos, state, Block.UPDATE_CLIENTS);
        double x = data().getXp();
        maid.destroyBlock(p.level(), pos, true, maid);
        return data().getXp() - x;
    }

    private static void growth(ServerPlayer p) {
        maid.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        MaidService.setLevel(maid, 1);
        Cow cow = EntityType.COW.create(p.serverLevel());
        cow.moveTo(p.getX(), p.getY(), p.getZ() + 8);
        cow.setNoAi(true);
        p.serverLevel().addFreshEntity(cow);
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        double hp1 = maid.getMaxHealth(), d1 = hit(cow, 10);
        MaidService.addRawXp(maid, 1e9);
        double hp60 = maid.getMaxHealth(), d60 = hit(cow, 10);
        AutoTest.check("女僕升到滿級", data().getLevel() == 60 && near(d60 / d1, 1 + 59 * 0.035) && near(hp60 - hp1, 29.5),
                String.format(Locale.ROOT, "傷害 %.1f → %.1f、血量 %.1f → %.1f", d1, d60, hp1, hp60));
        cow.discard();

        MaidService.setLevel(maid, 1);
        Mob z = AutoTest.spawn(p, EntityType.ZOMBIE, 1);
        double same = hit(z, 5), taken = hurtMaid(z, 3);
        z.getData(ModAttachments.MOB_DATA).setLevel(11);
        double high = hit(z, 5), takenHigh = hurtMaid(z, 3), capped = hurtMaid(z, 500) / maid.getMaxHealth();
        AutoTest.check("女僕也有等級壓制與單擊上限", near(high / same, 0.835) && near(takenHigh / taken, 1.165) && capped < 0.82,
                String.format(Locale.ROOT, "打出 x%.3f、承受 x%.3f、單擊 %.0f%%", high / same, takenHigh / taken, capped * 100));
        z.discard();

        // 指令與收進膠片
        String sel = "rpg admin maid @e[type=touhou_little_maid:maid] ";
        double roll = data().multiplier(XpSource.COMBAT);
        AutoTest.cmd(p, sel + "reroll");
        double rerolled = data().multiplier(XpSource.COMBAT);
        AutoTest.cmd(p, sel + "setlevel 33");
        AutoTest.check("女僕指令", rerolled != roll && data().getLevel() == 33, "Lv." + data().getLevel());
        AutoTest.cmd(p, "rpg admin set setting maid enabled false");
        boolean off = !MaidService.isMaid(maid) && near(maid.getMaxHealth(), hp1);
        AutoTest.cmd(p, "rpg admin default setting maid enabled");
        AutoTest.check("可以關閉女僕等級，重新開啟後等級還在", off && data().getLevel() == 33 && near(maid.getMaxHealth(), hp1 + 16), "" + maid.getMaxHealth());

        ItemStack film = ItemFilm.maidToFilm(maid);
        maid.discard();
        ItemFilm.filmToMaid(film, p.level(), p.blockPosition().offset(0, 0, 5), p);
        List<EntityMaid> back = p.serverLevel().getEntitiesOfClass(EntityMaid.class, new AABB(p.blockPosition()).inflate(12));
        AutoTest.check("收進膠片再放出，等級與資質保留", back.size() == 1 && MaidService.data(back.get(0)).getLevel() == 33
                && MaidService.data(back.get(0)).multiplier(XpSource.COMBAT) == rerolled, back.size() + " 隻" + (back.isEmpty() ? "" : " Lv." + MaidService.data(back.get(0)).getLevel()));
        if (!back.isEmpty()) maid = back.get(0);
        maid.setNoAi(true);
        MaidService.addRawXp(maid, 1200);
    }

    private static double hurtOnce(Mob by, float amount) {
        maid.setHealth(maid.getMaxHealth());
        maid.invulnerableTime = 0;
        maid.hurt(maid.damageSources().mobAttack(by), amount);
        double lost = maid.getMaxHealth() - maid.getHealth();
        maid.setHealth(maid.getMaxHealth());
        return lost;
    }

    /** 女僕拿 AK47 打殭屍：傷害要被平衡，命中會回收彈藥。 */
    private static void gunSteps() {
        for (int level : new int[] {1, 60}) {
            AutoTest.step(5, () -> AutoTest.srv(p -> {
                maid.moveTo(p.getX() + 3, p.getY(), p.getZ(), 0, 0);
                MaidService.setLevel(maid, level);
                for (int i = 0; i < maid.getAvailableInv(false).getSlots(); i++) maid.getAvailableInv(false).setStackInSlot(i, ItemStack.EMPTY);
                GunTest.hold(maid, GunTest.gun(p, "ak47", 30));
                GunTest.target = AutoTest.spawn(p, EntityType.ZOMBIE, level);
                GunTest.startTick = -1;
                shots = 0;
            }));
            AutoTest.step(30, () -> { });
            AutoTest.when(() -> {
                AutoTest.srv(p -> {
                    if (GunTest.fire(maid, GunTest.target)) {
                        if (shots++ == 0) GunTest.startTick = p.tickCount;
                    }
                });
                return !GunTest.target.isAlive();
            }, () -> AutoTest.srv(p -> {
                double sec = (p.tickCount - GunTest.startTick) / 20.0;
                GunCompat.Gun g = GunCompat.gun(ResourceLocation.fromNamespaceAndPath("tacz", "ak47"));
                int ammo = 0;
                for (int i = 0; i < maid.getAvailableInv(false).getSlots(); i++) ammo += maid.getAvailableInv(false).getStackInSlot(i).getCount();
                boolean gained = data().getXp() > 0 || level == 60;
                AutoTest.check("女僕拿 AK47 Lv." + level, !GunTest.target.isAlive() && sec >= 1 && sec < 8 && ammo > 0 && gained,
                        String.format(Locale.ROOT, "%.1f 秒、%d 發、回收 %d 發、每發約 %.2f %s", sec, shots, ammo,
                                g.shot() * RpgSetting.get().gunFactor(level, g) * RpgSetting.get().maidDamage(level), GunTest.lastResult));
                GunTest.target.discard();
            }));
        }
    }
}
