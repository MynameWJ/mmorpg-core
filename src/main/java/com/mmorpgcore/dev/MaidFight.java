package com.mmorpgcore.dev;

import com.github.tartaricacid.touhoulittlemaid.entity.ai.brain.MaidSchedule;
import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.github.tartaricacid.touhoulittlemaid.entity.task.TaskManager;
import com.github.tartaricacid.touhoulittlemaid.init.InitItems;
import com.mmorpgcore.compat.MaidCompat;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.logic.MaidService;
import com.mmorpgcore.logic.MobScaling;
import com.mmorpgcore.logic.RpgService;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** 女僕開著 AI 自己找怪、走位、攻擊；怪物也會還手。測試程式只負責生怪與記錄。 */
final class MaidFight {
    private MaidFight() {}

    private static EntityMaid maid;
    private static final List<Mob> foes = new ArrayList<>();
    private static Vec3 last;
    private static double walked, near, far, low, xp;
    private static int begin, end, gained;

    static void steps() {
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            AutoTest.cmd(p, "gamerule doMobSpawning false");
            AutoTest.cmd(p, "gamerule doDaylightCycle false");
            AutoTest.cmd(p, "time set 18000");
            AutoTest.cmd(p, "effect give @s night_vision infinite");
            RpgService.setLevel(p, 20);
            p.setInvulnerable(true); // 玩家只在旁邊看，怪物不會找玩家
            for (Mob m : p.serverLevel().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(80))) m.discard();
        }));
        boolean study = Boolean.getBoolean("mmorpgcore.maidstudy");
        for (boolean rpg : study ? new boolean[] {true, false} : new boolean[] {true}) {
            AutoTest.step(1, () -> AutoTest.srv(p -> { // 對照組：關掉女僕等級與怪物等級
                AutoTest.cmd(p, "rpg admin set setting maid enabled " + rpg);
                AutoTest.cmd(p, "rpg admin set mob general enabled " + rpg);
                AutoTest.cmd(p, "tick rate 80"); // 槍械以真實時間計算射速，只有槍械維持原速
            }));
            for (String[] w : new String[][] {{"劍", "attack"}, {"弓", "ranged_attack"}, {"彈幕", "danmaku_attack"}, {"AK47", "gun_attack"}}) {
                if (w[0].equals("AK47")) AutoTest.step(1, () -> AutoTest.srv(p -> AutoTest.cmd(p, "tick rate 20")));
                for (int lv : new int[] {1, 20, 60}) {
                    for (int n : new int[] {1, 3}) {
                        for (int k = 0; k < (study && !w[0].equals("AK47") ? 3 : 1); k++) fight(w[0], w[1], lv, n, rpg);
                    }
                }
            }
        }
        AutoTest.step(1, () -> AutoTest.srv(p -> {
            AutoTest.cmd(p, "rpg admin default setting maid enabled");
            AutoTest.cmd(p, "rpg admin default mob general enabled");
        }));
        AutoTest.step(5, AutoTest::finish);
    }

    private static void fight(String name, String task, int lv, int n, boolean rpg) {
        String title = "女僕自己戰鬥 Lv." + lv + " " + name + " 打 " + n + " 隻" + (rpg ? "" : " [關掉 RPG]");
        AutoTest.step(10, () -> AutoTest.srv(p -> {
            begin = end = -1;
            AutoTest.flatten(p);
            p.connection.teleport(p.getX(), p.getY(), p.getZ(), 0, 25);
            maid = new EntityMaid(p.serverLevel());
            maid.moveTo(p.getX() + 1, p.getY(), p.getZ() + 2, 0, 0);
            maid.tame(p);
            p.serverLevel().addFreshEntity(maid);
            maid.setSchedule(MaidSchedule.ALL);
            MaidService.setLevel(maid, lv);
            Item[] gear = lv == 1 ? new Item[] {Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS, Items.STONE_SWORD}
                    : lv == 20 ? new Item[] {Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS, Items.IRON_SWORD}
                    : new Item[] {Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS, Items.DIAMOND_SWORD};
            EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
            for (int i = 0; i < 4; i++) maid.setItemSlot(slots[i], new ItemStack(gear[i]));
            switch (task) {
                case "attack" -> maid.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(gear[4]));
                case "ranged_attack" -> {
                    maid.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
                    MaidCompat.give(maid, new ItemStack(Items.ARROW, 64));
                }
                case "danmaku_attack" -> maid.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(InitItems.HAKUREI_GOHEI.get()));
                default -> {
                    GunTest.hold(maid, GunTest.gun(p, "ak47", 30));
                    MaidCompat.give(maid, GunTest.ammo("ak47", 60));
                    MaidCompat.give(maid, GunTest.ammo("ak47", 60));
                }
            }
            maid.setTask(TaskManager.findTask(ResourceLocation.fromNamespaceAndPath("touhou_little_maid", task)).orElseThrow());
        }));
        AutoTest.step(40, () -> AutoTest.srv(p -> {
            foes.clear();
            maid.setHealth(maid.getMaxHealth());
            for (int i = 0; i < n; i++) {
                Mob m = EntityType.ZOMBIE.create(p.serverLevel());
                m.moveTo(p.getX() + (i + 1) / 2 * (i % 2 == 0 ? 5 : -5), p.getY(), p.getZ() + 12, 180, 0);
                p.serverLevel().addFreshEntity(m);
                if (rpg) {
                    m.getData(ModAttachments.MOB_DATA).setLevel(lv);
                    m.getData(ModAttachments.MOB_DATA).setBody(0);
                    MobScaling.apply(m, lv, ConfigManager.mob());
                }
                m.setHealth(m.getMaxHealth());
                m.setTarget(maid); // 怪物主動衝向女僕；女僕要怎麼打完全由她自己的 AI 決定
                foes.add(m);
            }
            last = maid.position();
            walked = far = 0;
            near = low = 1e9;
            xp = total();
            gained = 0;
            begin = p.server.getTickCount();
            arrows = arrows();
            first = -1;
            full = foes.stream().mapToDouble(Mob::getMaxHealth).sum();
        }));
        AutoTest.await(() -> {
            AutoTest.srv(p -> {
                if (maid.isAlive()) {
                    walked += maid.position().subtract(last).horizontalDistance();
                    last = maid.position();
                    low = Math.min(low, maid.getHealth());
                    double d = foes.stream().filter(LivingEntity::isAlive).mapToDouble(m -> m.distanceTo(maid)).min().orElse(-1);
                    if (d >= 0) {
                        near = Math.min(near, d);
                        far = Math.max(far, d);
                    }
                    for (Mob m : foes) if (m.isAlive() && m.getTarget() == null) m.setTarget(maid);
                } else {
                    low = 0;
                }
                if (first < 0 && foes.stream().mapToDouble(Mob::getHealth).sum() < full) first = p.server.getTickCount();
                if (total() > xp) { // 每次得到經驗 = 她自己擊殺一隻
                    gained++;
                    xp = total();
                }
                if (!maid.isAlive() || foes.stream().noneMatch(LivingEntity::isAlive)) end = p.server.getTickCount();
            });
            return end >= 0;
        }, name.equals("AK47") ? 900 : 400, () -> AutoTest.srv(p -> {
            long dead = foes.stream().filter(m -> !m.isAlive()).count();
            AutoTest.check(title, dead == n && maid.isAlive() && walked > 1 && (lv == 60 || !rpg || gained == n),
                    String.format(Locale.ROOT, "擊倒 %d/" + n + "%s、%.1f 秒、走了 %.0f 格、離怪 %.1f~%.1f 格、血量最低 %.0f/%.0f%s、造成 %.0f/%.0f、首次命中 %.1f 秒、用箭 %d", dead,
                            lv == 60 ? "" : " (得到經驗 " + gained + " 次)", ((end < 0 ? p.server.getTickCount() : end) - begin) / 20.0, walked, near, far, low,
                            maid.getMaxHealth(), maid.isAlive() ? "" : "，女僕倒下",
                            full - foes.stream().mapToDouble(m -> Math.max(0, m.getHealth())).sum(), full, first < 0 ? -1 : (first - begin) / 20.0, arrows - arrows()));
            foes.forEach(Mob::discard);
            maid.discard();
            for (var e : p.serverLevel().getEntitiesOfClass(net.minecraft.world.entity.Entity.class, p.getBoundingBox().inflate(40))) {
                if (!(e instanceof ServerPlayer)) e.discard();
            }
        }));
    }

    private static int arrows, first;
    private static double full;

    private static int arrows() {
        int n = 0;
        for (int i = 0; i < maid.getAvailableInv(false).getSlots(); i++) {
            ItemStack st = maid.getAvailableInv(false).getStackInSlot(i);
            if (st.is(Items.ARROW)) n += st.getCount();
        }
        return n;
    }

    private static double total() { return MaidService.data(maid) == null ? 0 : MaidService.data(maid).getLevel() * 1e9 + MaidService.data(maid).getXp(); }
}
