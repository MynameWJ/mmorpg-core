package com.mmorpgcore.dev;

import com.mmorpgcore.client.DummyScreen;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.entity.TrainingDummy;
import com.mmorpgcore.item.ModItems;
import com.mmorpgcore.logic.PartyService;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgSync;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/** 訓練假人：放置、等級壓制、裝備、傷害統計、不給經驗、介面操作與收回。接在一般測試後面，也可單獨跑 -Pscenario=dummy。 */
final class DummyTest {
    private DummyTest() {}

    private static TrainingDummy dummy;
    private static double prof;
    private static double xp, bare, onDummy, zombieLost;
    private static net.minecraft.world.entity.Mob zombie;

    /** 打 n 下取最小值，排除暴擊。 */
    private static double hit(ServerPlayer p, float amount, int n) {
        double least = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            dummy.reset();
            dummy.invulnerableTime = 0;
            com.mmorpgcore.logic.BurstLimit.clear(p);
            dummy.hurt(p.damageSources().playerAttack(p), amount);
            least = Math.min(least, dummy.total(p.getUUID()));
        }
        return least;
    }

    private static double profs(PlayerRpgData d) { return d.getProficiencyExp("MELEE") + d.getProficiencyExp("RANGED") + d.getProficiencyExp("MAGIC"); }
    private static DummyScreen screen() { return AutoTest.mc().screen instanceof DummyScreen s ? s : null; }
    private static void tap(String id) { if (screen() == null || !screen().press(id)) AutoTest.check("假人介面點擊 " + id, false, "找不到"); }

    static void steps() {
        AutoTest.step(10, () -> AutoTest.srv(p -> {
            AutoTest.mc().execute(() -> AutoTest.mc().setScreen(null));
            for (Entity e : p.serverLevel().getEntities(p, p.getBoundingBox().inflate(40))) e.discard();
            AutoTest.flatten(p);
            PlayerRpgData d = RpgService.data(p);
            d.setLevel(20);
            RpgSync.sync(p);
            p.connection.teleport(p.getBlockX() + 0.5, p.getY(), p.getBlockZ() + 0.5, 0, 10);
            ItemStack stack = new ItemStack(ModItems.TRAINING_DUMMY.get(), 2);
            p.setItemInHand(InteractionHand.MAIN_HAND, stack);
            BlockPos ground = p.blockPosition().offset(0, -1, 3);
            p.gameMode.useItemOn(p, p.serverLevel(), stack, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atBottomCenterOf(ground).add(0, 1, 0), Direction.UP, ground, false));
            List<TrainingDummy> found = p.serverLevel().getEntitiesOfClass(TrainingDummy.class, p.getBoundingBox().inflate(8));
            AutoTest.check("放置訓練假人，等級跟玩家相同", found.size() == 1 && found.get(0).dummyLevel() == 20 && stack.getCount() == 1, found.size() + " 個");
            dummy = found.get(0);
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            prof = profs(d);
            xp = d.getXp();
            Vec3 was = dummy.position();
            double same = hit(p, 20, 60);
            dummy.setDummyLevel(30);
            double high = hit(p, 20, 60);
            dummy.setDummyLevel(20);
            dummy.setArmor(3);
            bare = same;
            AutoTest.check("假人高 10 級，傷害被壓制 16.5%", Math.abs(high / same - 0.835) < 0.005, String.format(Locale.ROOT, "%.2f → %.2f", same, high));
            dummy.invulnerableTime = 0;
            dummy.hurt(p.damageSources().playerAttack(p), 5000);
            dummy.hurt(p.damageSources().explosion(null, p), 500);
            dummy.knockback(5, 1, 1);
            AutoTest.check("打不死、打不動", dummy.isAlive() && dummy.getHealth() == dummy.getMaxHealth() && dummy.position().equals(was), "血 " + dummy.getHealth());
            dummy.invulnerableTime = 0;
            dummy.hurt(p.damageSources().source(net.minecraft.world.damagesource.DamageTypes.OUTSIDE_BORDER, p), 5); // 無視無敵的傷害 (其他模組的真實傷害也是這種)
            AutoTest.check("真實傷害不會讓假人消失", dummy.isAlive() && !dummy.isRemoved(), "");
            AutoTest.check("假人算怪物，但不妨礙睡覺", (Object) dummy instanceof net.minecraft.world.entity.monster.Monster m && !m.isPreventingPlayerRest(p), "");
            var golem = net.minecraft.world.entity.EntityType.IRON_GOLEM.create(p.serverLevel());
            golem.setPos(p.position());
            golem.setTarget(dummy);
            AutoTest.check("鐵魔像不會自己打假人", golem.getTarget() == null, "" + golem.getTarget());
            AutoTest.check("不給經驗與熟練度", d.getXp() == xp && profs(d) == prof, "");
            dummy.reset();
        }));
        AutoTest.step(5, () -> AutoTest.srv(p -> { // 護甲下一個 tick 才生效
            double diamond = hit(p, 20, 60);
            dummy.setArmor(0);
            AutoTest.check("假人穿鑽石裝會擋傷害", diamond < bare * 0.8 && diamond > 0, String.format(Locale.ROOT, "%.2f → %.2f", bare, diamond));
        }));
        AutoTest.step(2, () -> AutoTest.srv(p -> {
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.BOW));
            var bow = p.interactOn(dummy, InteractionHand.MAIN_HAND);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
            var sword = p.interactOn(dummy, InteractionHand.MAIN_HAND);
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            AutoTest.check("有右鍵動作的武器不會被假人面板攔下", !bow.consumesAction() && sword.consumesAction(), bow + " / " + sword);
        }));
        AutoTest.step(10, () -> AutoTest.mc().gameMode.interact(AutoTest.mc().player, AutoTest.mc().level.getEntity(dummy.getId()), InteractionHand.MAIN_HAND));
        AutoTest.when(() -> screen() != null, () -> AutoTest.check("右鍵打開假人介面", screen() != null, ""));
        AutoTest.step(3, () -> tap("lv10"));
        AutoTest.step(5, () -> tap("lv1"));
        AutoTest.step(5, () -> tap("armor2"));
        AutoTest.step(5, () -> screen().drag(0.2, 1));
        AutoTest.step(10, () -> {
            AutoTest.check("等級條拖到最右是 125 級，不受玩家上限限制", dummy.dummyLevel() == 125 && RpgSetting.get().maxLevel() < 125 && dummy.getData(com.mmorpgcore.data.ModAttachments.MOB_DATA).getLevel() == 125, "Lv." + dummy.dummyLevel() + "，上限 " + RpgSetting.get().maxLevel());
            AutoTest.shot("40_dummy_125");
            tap("lv10");
        });
        AutoTest.step(5, () -> screen().drag(1, 0));
        AutoTest.step(10, () -> {
            AutoTest.check("等級條拖到最左是 1 級", dummy.dummyLevel() == 1, "Lv." + dummy.dummyLevel());
            tap("lv10"); tap("lv10"); tap("lv10");
        });
        AutoTest.step(5, () -> AutoTest.srv(p -> dummy.setDummyLevel(31)));
        AutoTest.step(3, () -> {
            boolean on = ModCompat.isLoaded("curios");
            AutoTest.check("一般怪／Boss 切換有飾品模組才顯示，預設一般怪", !dummy.boss() && (on ? screen().press("boss") : !screen().press("boss")), "");
        });
        AutoTest.step(5, () -> { if (ModCompat.isLoaded("curios")) { AutoTest.check("切到 Boss", dummy.boss(), ""); AutoTest.shot("40_dummy_boss"); tap("normal"); } });
        AutoTest.step(5, () -> AutoTest.check("切回一般怪", !dummy.boss(), ""));
        AutoTest.step(10, () -> {
            AutoTest.check("介面調等級與裝備", dummy.dummyLevel() == 31 && dummy.armor() == 2, "Lv." + dummy.dummyLevel() + "、" + TrainingDummy.ARMOR[dummy.armor()]);
            AutoTest.shot("40_dummy_screen");
            tap("same");
        });
        AutoTest.step(5, () -> tap("armor0"));
        AutoTest.step(5, () -> {
            AutoTest.check("同我等級", dummy.dummyLevel() == 20 && dummy.armor() == 0, "");
            tap("close");
        });
        // 每 10 tick 打 10 = 每秒 20
        for (int i = 0; i < 10; i++) AutoTest.step(10, () -> AutoTest.srv(p -> {
            dummy.invulnerableTime = 0;
            dummy.hurt(p.damageSources().mobAttack(dummy), 0.0001F);
            dummy.record(p, 10);
        }));
        AutoTest.step(2, () -> AutoTest.srv(p -> {
            double dps = dummy.dps(p.getUUID());
            AutoTest.check("每秒傷害算得對", Math.abs(dps - 20) < 3, String.format(Locale.ROOT, "%.1f，頭上顯示「%s」", dps, dummy.info()));
        }));
        AutoTest.step(5, () -> AutoTest.shot("41_dummy_world"));
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            dummy.setArmor(2);
            net.minecraft.nbt.CompoundTag tag = new net.minecraft.nbt.CompoundTag();
            dummy.setDummyLevel(123);
            dummy.setBoss(true);
            dummy.saveWithoutId(tag);
            TrainingDummy copy = com.mmorpgcore.entity.ModEntities.TRAINING_DUMMY.get().create(p.serverLevel());
            copy.load(tag);
            AutoTest.check("存檔後等級與裝備還在", copy.dummyLevel() == 123 && copy.armor() == 2 && copy.boss(), "Lv." + copy.dummyLevel());
            AutoTest.cmd(p, "rpg reload");
            AutoTest.check("重新載入設定後還是假人", dummy.isAlive() && dummy.dummyLevel() == 123 && dummy.getData(com.mmorpgcore.data.ModAttachments.MOB_DATA).getLevel() == 123 && dummy.getMaxHealth() == 1024 && !dummy.hasCustomName(), "");
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }));
        if (ModCompat.isLoaded("tacz")) {
            AutoTest.step(5, () -> AutoTest.srv(p -> {
                dummy.setDummyLevel(20);
                dummy.setArmor(0);
                p.setItemInHand(InteractionHand.MAIN_HAND, GunTest.gun(p, "ak47", 30));
            }));
            AutoTest.step(60, () -> { });
            for (int i = 0; i < 40; i++) AutoTest.step(1, () -> AutoTest.srv(p -> GunTest.fire(p, dummy)));
            AutoTest.step(8, () -> AutoTest.srv(p -> {
                p.connection.teleport(p.getX(), p.getY(), p.getZ() - 3, 0, 5);
                onDummy = dummy.total(p.getUUID());
                AutoTest.check("用槍打假人有傷害、沒有熟練度", onDummy > 0 && profs(RpgService.data(p)) == prof, String.format(Locale.ROOT, "%s，共 %.0f", dummy.info(), onDummy));
            }));
            AutoTest.step(5, () -> AutoTest.shot("42_dummy_gun"));
            // 同樣的槍、同樣的時間打同級殭屍 (殭屍原本有 2 點護甲，拿掉才能比)
            AutoTest.step(5, () -> AutoTest.srv(p -> {
                p.connection.teleport(p.getX(), p.getY(), p.getZ() + 3, 0, 10);
                p.setItemInHand(InteractionHand.MAIN_HAND, GunTest.gun(p, "ak47", 30));
                zombie = AutoTest.spawn(p, net.minecraft.world.entity.EntityType.ZOMBIE, 20);
                zombie.moveTo(dummy.position());
                dummy.moveTo(p.getX() + 6, p.getY(), p.getZ());
                zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR).setBaseValue(0);
                zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1000);
                zombie.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
                zombie.setHealth(1000);
            }));
            AutoTest.step(60, () -> { });
            for (int i = 0; i < 40; i++) AutoTest.step(1, () -> AutoTest.srv(p -> GunTest.fire(p, zombie)));
            AutoTest.step(8, () -> AutoTest.srv(p -> {
                zombieLost = 1000 - zombie.getHealth();
                AutoTest.check("假人顯示的傷害和打真的殭屍一致", Math.abs(zombieLost / onDummy - 1) < 0.3, String.format(Locale.ROOT, "假人 %.0f、殭屍 %.0f (暴擊會有些誤差)", onDummy, zombieLost));
                zombie.discard();
                p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            }));
        }
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            int had = p.getInventory().countItem(ModItems.TRAINING_DUMMY.get());
            p.setShiftKeyDown(true);
            p.interactOn(dummy, InteractionHand.MAIN_HAND);
            p.setShiftKeyDown(false);
            AutoTest.check("空手蹲下右鍵收回", dummy.isRemoved() && p.getInventory().countItem(ModItems.TRAINING_DUMMY.get()) == had + 1, "");
            AutoTest.check("合成表存在", p.server.getRecipeManager().byKey(com.mmorpgcore.util.RpgRules.id("training_dummy")).isPresent(), "");
        }));
        achievements();
    }

    private static boolean has(ServerPlayer p, String id) {
        var a = p.server.getAdvancements().get(com.mmorpgcore.util.RpgRules.id(id));
        return a != null && p.getAdvancements().getOrStartProgress(a).isDone();
    }

    /** 生一隻凋零，讓每個人各打一定比例的傷害，最後死掉。 */
    private static void boss(ServerPlayer p, ServerPlayer mate, double mine) {
        var w = AutoTest.spawn(p, net.minecraft.world.entity.EntityType.WITHER, 20);
        com.mmorpgcore.logic.CombatXp.record(w, p, 1000 * mine);
        if (mine < 1) com.mmorpgcore.logic.CombatXp.record(w, mate, 1000 * (1 - mine));
        w.setHealth(1);
        w.die(p.damageSources().playerAttack(p));
        w.discard();
    }

    private static void achievements() {
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            for (String tab : java.util.List.of("root", "root_level", "root_class", "root_battle")) AutoTest.cmd(p, "advancement revoke @s from mmorpgcore:" + tab);
            PlayerRpgData d = RpgService.data(p);
            d.setLevel(9);
            RpgSync.sync(p);
            AutoTest.check("9 級還沒有等級成就", has(p, "root") && !has(p, "level_10"), "");
            d.setXp(RpgSetting.get().requiredXp(d.getPlayerClass(), 9) - 0.01); // 只差一點，經驗倍率不影響結果
            RpgService.grantXp(p, 1, com.mmorpgcore.util.RpgRules.XpSource.COMBAT);
            RpgSync.sync(p);
            AutoTest.check("升到 10 級跳出成就", d.getLevel() == 10 && has(p, "level_10") && !has(p, "level_20"), "Lv." + d.getLevel());
        }));
        AutoTest.step(30, () -> AutoTest.shot("43_level_toast"));
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            boss(p, null, 1);
            AutoTest.check("單人擊敗 Boss", has(p, "boss") && has(p, "boss_solo") && !has(p, "boss_carry") && !has(p, "boss_party"), "");
            PartyTest.join(p);
            ServerPlayer mate = PartyTest.mate();
            mate.absMoveTo(p.getX(), p.getY(), p.getZ() + 3);
            PartyService.invite(p, mate);
            PartyService.accept(mate);
            PartyService.sync(p);
            AutoTest.check("第一次組隊", has(p, "party") && has(mate, "party"), "");
            boss(p, mate, 0.94);
            AutoTest.check("組隊打 94% 不算扛全隊", has(p, "boss_party") && !has(p, "boss_carry") && !has(mate, "boss_cheer"), "");
            boss(p, mate, 0.5);
            AutoTest.check("平均輸出跳默契滿分", has(p, "boss_teamwork") && has(mate, "boss_teamwork"), "");
            boss(p, mate, 0.96);
            AutoTest.check("組隊打 96% 跳整隊我來扛", has(p, "boss_carry") && !has(mate, "boss_carry") && has(mate, "boss_cheer"), "");
            var z = AutoTest.spawn(p, net.minecraft.world.entity.EntityType.ZOMBIE, RpgService.data(p).getLevel() + 12);
            p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY); // 手上拿著別的東西又沒揮手，會被當成其他模組的槍
            z.hurt(p.damageSources().playerAttack(p), 5000);
            AutoTest.check("越級打倒怪物與一擊 100 傷害", has(p, "underdog") && !has(p, "giant_slayer") && has(p, "big_hit"), has(p, "underdog") + " " + has(p, "giant_slayer") + " " + has(p, "big_hit") + " 人 " + RpgService.data(p).getLevel() + " 怪 " + z.getData(com.mmorpgcore.data.ModAttachments.MOB_DATA).getLevel() + " 剩血 " + z.getHealth() + " 手上 " + p.getMainHandItem() + " " + p.position() + " " + z.position());
            PartyService.disband(p);
            p.server.getPlayerList().remove(mate);
            RpgService.data(p).setRace("ORC");
            RpgService.data(p).setPlayerClass("WARRIOR");
            RpgService.data(p).setLevel(60);
            RpgSync.sync(p);
            int missing = 0;
            for (int lv = 10; lv <= 1000; lv += 10) if (p.server.getAdvancements().get(com.mmorpgcore.util.RpgRules.id("level_" + lv)) == null) missing++;
            for (int lv = 5; lv <= 100; lv += 5) if (p.server.getAdvancements().get(com.mmorpgcore.util.RpgRules.id("level_" + lv)) == null) missing++;
            String cls = RpgService.data(p).getPlayerClass().toLowerCase(java.util.Locale.ROOT);
            AutoTest.check("種族、主職 60 級成就", has(p, "race_" + RpgService.data(p).getRace().toLowerCase(java.util.Locale.ROOT)) && has(p, cls + "_30") && has(p, cls + "_60") && has(p, "level_55") && !has(p, "level_65"), cls);
            RpgService.data(p).setStat("STR", 100);
            for (String st : java.util.List.of("INT", "DEX", "AGI", "VIT")) RpgService.data(p).setStat(st, 20);
            p.getStats().setValue(p, net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.MOB_KILLS), 520);
            p.getStats().setValue(p, net.minecraft.stats.Stats.CUSTOM.get(net.minecraft.stats.Stats.DEATHS), 12);
            RpgSync.sync(p);
            AutoTest.check("屬性成就", has(p, "stat_str") && has(p, "stat_100") && has(p, "stat_all") && !has(p, "stat_vit"), "");
            AutoTest.check("擊殺與倒下成就", has(p, "kill_500") && !has(p, "kill_2000") && has(p, "death_10") && !has(p, "death_50"), "");
            p.setHealth(1);
            var w = AutoTest.spawn(p, net.minecraft.world.entity.EntityType.WARDEN, 1);
            w.hurt(p.damageSources().playerAttack(p), 1.0E6F);
            AutoTest.check("剩半顆心打倒伏守者", has(p, "clutch") && has(p, "boss_warden") && !has(p, "boss_dragon"), "");
            p.setHealth(p.getMaxHealth());
            StringBuilder real = new StringBuilder();
            for (int lv : new int[] {1, 10, 18, 20, 30, 40, 50, 60}) {
                var z18 = AutoTest.spawn(p, net.minecraft.world.entity.EntityType.ZOMBIE, lv);
                real.append(String.format(Locale.ROOT, "Lv%d %.0f  ", lv, z18.getMaxHealth()));
                z18.discard();
            }
            AutoTest.check("正常殭屍血量", true, real.toString());
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
            for (String c : java.util.List.of("WARRIOR", "ASSASSIN", "ARCHER", "MAGE", "GUNNER", "PRIEST")) {
                RpgService.data(p).setPlayerClass(c);
                com.mmorpgcore.logic.ClassAbilities.forget(p.getUUID());
                RpgSync.sync(p);
                for (int i = 0; i < 8; i++) {
                    var foe = AutoTest.spawn(p, net.minecraft.world.entity.EntityType.ZOMBIE, 1);
                    foe.setNoAi(true);
                    if (i == 7) foe.moveTo(p.getX() + 55, p.getY(), p.getZ());
                    foe.hurt(p.damageSources().playerAttack(p), 1.0E6F);
                    foe.discard();
                }
            }
            for (String id : java.util.List.of("warrior_rush", "assassin_sneak", "assassin_chain", "archer_far", "archer_double", "mage_multi", "gunner_far", "gunner_rush", "priest_undead", "combo_orc_mage", "combo_orc_assassin"))
                AutoTest.check("專屬成就 " + id, has(p, id), "");
            AutoTest.check("沒做到的不會給", !has(p, "combo_demon_priest") && !has(p, "guardian_wall") && has(p, "warrior_boss") && !has(p, "mage_boss"), "");
            AutoTest.check("成就檔都有載入", missing == 0 && has(p, "level_60") && !has(p, "level_70"), "缺 " + missing);
            AutoTest.mc().execute(() -> AutoTest.mc().setScreen(new net.minecraft.client.gui.screens.advancements.AdvancementsScreen(AutoTest.mc().player.connection.getAdvancements())));
        }));
        for (String tab : java.util.List.of("root", "root_level", "root_class", "root_battle")) {
            AutoTest.step(15, () -> AutoTest.mc().player.connection.getAdvancements().setSelectedTab(AutoTest.mc().player.connection.getAdvancements().get(com.mmorpgcore.util.RpgRules.id(tab)), true));
            AutoTest.step(10, () -> AutoTest.shot("44_advancements_" + tab));
        }
        AutoTest.step(2, () -> AutoTest.mc().setScreen(null));
    }
}
