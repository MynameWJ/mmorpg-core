package com.mmorpgcore.dev;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.client.AdminScreen;
import com.mmorpgcore.event.RpgEventHandlers;
import com.mmorpgcore.client.RpgStatusScreen;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgMobSetting;
import com.mmorpgcore.logic.MobScaling;
import java.nio.file.Path;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.logic.GearScaling;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import com.mmorpgcore.data.MobLevelData;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.ClassAbilities;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.network.SelectIdentityPayload;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.ModCompat;
import com.mmorpgcore.util.RpgSync;
import com.mojang.logging.LogUtils;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.network.PacketDistributor;

/** 開發用自動測試 (gradlew runClient -Pautotest)。build.gradle 會把這個套件排除在成品 jar 之外。 */
@EventBusSubscriber(modid = MmorpgCore.MODID, value = Dist.CLIENT)
public final class AutoTest {
    private AutoTest() {}

    private record Step(int delay, BooleanSupplier until, Runnable run, int limit) {}

    /** 空白 = 完整測試；maid = 女僕自行戰鬥；host / guest = 區域網路連線。 */
    private static final String SCENARIO = System.getProperty("mmorpgcore.scenario", "");

    private static final boolean ON = Boolean.getBoolean("mmorpgcore.autotest");
    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> OUT = new ArrayList<>();
    private static int placed, phase, at, ticks, idle, drawStart, drawUsed;

    static Minecraft mc() { return Minecraft.getInstance(); }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ON) return;
        Minecraft mc = mc();
        if (SimShow.PANE >= 0 && ++placed == 5) org.lwjgl.glfw.GLFW.glfwSetWindowPos(mc.getWindow().getWindow(), 4 + SimShow.PANE % 2 * 950, 32 + SimShow.PANE / 2 * 510); // 四個視窗排成田字
        if (phase == 0) {
            if (mc.getOverlay() != null) return;
            if (!(mc.screen instanceof TitleScreen)) {
                if (++idle > 60) { mc.setScreen(new TitleScreen()); idle = 0; }
                return;
            }
            phase = 1;
            idle = 0;
            mc.options.pauseOnLostFocus = false;
            if (SCENARIO.equals("guest")) {
                phase = 2;
                LanTest.guest();
                return;
            }
            if (SCENARIO.equals("duomate")) {
                phase = 2;
                PlayDuo.mateClient();
                return;
            }
            if (SCENARIO.equals("squadguest")) {
                phase = 2;
                SquadTest.guest();
                return;
            }
            newWorld();
        } else if (phase == 1) {
            if (mc.player == null || mc.getSingleplayerServer() == null || mc.screen != null || ++idle < 80) return;
            phase = 2;
            switch (SCENARIO) {
                case "host" -> LanTest.host();
                case "duo" -> PlayDuo.host();
                case "show" -> step(5, () -> srv(SimShow::begin));
                case "tryout" -> TryOut.steps();
                case "overview" -> { OverviewTest.alone(); step(10, AutoTest::finish); }
                case "docs" -> { DocShots.steps(); step(10, AutoTest::finish); }
                case "book" -> { HandbookTest.steps(); step(10, AutoTest::finish); }
                case "dummy" -> { DummyTest.steps(); step(10, AutoTest::finish); }
                case "maid" -> MaidFight.steps();
                case "classes" -> ClassTest.steps();
                case "bastion" -> BastionTest.steps();
                case "squad" -> SquadTest.host();
                case "party" -> PartyTest.steps();
                default -> script();
            }
        } else if (at < STEPS.size()) {
            Step s = STEPS.get(at);
            if (++ticks < s.delay || !s.until.getAsBoolean() && ticks < s.delay + s.limit) return;
            ticks = 0;
            at++;
            try {
                s.run.run();
            } catch (Throwable t) {
                check("步驟 " + at + " 發生例外", false, t.toString());
                LogUtils.getLogger().error("[RPG測試]", t);
            }
        }
    }

    static void newWorld() {
        LevelSettings ls = new LevelSettings("rpgtest", GameType.SURVIVAL, false, Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
        mc().createWorldOpenFlows().createFreshLevel("rpgtest", ls, new WorldOptions(1L, false, false),
                r -> r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc().screen);
    }

    static void srv(Consumer<ServerPlayer> c) {
        var s = mc().getSingleplayerServer();
        s.executeBlocking(() -> c.accept(s.getPlayerList().getPlayers().get(0)));
    }

    static void check(String n, boolean ok, String info) {
        String l = (ok ? "PASS " : "FAIL ") + n + "  " + info;
        OUT.add(l);
        LogUtils.getLogger().info("[RPG測試] {}", l);
    }

    static void step(int wait, Runnable r) { STEPS.add(new Step(wait, () -> true, r, 0)); }
    static void when(BooleanSupplier u, Runnable r) { STEPS.add(new Step(3, u, r, 200)); }
    static void await(BooleanSupplier u, int limit, Runnable r) { STEPS.add(new Step(1, u, r, limit)); }
    static void shot(String n) { Screenshot.grab(mc().gameDirectory, n + ".png", mc().getMainRenderTarget(), c -> {}); }
    private static PlayerRpgData cd() { return mc().player.getData(ModAttachments.PLAYER_DATA); }
    private static void press(String id) { check("點擊 " + id, mc().screen instanceof RpgStatusScreen r && r.press(id), ""); }

    private static void guiScale(int scale) {
        mc().getWindow().setGuiScale(scale);
        mc().screen.resize(mc(), mc().getWindow().getGuiScaledWidth(), mc().getWindow().getGuiScaledHeight());
    }

    static void set(ServerPlayer p, String cls, String stat, int pts) {
        PlayerRpgData d = RpgService.data(p);
        d.setPlayerClass(cls);
        if (com.mmorpgcore.util.RpgRules.NONE.equals(d.getFocus())) d.setFocus("CHEF");
        d.resetStats();
        if (stat != null) d.setStat(stat, pts);
        AttributeUpdater.reapply(p);
    }

    static void life(ServerPlayer p, String job, int level) {
        PlayerRpgData d = RpgService.data(p);
        d.setFocus(job);
        for (String j : com.mmorpgcore.util.RpgRules.JOBS) d.setLifeXp(j, 0);
        d.setLifeXp(job, RpgSetting.get().jobThreshold(level));
        AttributeUpdater.reapply(p);
    }

    /** 打 n 下取最小值，排除暴擊。 */
    private static float arrowDamage(ServerPlayer p, int n) {
        Cow cow = EntityType.COW.create(p.serverLevel());
        cow.moveTo(p.getX(), p.getY() + 3, p.getZ());
        cow.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        p.serverLevel().addFreshEntity(cow);
        Arrow arrow = new Arrow(p.serverLevel(), p, new ItemStack(Items.ARROW), new ItemStack(Items.BOW));
        float min = Float.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            cow.setHealth(1000);
            cow.invulnerableTime = 0;
            com.mmorpgcore.logic.BurstLimit.clear(p);
            cow.hurt(p.damageSources().arrow(arrow, p), 10);
            min = Math.min(min, 1000 - cow.getHealth());
        }
        cow.discard();
        return min;
    }

    private static int harvest(ServerPlayer p, int n) {
        ServerLevel l = p.serverLevel();
        BlockPos pos = p.blockPosition().offset(2, 0, 0);
        l.setBlockAndUpdate(pos.below(), Blocks.FARMLAND.defaultBlockState());
        int wheat = 0;
        for (int i = 0; i < n; i++) {
            l.setBlockAndUpdate(pos, ((CropBlock) Blocks.WHEAT).getStateForAge(7));
            p.gameMode.destroyBlock(pos);
            for (ItemEntity e : l.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(3))) {
                if (e.getItem().is(Items.WHEAT)) wheat += e.getItem().getCount();
                e.discard();
            }
        }
        return wheat;
    }

    private static void script() {
        boolean magic = ModCompat.isLoaded("irons_spellbooks") || ModCompat.isLoaded("ars_nouveau");
        boolean gun = ModCompat.isLoaded("tacz");
        boolean apothic = ModCompat.isLoaded("apothic_attributes");
        String cls = gun ? "GUNNER" : magic ? "MAGE" : "ARCHER";
        String other = gun ? "MAGE" : "GUNNER"; // 沒開放的主職，兩個都開放時不測
        String stat = magic && !gun ? "INT" : "DEX";
        String otherStat = stat.equals("INT") ? "DEX" : "INT";
        RpgSetting s = RpgSetting.get();
        List<String> ids = s.stats().stream().map(RpgSetting.StatDef::id).toList();
        check("模式偵測", s.magicMode() == magic && s.gunMode() == gun, s.modeName() + " Apothic=" + apothic);
        List<String> special = s.activeClasses().stream().filter(List.of("MAGE", "ARCHER", "GUNNER")::contains).toList();
        check("職業組合", s.activeClasses().size() == 5 + (magic ? 1 : 0) + (gun ? 1 : 0) && special.contains("ARCHER") && special.contains("MAGE") == magic && special.contains("GUNNER") == gun, s.activeClasses().toString());
        check("屬性組合", ids.contains("DEX") && ids.contains("INT") == magic, ids.toString());

        step(5, () -> {
            srv(p -> {
                GameRules r = p.serverLevel().getGameRules();
                r.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, p.server);
                r.getRule(GameRules.RULE_DAYLIGHT).set(false, p.server);
                p.serverLevel().setDayTime(6000);
                cmd(p, "kill @e[type=minecraft:slime]"); // 關掉生怪之前就出現的，會打到測試中的玩家
            });
            shot("01_hud_new");
            mc().setScreen(new RpgStatusScreen());
        });
        step(10, () -> {
            shot("02_create_empty");
            PacketDistributor.sendToServer(new SelectIdentityPayload("ELF", magic && gun ? "XXX" : other, "NONE"));
        });
        step(10, () -> {
            check("伺服器拒絕未開放職業，但種族已選好", !cd().hasIdentity() && "ELF".equals(cd().getRace()) && "NONE".equals(cd().getPlayerClass()), other);
            mc().setScreen(new RpgStatusScreen()); // 種族已選好，從主職開始
        });
        step(6, () -> press("step_2"));
        step(6, () -> { shot("03_create_browse_job"); press("step_0"); }); // 還沒選主職也能先看副職，再回頭看種族
        step(6, () -> { shot("03_create_race_locked"); press("step_1"); });
        step(6, () -> press("GUARDIAN"));
        step(6, () -> { shot("03_create_guardian"); press("PRIEST"); });
        step(6, () -> { shot("03_create_priest"); press(cls); });
        step(6, () -> { shot("03_create_class"); press("confirm"); });
        step(10, () -> { check("最後確認前不會定下來", "NONE".equals(cd().getPlayerClass()), ""); press("FISHER"); });
        step(6, () -> { shot("03_create_fisher"); press("CHEF"); });
        step(6, () -> { shot("03_create_job"); press("confirm"); });
        when(() -> cd().hasIdentity(), () -> check("創角", cls.equals(cd().getPlayerClass()) && "ELF".equals(cd().getRace()),
                cd().getRace() + "/" + cd().getPlayerClass()));
        step(1, () -> srv(p -> {
            RpgService.setLevel(p, 20);
            PlayerRpgData d = RpgService.data(p);
            d.addBoostTicks(3, 36000);
            d.addBoostTicks(2, 36000);
            for (String f : List.of("bread", "apple", "cooked_beef", "golden_carrot", "pumpkin_pie")) d.markEaten("minecraft:" + f);
            d.addProficiencyExp("RANGED", 900);
            d.addProficiencyExp("MELEE", 300);
            d.addProficiencyExp("MAGIC", 700);
            d.setLifeXp("CHEF", RpgSetting.get().jobThreshold(23) + 50);
            d.setLifeXp("MINER", RpgSetting.get().jobThreshold(12) + 20);
            d.setLifeXp("FARMER", RpgSetting.get().jobThreshold(35));
            RpgService.addRawXp(p, 700);
            RpgSync.sync(p);
        }));
        when(() -> cd().getLevel() == 20, () -> check("等級同步", cd().getLevel() == 20, ""));
        HudTest.steps();
        HandbookTest.steps();
        step(3, () -> mc().setScreen(new RpgStatusScreen()));
        step(5, () -> {
            shot("04_stats");
            for (int i = 0; i < 3; i++) press("plus_" + stat);
            mc().screen.mouseScrolled(0, 0, 0, -20); // 英文說明比較長，最後一列要捲下去
        });
        step(3, () -> { press("plus_VIT"); mc().screen.mouseScrolled(0, 0, 0, 20); });
        step(5, () -> press("minus_" + stat));
        step(10, () -> {
            shot("05_stats_pending");
            check("未確認前不會扣點", cd().getStatusPoints() == 57, "" + cd().getStatusPoints());
            press("apply");
        });
        when(() -> cd().getStatusPoints() == 54, () -> check("確認配點", cd().getStat(stat) == 2 && cd().getStat("VIT") == 1
                && cd().getStatusPoints() == 54, "剩 " + cd().getStatusPoints()));
        step(10, () -> shot("06_stats_applied"));
        OverviewTest.steps();
        step(10, () -> press("tab_PROFS"));
        step(10, () -> { shot("07_profs"); press("tab_CLASS"); });
        step(10, () -> { shot("08_class"); press("tab_JOB"); });
        step(10, () -> { shot("09_job"); press("FARMER"); });
        step(6, () -> { shot("09_job_farmer"); press("CHEF"); });
        step(6, () -> press("food"));
        step(6, () -> { shot("09_food"); press("food"); });
        step(6, () -> { press("tab_STATS"); guiScale(4); });
        step(10, () -> { shot("10_small_window"); guiScale(3); mc().setScreen(null); });
        step(20, () -> shot("11_hud"));
        if (net.neoforged.fml.ModList.get().isLoaded("apothic_attributes")) { // 有裝屬性面板模組：打開面板截圖
            step(5, () -> {
                try {
                    Class<?> g = Class.forName("dev.shadowsoffire.apothic_attributes.client.AttributesGui");
                    g.getField("wasOpen").setBoolean(null, true);
                    var h = g.getDeclaredField("hideUnchanged"); h.setAccessible(true); h.setBoolean(null, true);
                } catch (ReflectiveOperationException e) { check("屬性面板打得開", false, e.toString()); }
                mc().setScreen(new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc().player));
            });
            for (int n = 0; n < 4; n++) {
                int k = n;
                step(8, () -> { shot("50_panel_" + k); if (mc().screen != null) for (var w : mc().screen.children()) if (w.getClass().getName().endsWith("AttributesGui")) w.mouseScrolled(0, 0, 0, -6); });
            }
            step(5, () -> mc().setScreen(null));
        }
        heartShots();
        raceSteps();
        step(1, () -> srv(p -> serverChecks(p, magic, apothic, cls, other, stat, otherStat)));
        // 真的按住右鍵拉弓，從伺服器端計時
        step(10, () -> mc().options.keyUse.setDown(true));
        when(() -> mc().player.isUsingItem(), () -> { });
        step(5, () -> srv(p -> {
            drawStart = p.tickCount;
            drawUsed = p.getTicksUsingItem();
        }));
        step(40, () -> srv(p -> {
            int real = p.tickCount - drawStart;
            int used = p.isUsingItem() ? p.getTicksUsingItem() - drawUsed : 0;
            double ratio = (double) used / Math.max(1, real);
            check("拉弓速度", stat.equals("INT") ? Math.abs(ratio - 1) < 0.1 : ratio > 1.1 && ratio < 1.3, used + " / " + real + " tick");
        }));
        step(1, () -> mc().options.keyUse.setDown(false));
        step(10, () -> srv(p -> check("放開後射出箭", p.getInventory().countItem(Items.ARROW) == 15, "剩 " + p.getInventory().countItem(Items.ARROW))));
        balanceSteps(apothic);
        if (gun) GunTest.steps();
        if (ModCompat.isLoaded("touhou_little_maid")) MaidTest.steps();
        DummyTest.steps();
        step(10, AutoTest::finish);
    }

    /** 寫出報告並關閉遊戲。 */
    static void closeLater() { mc().execute(() -> step(100, () -> mc().stop())); }

    static void finish() {
            long fail = OUT.stream().filter(l -> l.startsWith("FAIL")).count();
            OUT.add("合計 " + OUT.size() + " 項，失敗 " + fail);
            try {
                Files.write(mc().gameDirectory.toPath().resolve("test-report.txt"), OUT);
            } catch (Exception e) {
                LogUtils.getLogger().error("[RPG測試] 無法寫入報告", e);
            }
            mc().stop();
    }

    // ------------------------------------------------------------------ 平衡實測
    static final int[] LEVELS = {1, 20, 40, 60};
    /** 各等級的參考裝備：護甲材質、劍、鋒利、保護、熟練度 (與 balance/sim.py 相同的假設)。 */
    private static final String[] MATERIAL = {null, "iron", "diamond", "netherite"};
    static final int[] PROTECTION = {0, 0, 2, 3};
    private static final int[] SHARPNESS = {0, 0, 2, 5};
    static final int[] PROF = {0, 15, 24, 30};
    private static final double[][] START = new double[1][];

    static Holder<Enchantment> ench(ServerPlayer p, ResourceKey<Enchantment> key) {
        return p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
    }

    private static Item item(String name) { return BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(name)); }

    static void equip(ServerPlayer p, int i) {
        p.getInventory().clearContent();
        String m = MATERIAL[i];
        ItemStack sword = new ItemStack(item((m == null ? "stone" : m) + "_sword"));
        if (SHARPNESS[i] > 0) sword.enchant(ench(p, Enchantments.SHARPNESS), SHARPNESS[i]);
        sword.set(DataComponents.UNBREAKABLE, new Unbreakable(false));
        p.setItemInHand(InteractionHand.MAIN_HAND, sword);
        if (m == null) return;
        String[] parts = {"helmet", "chestplate", "leggings", "boots"};
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int k = 0; k < 4; k++) {
            ItemStack a = new ItemStack(item(m + "_" + parts[k]));
            if (PROTECTION[i] > 0) a.enchant(ench(p, Enchantments.PROTECTION), PROTECTION[i]);
            a.set(DataComponents.UNBREAKABLE, new Unbreakable(false));
            p.setItemSlot(slots[k], a);
        }
    }

    /** rpg = false：沒有屬性點與熟練度的原版玩家。true：50% 力量、17% 敏捷、33% 體質的均衡配點。 */
    private static void build(ServerPlayer p, int i, boolean rpg) {
        PlayerRpgData d = RpgService.data(p);
        d.setRace("NONE");
        d.setPlayerClass("NONE");
        d.resetStats();
        d.setLevel(LEVELS[i]); // 參考值也用同等級，裝備才不會被打折
        d.addProficiencyExp("MELEE", -d.getProficiencyExp("MELEE"));
        if (rpg) {
            int pts = 3 * (LEVELS[i] - 1);
            d.setStat("STR", pts / 2);
            d.setStat("AGI", pts * 17 / 100);
            d.setStat("VIT", pts / 3);
            d.addProficiencyExp("MELEE", RpgSetting.get().profThreshold(PROF[i]));
        }
        AttributeUpdater.reapply(p);
    }

    /** 清空前方場地：火箭筒會把地面炸出坑洞，土牆會擋住子彈。 */
    static void flatten(ServerPlayer p) {
        for (BlockPos b : BlockPos.betweenClosed(p.blockPosition().offset(-10, 0, -4), p.blockPosition().offset(10, 5, 14))) {
            p.serverLevel().setBlockAndUpdate(b, Blocks.AIR.defaultBlockState());
        }
        for (BlockPos b : BlockPos.betweenClosed(p.blockPosition().offset(-10, -1, -4), p.blockPosition().offset(10, -1, 14))) {
            p.serverLevel().setBlockAndUpdate(b, Blocks.BEDROCK.defaultBlockState());
        }
    }

    static Mob spawn(ServerPlayer p, EntityType<? extends Mob> type, int level) {
        Mob mob = type.create(p.serverLevel());
        mob.moveTo(p.getX(), p.getY(), p.getZ() + 4);
        mob.setNoAi(true);
        p.serverLevel().addFreshEntity(mob);
        if (level <= 0) {
            MobScaling.clear(mob);
            mob.removeData(ModAttachments.MOB_DATA);
        } else {
            mob.getData(ModAttachments.MOB_DATA).setLevel(level);
            mob.getData(ModAttachments.MOB_DATA).setBody(0); // 測量時排除體質差異
            MobScaling.apply(mob, level, ConfigManager.mob());
        }
        mob.setHealth(mob.getMaxHealth());
        return mob;
    }

    /** 一下魔法傷害 (取最低，避開暴擊)。 */
    private static double magicHit(ServerPlayer p, Mob mob, float amount) {
        double least = Double.MAX_VALUE;
        for (int i = 0; i < 60; i++) {
            mob.setHealth(mob.getMaxHealth());
            mob.invulnerableTime = 0;
            com.mmorpgcore.logic.BurstLimit.clear(p);
            mob.hurt(p.damageSources().indirectMagic(p, p), amount);
            least = Math.min(least, mob.getMaxHealth() - mob.getHealth());
        }
        return least;
    }

    /** 2.0.5 的設定檔升級：沒改過的換成新的，改過的保留。 */
    private static void upgradeCheck() {
        Path file = ConfigManager.dir().resolve("setting.toml");
        try {
            String text = Files.readString(file);
            var old = com.mmorpgcore.config.ConfigFile.parse(text);
            old.put("general", "balance_version", "8");
            old.put("class.ASSASSIN", "lv_1", "[\"mmorpgcore:sneak_attack, 0.25\", \"mmorpgcore:class_melee, 0.20\", \"mmorpgcore:heavy_guard, 0.30\"]");
            old.put("class.ASSASSIN", "lv_15", "[\"minecraft:generic.movement_speed, 0.07, ADD_MULTIPLIED_BASE\"]");
            old.put("class.MAGE", "lv_1", "[\"mmorpgcore:class_magic, 0.10\"]");
            Files.writeString(file, old.serialize());
            ConfigManager.loadAll();
            var now = ConfigManager.view(false);
            check("2.0.5 設定檔升級", now.getInt("general", "balance_version", 0) == ConfigManager.BALANCE_VERSION && now.getRaw("class.ASSASSIN", "lv_1").contains("final_reduction")
                    && now.getRaw("class.ASSASSIN", "lv_15").contains("0.07") && now.getRaw("class.MAGE", "lv_1").contains("mana_regen"), now.getRaw("class.MAGE", "lv_1"));
            Files.writeString(file, text);
            Path mobs = ConfigManager.dir().resolve("mob_setting.toml");
            String mobText = Files.readString(mobs);
            for (String[] v : new String[][] {{"0.015", "0.0165"}, {"0.02", "0.02"}}) {
                var m = com.mmorpgcore.config.ConfigFile.parse(mobText);
                m.put("general", "balance_version", "8");
                m.put("difficulty", "suppression_per_level", v[0]);
                Files.writeString(mobs, m.serialize());
                ConfigManager.loadAll();
                check("等級壓制升級 " + v[0], Math.abs(ConfigManager.mob().suppression(2, 1) - Double.parseDouble(v[1])) < 1e-9, "" + ConfigManager.mob().suppression(2, 1));
            }
            Files.writeString(mobs, mobText);
            for (boolean mine : new boolean[] {false, true}) { // 升級經驗：沒改過才換成新公式
                var x = com.mmorpgcore.config.ConfigFile.parse(text);
                x.put("general", "balance_version", "9");
                x.put("leveling", "xp_formula", mine ? "\"77 + level\"" : "\"100 + level * 50 + level ^ 2 * 2\"");
                Files.writeString(file, x.serialize());
                ConfigManager.loadAll();
                double need = RpgSetting.get().requiredXp("WARRIOR", 59);
                check("升級經驗公式升級 " + (mine ? "自訂" : "預設"), Math.abs(need - (mine ? 136 : (100 + 59 * 50 + 59 * 59 * 2) * 2.17)) < 1, "" + need);
            }
            for (String[] v : new String[][] {{"1.5", "1.25"}, {"3.0", "3.0"}}) { // 飾品寬限：沒改過才換
                var x = com.mmorpgcore.config.ConfigFile.parse(text);
                x.put("general", "balance_version", "10");
                x.put("gear", "late_boost_free", v[0]);
                x.put("gear", "late_boost_boss_only", "true");
                Files.writeString(file, x.serialize());
                ConfigManager.loadAll();
                double free = Double.parseDouble(v[1]);
                check("飾品寬限升級 " + v[0], RpgSetting.get().limitLate(free, false) == free && RpgSetting.get().limitLate(free * 1.01, false) < free * 1.01
                        && RpgSetting.get().trinketHeal() == 0.02 && RpgSetting.get().limitLate(2, false, false) == 2 && RpgSetting.get().limitLate(4, false, false) < 2.3 && !ConfigManager.view(false).has("gear", "late_boost_boss_only") && RpgSetting.get().trinketHealExempt().size() == 2, "" + RpgSetting.get().limitLate(10, false));
            }
            Files.writeString(file, text);
            ConfigManager.loadAll();
            boolean same = true, later = true;
            for (var type : List.of(EntityType.ZOMBIE, EntityType.VINDICATOR, EntityType.WARDEN)) {
                var tier = ConfigManager.mob().tierDef(type);
                for (int lv = 1; lv <= 60; lv++) same &= tier.lateHealthAt(lv) == 1.0 && tier.lateDamageAt(lv) == 1.0;
                later &= tier.lateHealthAt(100) != 1.0 && tier.lateDamageAt(100) != 1.0;
            }
            check("60 級以後的怪物成長不影響 60 級以下", same && later, "");
            var who = new com.mmorpgcore.data.PlayerRpgData();
            who.setPlayerClass("MAGE");
            boolean keep = true, up = true;
            double last = 0;
            for (int lv = 2; lv <= 120; lv++) {
                who.setLevel(lv);
                double got = RpgSetting.get().grown(who, "INT", 1.5 * (lv - 1));
                if (lv <= 60) keep &= got == 1.5 * (lv - 1);
                up &= got > last;
                last = got;
            }
            check("法師 60 級以下智力不變、之後每級仍變強", keep && up && last < 1.5 * 119, "" + last);
        } catch (Exception e) { check("2.0.5 設定檔升級", false, e.toString()); }
    }

    private static double dealt(ServerPlayer p, Mob mob, int n, boolean min) {
        int sharp = EnchantmentHelper.getItemEnchantmentLevel(ench(p, Enchantments.SHARPNESS), p.getMainHandItem());
        float w = (float) p.getAttributeValue(Attributes.ATTACK_DAMAGE) + (sharp > 0 ? 0.5F * sharp + 0.5F : 0);
        double sum = 0, least = Double.MAX_VALUE;
        PlayerRpgData prof = RpgService.data(p);
        double exp = prof.getProficiencyExp("MELEE");
        for (int i = 0; i < n; i++) {
            prof.addProficiencyExp("MELEE", exp - prof.getProficiencyExp("MELEE")); // 測量中不升熟練度
            mob.setHealth(mob.getMaxHealth());
            mob.invulnerableTime = 0;
            com.mmorpgcore.logic.BurstLimit.clear(p);
            mob.hurt(p.damageSources().playerAttack(p), w);
            double d = mob.getMaxHealth() - mob.getHealth();
            sum += d;
            least = Math.min(least, d);
        }
        return min ? least : sum / n;
    }

    private static double taken(ServerPlayer p, Mob mob, float base, int n) { return taken(p, mob, base, n, false); }

    private static double taken(ServerPlayer p, Mob mob, float base, int n, boolean min) {
        double sum = 0, least = Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            p.setHealth(p.getMaxHealth());
            p.invulnerableTime = 0;
            p.hurt(p.damageSources().mobAttack(mob), base);
            double d = p.getMaxHealth() - p.getHealth();
            sum += d;
            least = Math.min(least, d);
        }
        p.setHealth(p.getMaxHealth());
        return min ? least : sum / n;
    }

    /** {打死牠要幾秒, 牠每一擊打掉玩家血量的比例} */
    private static double[] fight(ServerPlayer p, EntityType<? extends Mob> type, int level, float base) {
        Mob mob = spawn(p, type, level);
        double[] r = {mob.getMaxHealth() / (dealt(p, mob, 400, false) * p.getAttributeValue(Attributes.ATTACK_SPEED)),
                taken(p, mob, base, 400) / p.getMaxHealth()};
        mob.discard();
        return r;
    }

    static void cmd(ServerPlayer p, String c) {
        p.server.getCommands().performPrefixedCommand(p.createCommandSourceStack().withPermission(4), c);
    }

    private static void balanceSteps(boolean apothic) {
        for (int k = 0; k < LEVELS.length; k++) {
            int i = k;
            step(1, () -> srv(p -> {
                p.setInvulnerable(false);
                p.removeAllEffects();
                for (Entity e : List.copyOf(p.serverLevel().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(100)))) e.discard();
                equip(p, i);
                build(p, i, false);
            }));
            STEPS.add(new Step(6, () -> {
                boolean[] ready = {i == 0};
                srv(p -> ready[0] |= p.getAttributeValue(Attributes.ARMOR) >= 10);
                return ready[0];
            }, () -> srv(p -> { // 等裝備屬性生效
                if (i == 0) START[0] = fight(p, EntityType.ZOMBIE, 0, 3);
                double[] eliteRef = fight(p, EntityType.WITHER_SKELETON, 0, 8);
                double[] bossRef = fight(p, EntityType.WARDEN, 0, 12);
                build(p, i, true);
                report(p, i, "一般", EntityType.ZOMBIE, 3, START[0], 1.0, apothic);
                report(p, i, "菁英", EntityType.WITHER_SKELETON, 8, eliteRef, 1.2, apothic);
                report(p, i, "Boss", EntityType.WARDEN, 12, bossRef, 1.5, apothic);
            }), 200));
        }
        step(2, () -> srv(p -> {
            equip(p, 0);
            build(p, 0, false);
        }));
        STEPS.add(new Step(6, () -> { // 伺服器卡頓時，等上一套獄髓甲的屬性真的消失
            boolean[] bare = new boolean[1];
            srv(p -> bare[0] = p.getAttributeValue(Attributes.ARMOR) < 5);
            return bare[0];
        }, () -> srv(AutoTest::ruleChecks), 200));
        step(2, () -> srv(AutoTest::commandChecks));
        step(5, () -> {
            mc().gui.getChat().clearMessages(true);
            mc().setScreen(null);
            srv(p -> { cmd(p, "rpg admin help"); cmd(p, "rpg admin difficulty"); });
        });
        step(5, () -> mc().setScreen(new ChatScreen("/rpg admin ")));
        step(10, () -> { shot("12_admin"); mc().setScreen(null); });
        step(2, () -> srv(AutoTest::oreChecks));
        step(20, () -> srv(p -> {
            ItemStack held = p.getMainHandItem();
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
            boolean there = p.serverLevel().getBlockState(ORE).is(Blocks.ANCIENT_DEBRIS);
            double got = mineXp(p, ORE);
            check("放置的礦被活塞推走後再挖也沒有經驗", there && got == 0, "推到定位 " + there + "，+" + got);
            for (BlockPos b : BlockPos.betweenClosed(ORE.offset(-2, 0, 0), ORE.offset(0, 1, 0))) p.serverLevel().setBlockAndUpdate(b, Blocks.AIR.defaultBlockState());
            p.setItemInHand(InteractionHand.MAIN_HAND, held);
        }));
        step(2, () -> srv(AutoTest::wearChecks));
        step(5, () -> srv(AutoTest::levelChecks));
        panelSteps();
    }

    private static void report(ServerPlayer p, int i, String name, EntityType<? extends Mob> type, float base,
                               double[] ref, double target, boolean apothic) {
        double[] r = fight(p, type, LEVELS[i], base);
        // 1.5.1 起平衡以普通裝備為準；這裡穿的是該等級最好的裝備，只要求不會太快死、也不會輾壓到打不死
        double hits = 1 / r[1];
        double min = type == EntityType.WARDEN ? 2 : type == EntityType.ZOMBIE ? 5 : i == 0 ? 2.9 : 4; // 1 級沒穿裝備
        check("平衡 Lv." + LEVELS[i] + " " + name, hits >= min && hits <= 40 && r[0] / ref[0] < 6,
                String.format("%.1f 下打死你　擊殺 %.1f 秒 (原版 %.1f 秒)　每擊 %.0f%% 血", hits, r[0], ref[0], r[1] * 100));
    }

    /** 耐久 III 鑽石胸甲被同級怪打，每下掉多少耐久。舊 = 耐久跟著怪物等級放大。 */
    private static double mineXp(ServerPlayer p, BlockPos pos) {
        double was = RpgService.data(p).getLifeXp("MINER");
        p.gameMode.destroyBlock(pos);
        return RpgService.data(p).getLifeXp("MINER") - was;
    }

    /** 像玩家一樣用手上的方塊放在 pos。 */
    private static void place(ServerPlayer p, BlockPos pos) {
        ItemStack stack = new ItemStack(Items.ANCIENT_DEBRIS);
        p.setItemInHand(InteractionHand.MAIN_HAND, stack);
        p.gameMode.useItemOn(p, p.serverLevel(), stack, InteractionHand.MAIN_HAND, new net.minecraft.world.phys.BlockHitResult(
                net.minecraft.world.phys.Vec3.atBottomCenterOf(pos), net.minecraft.core.Direction.UP, pos.below(), false));
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
    }

    private static void oreChecks(ServerPlayer p) {
        ServerLevel l = p.serverLevel();
        BlockPos pos = p.blockPosition().offset(3, 0, 0);
        l.setBlockAndUpdate(pos.below(), Blocks.BEDROCK.defaultBlockState());
        l.setBlockAndUpdate(pos, Blocks.ANCIENT_DEBRIS.defaultBlockState());
        ItemStack held = p.getMainHandItem();
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.NETHERITE_PICKAXE));
        double first = mineXp(p, pos);
        place(p, pos);
        boolean there = l.getBlockState(pos).is(Blocks.ANCIENT_DEBRIS);
        double again = mineXp(p, pos);
        check("天然遠古遺骸有經驗，放回去再挖沒有", first > 0 && there && again == 0, String.format("天然 +%.1f，放回去 +%.1f", first, again));
        // 放好後用活塞推一格再挖
        place(p, pos);
        l.setBlockAndUpdate(pos.west(), Blocks.PISTON.defaultBlockState().setValue(net.minecraft.world.level.block.piston.PistonBaseBlock.FACING, net.minecraft.core.Direction.EAST));
        l.setBlockAndUpdate(pos.west().above(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        l.setBlockAndUpdate(pos.west().below(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        ORE = pos.east();
        p.setItemInHand(InteractionHand.MAIN_HAND, held);
    }

    private static BlockPos ORE;

    static void wearChecks(ServerPlayer p) {
        PlayerRpgData d = RpgService.data(p);
        int before = d.getLevel();
        Object[][] mobs = {{"殭屍", EntityType.ZOMBIE, 3F}, {"凋零骷髏", EntityType.WITHER_SKELETON, 8F}, {"監守者", EntityType.WARDEN, 30F}, {"苦力怕爆炸", EntityType.CREEPER, 43F}};
        for (int level : LEVELS) {
            d.setLevel(level);
            for (Object[] m : mobs) {
                @SuppressWarnings("unchecked") Mob mob = spawn(p, (EntityType<? extends Mob>) m[1], level);
                double[] loss = new double[2];
                double raw = (Float) m[2] * mob.getData(ModAttachments.MOB_DATA).getDamage();
                for (int k = 0; k < 2; k++) {
                    cmd(p, "rpg admin set setting gear mob_wear " + (1 - k));
                    for (int i = 0; i < 60; i++) {
                        ItemStack chest = new ItemStack(Items.DIAMOND_CHESTPLATE);
                        chest.enchant(ench(p, Enchantments.UNBREAKING), 3);
                        p.setItemSlot(EquipmentSlot.CHEST, chest);
                        p.setHealth(p.getMaxHealth());
                        p.invulnerableTime = 0;
                        p.hurt(m[1] == EntityType.CREEPER ? p.damageSources().explosion(mob, mob) : p.damageSources().mobAttack(mob), (Float) m[2]);
                        ItemStack now = p.getItemBySlot(EquipmentSlot.CHEST);
                        loss[k] += (now.isEmpty() ? chest.getMaxDamage() : now.getDamageValue()) / 60.0;
                    }
                }
                int max = Items.DIAMOND_CHESTPLATE.getDefaultInstance().getMaxDamage();
                check("護甲耐久 Lv." + level + " " + m[0], loss[1] <= Math.max(1, (Float) m[2] / 4) + 0.01,
                        String.format("減傷前傷害 %.0f　每下掉 舊 %.1f (約 %.0f 下壞) → 新 %.1f (約 %.0f 下壞)", raw, loss[0], max / loss[0], loss[1], max / loss[1]));
                mob.discard();
            }
        }
        cmd(p, "rpg admin default setting gear mob_wear");
        p.setItemSlot(EquipmentSlot.CHEST, ItemStack.EMPTY);
        p.setHealth(p.getMaxHealth());
        d.setLevel(before);
    }

    /** 以目前的戰士為 1.0，怪物的強度 = sqrt(打死牠的時間 x 牠打你的痛度，各自和原版相比)。 */
    static void mobStrength(ServerPlayer p, int i) {
        Object[][] mobs = {{"一般 殭屍", EntityType.ZOMBIE, 3F}, {"菁英 凋零骷髏", EntityType.WITHER_SKELETON, 8F},
                {"Boss 監守者", EntityType.WARDEN, 12F}, {"Boss 凋零", EntityType.WITHER, 8F}};
        for (Object[] m : mobs) {
            @SuppressWarnings("unchecked") EntityType<? extends Mob> type = (EntityType<? extends Mob>) m[1];
            double[] r = fight(p, type, LEVELS[i], (float) m[2]);
            Mob x = spawn(p, type, LEVELS[i]);
            check("怪物 Lv." + LEVELS[i] + " " + m[0], true, String.format("戰士打死 %.1f 秒　每擊 %.1f%% 血　怪血 %.0f",
                    r[0], r[1] * 100, x.getMaxHealth() * x.getData(ModAttachments.MOB_DATA).getGuard()));
            x.discard();
        }
    }

    private static double fall(ServerPlayer p) {
        p.setHealth(p.getMaxHealth());
        p.invulnerableTime = 0;
        p.hurt(p.damageSources().fall(), 10);
        return p.getMaxHealth() - p.getHealth();
    }

    /** 屬性面板用的顯示數值：跟公式一致，亂改它也不影響傷害。 */
    private static void shownStats(ServerPlayer p) {
        var z = net.minecraft.world.entity.EntityType.ZOMBIE.create(p.serverLevel());
        z.setPos(p.position().add(2, 0, 0)); z.setNoAi(true); z.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100000);
        p.serverLevel().addFreshEntity(z);
        com.mmorpgcore.data.ShownStats.update(p);
        var melee = p.getAttribute(com.mmorpgcore.data.ShownStats.MELEE);
        var arrow = p.damageSources().arrow(net.minecraft.world.entity.EntityType.ARROW.create(p.serverLevel()), p);
        double[] hit = new double[2];
        double shown = melee.getValue();
        for (int k = 0; k < 2; k++) {
            if (k == 1) for (var a : com.mmorpgcore.data.ShownStats.ATTRIBUTES.getEntries()) p.getAttribute(a).addOrUpdateTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(net.minecraft.resources.ResourceLocation.parse("test:cheat"), 50, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
            hit[k] = 1e9;
            for (int n = 0; n < 40; n++) { z.setHealth(z.getMaxHealth()); z.invulnerableTime = 0; com.mmorpgcore.logic.BurstLimit.clear(p); z.hurt(arrow, 10); hit[k] = Math.min(hit[k], z.getMaxHealth() - z.getHealth()); } // 取最小值，不受暴擊影響
        }
        com.mmorpgcore.data.ShownStats.update(p);
        check("面板顯示數值不影響傷害", hit[0] > 0 && Math.abs(hit[0] - hit[1]) < 0.02, hit[0] + " / " + hit[1]);
        check("面板顯示數值被亂改會還原", Math.abs(melee.getValue() - shown) < 1e-6, melee.getValue() + " / " + shown);
        check("面板顯示數值有內容", com.mmorpgcore.data.ShownStats.ATTRIBUTES.getEntries().stream().anyMatch(a -> p.getAttribute(a).getValue() != 0), "近戰 " + shown);
        z.discard();
    }

    private static void levelChecks(ServerPlayer p) {
        // 怪物等級的兩種決定方式
        Mob z = EntityType.ZOMBIE.create(p.serverLevel());
        BlockPos spawn = p.serverLevel().getSharedSpawnPos();
        int lo = 99, hi = 0;
        for (int i = 0; i < 200; i++) {
            int l = RpgEventHandlers.chooseLevel(z, p.serverLevel(), 20, ConfigManager.mob());
            lo = Math.min(lo, l);
            hi = Math.max(hi, l);
        }
        check("依玩家等級生怪", lo == 18 && hi == 22, "玩家 20 級 → Lv." + lo + "~" + hi);
        cmd(p, "rpg admin set mob spawn level_mode distance");
        cmd(p, "rpg admin set mob spawn distance_random 0");
        int[] dist = {0, 190, 210, 390, 410, 1010, 5990, 20000};
        int[] want = {1, 1, 3, 3, 5, 11, 59, 60};
        boolean ok = true;
        StringBuilder table = new StringBuilder();
        for (int i = 0; i < dist.length; i++) {
            z.setPos(spawn.getX() + dist[i], 70, spawn.getZ());
            int l = RpgEventHandlers.chooseLevel(z, p.serverLevel(), 60, ConfigManager.mob());
            ok &= l == want[i];
            table.append(dist[i]).append("格 Lv.").append(l).append("　");
        }
        check("依距離生怪，與玩家等級無關", ok, table.toString());
        ServerLevel nether = p.server.getLevel(net.minecraft.world.level.Level.NETHER);
        z.setPos(spawn.getX() / 8.0 + 101, 70, spawn.getZ() / 8.0);
        int n = RpgEventHandlers.chooseLevel(z, nether, 60, ConfigManager.mob());
        check("地獄距離換算 8 倍並加級", n == 19, "地獄 101 格 (主世界 808 格) Lv." + n);
        cmd(p, "rpg admin set mob spawn level_mode abc");
        check("擋下不存在的等級方式", ConfigManager.mob().byDistance(), "");
        cmd(p, "rpg admin default mob spawn level_mode");
        cmd(p, "rpg admin default mob spawn distance_random");
        check("還原依玩家等級", !ConfigManager.mob().byDistance(), "");

        shownStats(p);

        // 玩家等級上限
        PlayerRpgData d = RpgService.data(p);
        cmd(p, "rpg admin set setting leveling max_level 100");
        cmd(p, "rpg admin setlevel @s 100");
        check("等級上限調高到 100", d.getLevel() == 100 && d.getStatusPoints() > 0, "Lv." + d.getLevel() + " 點數 " + d.getStatusPoints());
        cmd(p, "rpg admin set setting leveling max_level 50");
        RpgService.grantXp(p, 1e7, com.mmorpgcore.util.RpgRules.XpSource.COMBAT);
        check("調低上限：保留等級、不再升級", d.getLevel() == 100 && d.getXp() == 0, "Lv." + d.getLevel());
        cmd(p, "rpg admin setlevel @s 49");
        RpgService.grantXp(p, 1e7, com.mmorpgcore.util.RpgRules.XpSource.COMBAT);
        check("升到上限 50 就停", d.getLevel() == 50 && d.getXp() == 0, "Lv." + d.getLevel());
        for (String bad : List.of("0", "1000000000", "50.5")) cmd(p, "rpg admin set setting leveling max_level " + bad);
        check("擋下不合理的等級上限", RpgSetting.get().maxLevel() == 50, "");
        cmd(p, "rpg admin default setting leveling max_level");

        // 單次升等上限
        d.setLevel(1);
        d.setXp(0);
        RpgService.grantXp(p, 1e7, com.mmorpgcore.util.RpgRules.XpSource.COMBAT);
        boolean two = d.getLevel() == 3 && d.getXp() == 0;
        RpgService.grantXp(p, 1, com.mmorpgcore.util.RpgRules.XpSource.COMBAT);
        boolean stays = d.getLevel() == 3 && d.getXp() > 0;
        cmd(p, "rpg admin set setting leveling max_levels_per_gain 0");
        RpgService.grantXp(p, 1e7, com.mmorpgcore.util.RpgRules.XpSource.COMBAT);
        int free = d.getLevel();
        cmd(p, "rpg admin default setting leveling max_levels_per_gain");
        d.setLevel(1);
        d.setXp(0);
        cmd(p, "rpg admin addxp @s 100000");
        check("一次最多升 2 級", two && stays, "大量經驗後 Lv.3，之後照常累積");
        check("上限設 0 = 不限制，管理員指令不受限", free == 60 && d.getLevel() > 10, "Lv." + free + " / 指令 Lv." + d.getLevel());
    }

    private static ItemStack crafted(ServerPlayer p, String... items) {
        List<ItemStack> in = new ArrayList<>(java.util.Collections.nCopies(9, ItemStack.EMPTY));
        for (int i = 0; i < items.length; i++) in.set(i, new ItemStack(item(items[i])));
        var input = net.minecraft.world.item.crafting.CraftingInput.of(3, 3, in);
        return p.server.getRecipeManager().getRecipeFor(net.minecraft.world.item.crafting.RecipeType.CRAFTING, input, p.level())
                .map(r -> r.value().assemble(input, p.registryAccess())).orElse(ItemStack.EMPTY);
    }

    /** 產生 n 個寶箱的戰利品，回傳種族重製券的數量。 */
    private static int chest(ServerPlayer p, String table, int n) {
        var key = ResourceKey.create(Registries.LOOT_TABLE, ResourceLocation.withDefaultNamespace(table));
        var params = new net.minecraft.world.level.storage.loot.LootParams.Builder(p.serverLevel())
                .withParameter(net.minecraft.world.level.storage.loot.parameters.LootContextParams.ORIGIN, p.position())
                .create(net.minecraft.world.level.storage.loot.parameters.LootContextParamSets.CHEST);
        int count = 0;
        for (int i = 0; i < n; i++) {
            for (ItemStack s : p.server.reloadableRegistries().getLootTable(key).getRandomItems(params)) {
                if (s.is(com.mmorpgcore.item.ModItems.RESET_RACE.get())) count += s.getCount();
            }
        }
        return count;
    }

    private static void ticketChecks(ServerPlayer p) {
        check("自訂合成表可以合成", crafted(p, "dirt", "dirt").is(com.mmorpgcore.item.ModItems.RESET_RACE.get()) && crafted(p, "dirt").isEmpty(),
                crafted(p, "dirt", "dirt").toString());
        check("寶箱依機率出現", chest(p, "chests/simple_dungeon", 50) == 50 && chest(p, "chests/spawn_bonus_chest", 50) == 0, "100% 時 50 箱 50 張");
        cmd(p, "rpg admin set setting item.reset_race loot_chance 0.2");
        int n = chest(p, "chests/abandoned_mineshaft", 2000);
        check("機率 20%", n > 320 && n < 480, "2000 箱出現 " + n + " 張");
        cmd(p, "rpg admin set setting item.reset_race recipe [ \"minecraft:dirt\" ]");
        check("擋下不足 9 格的合成表", RpgSetting.get().tickets().get(0).recipe().size() == 9, "");
        cmd(p, "reload");
    }

    private static AdminScreen admin() { return mc().screen instanceof AdminScreen a ? a : null; }

    private static void tap(String id) { check("管理介面點擊 " + id, admin() != null && admin().press(id), admin() == null ? "介面沒有開啟" : admin().state()); }

    private static void type(String text) {
        for (char c : text.toCharArray()) mc().screen.charTyped(c, 0);
    }

    /** 以真正的點擊與打字操作管理介面。 */
    private static void panelSteps() {
        step(5, () -> srv(p -> cmd(p, "rpg admin")));
        when(() -> admin() != null, () -> check("/rpg admin 開啟管理介面", admin() != null, ""));
        when(() -> admin().press("mob|difficulty|player+"), () -> { shot("20_admin_difficulty"); tap("page_BATTLE"); });
        when(() -> admin().lists("suppression_per_level"), () -> tap("mob|difficulty|suppression_per_level")); // 等這一頁畫出來
        step(3, () -> { type("2.5"); mc().screen.keyPressed(257, 0, 0); });
        step(3, () -> {
            check("七咒選項有裝才顯示 (戰鬥頁)", admin().lists("fixed_damage_share") == ModCompat.isLoaded("enigmaticlegacyplus") && admin().lists("burst_window"), "");
            check("套用前不會生效", admin().state().startsWith("2|") && Math.abs(ConfigManager.mob().suppression(2, 1) - 0.0165) < 1e-9, admin().state());
            shot("21_admin_pending");
            tap("apply");
        });
        when(() -> admin().state().startsWith("0|"), () -> check("套用後立刻生效並存檔", Math.abs(ConfigManager.mob().suppression(2, 1) - 0.025) < 1e-9
                && ConfigManager.view(true).getDouble("difficulty", "player", 0) == 0.85, admin().state()));
        step(3, () -> { tap("mob|difficulty|suppression_per_level~"); tap("page_DIFFICULTY"); });
        step(5, () -> { tap("mob|difficulty|player~"); tap("page_GROWTH"); });
        step(5, () -> { shot("37_admin_growth"); tap("page_PROGRESS"); });
        step(5, () -> shot("38_admin_progress"));
        step(2, () -> tap("page_SPAWN"));
        step(5, () -> { shot("22_admin_spawn_player"); tap("mode_distance"); });
        step(5, () -> { shot("23_admin_spawn_distance"); tap("apply"); });
        when(() -> admin().state().startsWith("0|"), () -> {
            check("介面切換成依距離生怪", ConfigManager.mob().byDistance() && Math.abs(ConfigManager.mob().suppression(2, 1) - 0.0165) < 1e-9, admin().state());
            tap("mode_player");
            tap("page_TIERS");
        });
        step(5, () -> tap("search"));
        step(2, () -> type("minecraft:zom"));
        step(5, () -> { tap("tier_minecraft:zombie_boss"); shot("24_admin_tiers"); tap("apply"); });
        when(() -> admin().state().startsWith("0|"), () -> {
            check("介面把殭屍改成 Boss", ConfigManager.mob().tier(EntityType.ZOMBIE).name().equals("BOSS") && !ConfigManager.mob().byDistance(), admin().state());
        });
        step(3, () -> { tap("tier_minecraft:zombie_normal"); });
        step(2, () -> tap("apply"));
        when(() -> admin().state().startsWith("0|"), () -> {
            check("改回一般怪", ConfigManager.mob().tier(EntityType.ZOMBIE).name().equals("NORMAL"), admin().state());
            tap("page_LEVELING");
        });
        step(5, () -> { shot("25_admin_leveling"); tap("setting|leveling|xp_formula"); });
        step(2, () -> { type("level * ("); tap("apply"); });
        when(() -> admin().state().contains("沒有修改"), () -> {
            check("伺服器擋下錯誤公式", admin().state().contains("公式錯誤")
                    && ConfigManager.view(false).getString("leveling", "xp_formula", "").startsWith("(100 + level"), admin().state());
            tap("page_GEAR");
        });
        step(5, () -> check("七咒與飾品選項有裝才顯示 (裝備頁)", admin().lists("late_boost_free_trinket") == ModCompat.isLoaded("enigmaticlegacyplus")
                && admin().lists("late_boost_free") == ModCompat.isLoaded("curios") && admin().lists("trinket_heal") == ModCompat.isLoaded("curios") && admin().lists("late_boost_free_mob") == ModCompat.isLoaded("curios") && admin().lists("late_extra_least") == ModCompat.isLoaded("curios") && admin().lists("burst_formula"), ""));
        step(5, () -> { check("換頁後清掉舊訊息", admin().state().equals("0|"), admin().state()); shot("26_admin_gear"); tap("page_STATS"); });
        step(5, () -> tap("stats_stat_VIT"));
        step(5, () -> { shot("34_admin_stats"); tap("eff|stat.VIT|0"); });
        step(2, () -> { type("1.5"); tap("eff|stat.VIT|0|max"); });
        step(2, () -> { type("60"); tap("stats_stat_AGI"); });
        step(5, () -> { shot("35_admin_stats_agi"); tap("eff|stat.AGI|3|max"); });
        step(2, () -> { type("35"); tap("apply"); });
        when(() -> admin().state().startsWith("0|"), () -> {
            var vit = RpgSetting.get().stats().stream().filter(x -> x.id().equals("VIT")).findFirst().orElseThrow().effects().get(0);
            var agi = RpgSetting.get().stats().stream().filter(x -> x.id().equals("AGI")).findFirst().orElseThrow().effects().get(3);
            check("介面改每點生命與上限", Math.abs(vit.amount() - 1.5) < 1e-6 && Math.abs(vit.max() - 60) < 1e-6 && Math.abs(vit.totalFor(100) - 60) < 1e-6, vit + " " + admin().state());
            check("介面改閃避上限", Math.abs(agi.max() - 0.35) < 1e-6 && Math.abs(agi.amount() - 0.0015) < 1e-9, agi.toString());
            tap("eff|stat.AGI|3~");
            tap("stats_stat_VIT");
        });
        step(5, () -> tap("eff|stat.VIT|0~"));
        step(3, () -> { check("還原後剩兩項待套用", admin().state().startsWith("2|"), admin().state()); tap("apply"); });
        when(() -> admin().state().startsWith("0|"), () -> {
            check("能力數值還原", ConfigManager.view(false).getStringList("stat.VIT", "effects", List.of()).get(0).startsWith("minecraft:generic.max_health, 0.5"), admin().state());
            tap("stats_level_bonus");
        });
        step(5, () -> { shot("36_admin_stats_level"); tap("page_CLASSES"); });
        step(5, () -> { shot("39_admin_classes"); admin().mouseScrolled(admin().width * 0.6, admin().height * 0.5, 0, -8); });
        step(5, () -> { shot("39_admin_classes2"); tap("page_JOBS"); });
        step(5, () -> { shot("40_admin_jobs"); tap("page_ITEMS"); });
        step(5, () -> {
            shot("32_admin_items");
            tap("setting|item.reset_race|craft");
            tap("setting|item.reset_race|loot");
            tap("recipe_clear");
            tap("item_search");
        });
        step(2, () -> type("minecraft:dirt"));
        step(3, () -> tap("mat_minecraft:dirt"));
        step(2, () -> { tap("slot_0"); tap("slot_1"); tap("setting|item.reset_race|loot_chance"); });
        step(2, () -> { type("100"); tap("apply"); });
        when(() -> admin().state().startsWith("0|"), () -> {
            shot("33_admin_items_edited");
            check("道具設定存檔", admin().state().contains("已套用"), admin().state());
            srv(AutoTest::ticketChecks);
        });
        step(5, () -> {
            boolean known = mc().level.getRecipeManager().byKey(ResourceLocation.fromNamespaceAndPath("mmorpgcore", "ticket/reset_race")).isPresent();
            check("客戶端收到新合成表", known, "");
            srv(p -> {
                for (String k : List.of("craft", "loot", "recipe", "loot_chance")) cmd(p, "rpg admin default setting item.reset_race " + k);
                check("關閉後合成表消失、寶箱不再出現", crafted(p, "dirt", "dirt").isEmpty() && chest(p, "chests/simple_dungeon", 50) == 0, "");
            });
        });
        step(5, () -> {
            boolean any = ModCompat.isLoaded("tacz") || ModCompat.isLoaded("touhou_little_maid");
            check("沒裝槍械與女僕時不顯示該頁", admin().press("page_GUN_MAID") == any, "");
        });
        if (ModCompat.isLoaded("tacz")) {
            step(5, () -> { shot("27_admin_gun_maid"); tap("setting|gun|soft_max+"); });
            when(() -> admin().press("apply"), () -> {}); // 卡頓時一幀會跑好幾個 tick，等按鈕亮起
            when(() -> admin().state().startsWith("0|"), () -> {
                double v = ConfigManager.view(false).getDouble("gun", "soft_max", 0);
                check("介面調整槍械軟上限", Math.abs(v - 1.55) < 1e-6, v + " " + admin().state());
                tap("setting|gun|soft_max~");
            });
            when(() -> admin().press("apply"), () -> {}); // 卡頓時一幀會跑好幾個 tick，等按鈕亮起
            when(() -> admin().state().startsWith("0|"), () -> {
                check("還原槍械軟上限", ConfigManager.view(false).getDouble("gun", "soft_max", 0) == 1.5, admin().state());
                admin().mouseScrolled(admin().width * 0.6, admin().height * 0.5, 0, -6);
            });
            step(5, () -> shot("33_admin_gun_types"));
        }
        step(5, () -> { shot("27_admin_gun_maid_end"); tap("page_PLAYERS"); });
        when(() -> admin().press("amount"), () -> check("管理介面點擊 amount", true, ""));
        step(2, () -> { type("12"); tap("p_level"); });
        step(15, () -> {
            srv(p -> check("介面設定玩家等級", RpgService.data(p).getLevel() == 12, "Lv." + RpgService.data(p).getLevel()));
            shot("28_admin_players");
            tap("page_ALL");
        });
        step(5, () -> { shot("29_admin_all"); tap("sec_general"); });
        step(5, () -> shot("30_admin_section"));
        step(2, () -> guiScale(5));
        step(5, () -> { shot("31_admin_small"); guiScale(3); mc().setScreen(null); });
        step(2, () -> srv(p -> {
            check("設定檔沒有殘留測試值", ConfigManager.view(true).getDouble("difficulty", "player", 0) == 0.8, "");
        }));
    }

    private static void gearChecks(ServerPlayer p) {
        AttributeInstance armor = p.getAttribute(Attributes.ARMOR), tough = p.getAttribute(Attributes.ARMOR_TOUGHNESS);
        PlayerRpgData d = RpgService.data(p);
        int level = d.getLevel();
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("rpgtest", "gear");
        double[][] sets = {{15, 0}, {20, 8}, {20, 12}, {100, 60}}; // 鐵、鑽石、獄髓、超強模組裝
        StringBuilder table = new StringBuilder();
        double[][][] got = new double[4][4][2];
        int[] levels = {1, 20, 40, 60};
        for (int a = 0; a < 4; a++) {
            d.setLevel(levels[a]);
            table.append(" | Lv.").append(levels[a]);
            for (int b = 0; b < 4; b++) {
                armor.addOrUpdateTransientModifier(new AttributeModifier(id, sets[b][0] - armor.getBaseValue(), AttributeModifier.Operation.ADD_VALUE));
                tough.addOrUpdateTransientModifier(new AttributeModifier(id, sets[b][1] - tough.getBaseValue(), AttributeModifier.Operation.ADD_VALUE));
                GearScaling.update(p, levels[a]);
                GearScaling.update(p, levels[a]); // 重複計算不能越扣越多
                got[a][b] = new double[] {armor.getValue(), tough.getValue()};
                table.append(String.format(" %.1f/%.1f", armor.getValue(), tough.getValue()));
            }
        }
        boolean full = Math.abs(got[1][0][0] - 15) < 0.5 && Math.abs(got[2][1][0] - 20) < 0.5 && got[2][1][1] == 8 && Math.abs(got[3][2][0] - 20) < 0.5 && got[3][2][1] == 12; // 等級本身也給一點護甲
        boolean cut = got[0][0][0] < 10 && got[0][1][0] < 11 && got[1][1][0] < 17 && got[1][1][1] < 6 && got[1][3][0] < 26 && got[1][3][1] < 10;
        check("裝備在適當等級完全發揮", full, "鐵 鑽石 獄髓 超強" + table);
        check("盔甲超過等級會打折", cut, "");
        armor.removeModifier(id);
        tough.removeModifier(id);
        GearScaling.update(p, levels[0]);
        check("脫下裝備後恢復", p.getArmorValue() == 0 && armor.getModifiers().stream().noneMatch(m -> m.id().getPath().equals("gear_limit")), "");

        // 武器：攻擊力 5 (石劍) 完全發揮，40 打折
        RpgSetting s = RpgSetting.get();
        AttributeInstance atk = p.getAttribute(Attributes.ATTACK_DAMAGE);
        Mob dummy = spawn(p, EntityType.WARDEN, 1);
        d.setLevel(20);
        double normal = dealt(p, dummy, 60, true) / atk.getValue();
        atk.addOrUpdateTransientModifier(new AttributeModifier(id, 40 - atk.getValue(), AttributeModifier.Operation.ADD_VALUE));
        double strong20 = dealt(p, dummy, 60, true) / 40 / normal;
        d.setLevel(60);
        double strong60 = dealt(p, dummy, 60, true) / 40 / normal;
        atk.removeModifier(id);
        check("武器超過等級會打折", Math.abs(strong20 - s.limitWeapon(40, 20) / 40) < 0.02 && Math.abs(strong60 - s.limitWeapon(40, 60) / 40) < 0.02,
                String.format("攻擊力 40 → Lv.20 %.1f、Lv.60 %.1f", strong20 * 40, strong60 * 40));
        // 法術：一般強度完全發揮，超誇張的照公式打折、越高還是越痛
        d.setLevel(20);
        double small = magicHit(p, dummy, 10) / 10, big = magicHit(p, dummy, 100) / 100 / small, huge = magicHit(p, dummy, 400) / 400 / small;
        check("一般法術不打折、超強法術照公式打折", s.limitSpell(30, 1) == 30 && Math.abs(big - s.limitSpell(100, 20) / 100) < 0.02 && Math.abs(huge - s.limitSpell(400, 20) / 400) < 0.02 && huge * 400 > big * 100 * 1.3,
                String.format("Lv.20 原始 100 → %.1f、400 → %.1f", big * 100, huge * 400));
        dummy.discard();
        boolean rising = true;
        for (int lv = 46; lv <= 60; lv++) { // 智力照等級點 (每級 1.5 點) 時，每升一級都要更痛
            double before = 1 + (0.016 * (4 + 1.5 * (lv - 2)) + 0.005 * (lv - 1)) * s.mageGrowth("MAGE", lv - 1), after = 1 + (0.016 * (4 + 1.5 * (lv - 1)) + 0.005 * lv) * s.mageGrowth("MAGE", lv);
            rising &= after > before;
        }
        check("法師後期成長放慢但每級都變強", rising && s.mageGrowth("MAGE", 45) == 1 && s.mageGrowth("MAGE", 60) < 0.9 && s.mageGrowth("PRIEST", 60) == 1, String.format("60 級 %.3f", s.mageGrowth("MAGE", 60)));
        upgradeCheck(); d.setLevel(60);

        cmd(p, "rpg admin set mob difficulty relief_per_level 0"); // 只量保護附魔
        cmd(p, "rpg admin set mob difficulty player_gear_rate 1");
        Mob hitter = spawn(p, EntityType.ZOMBIE, 1);
        double bare = taken(p, hitter, 3, 40, true);
        for (EquipmentSlot slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
            ItemStack piece = new ItemStack(item("netherite_" + (slot == EquipmentSlot.HEAD ? "helmet" : slot == EquipmentSlot.CHEST
                    ? "chestplate" : slot == EquipmentSlot.LEGS ? "leggings" : "boots")));
            piece.enchant(ench(p, Enchantments.PROTECTION), 4);
            p.setItemSlot(slot, piece);
        }
        double point = ModCompat.isLoaded("apothic_attributes") ? 0.025 : 0.04;
        double prot60 = 1 - taken(p, hitter, 3, 40, true) / bare;
        double fall60 = fall(p);
        d.setLevel(20);
        double prot20 = 1 - taken(p, hitter, 3, 40, true) / bare;
        double fall20 = fall(p);
        for (EquipmentSlot slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) p.setItemSlot(slot, ItemStack.EMPTY);
        check("保護附魔超過等級會打折", Math.abs(prot60 - 16 * point) < 0.01 && Math.abs(prot20 - s.limitProtection(16, 20) * point) < 0.01,
                String.format("全套保護 IV 減傷 Lv.60 %.0f%%、Lv.20 %.0f%%", prot60 * 100, prot20 * 100));
        check("摔落傷害的保護不打折", fall60 > 0 && Math.abs(fall60 - fall20) < 1e-3, String.format("%.2f / %.2f", fall60, fall20));
        hitter.discard();
        cmd(p, "rpg admin default mob difficulty relief_per_level");
        cmd(p, "rpg admin default mob difficulty player_gear_rate");
        d.setLevel(level);

        double lo = 9, hi = 0;
        boolean inverse = true;
        for (int i = 0; i < 60; i++) {
            Mob z = EntityType.ZOMBIE.create(p.serverLevel());
            z.moveTo(p.getX(), p.getY(), p.getZ() + 4);
            z.setNoAi(true);
            p.serverLevel().addFreshEntity(z);
            MobLevelData m = z.getData(ModAttachments.MOB_DATA);
            m.setLevel(1);
            MobScaling.apply(z, 1, ConfigManager.mob());
            double hp = z.getMaxHealth() / 25, dmg = m.getDamage() / 1.25;
            MobScaling.refresh(z, ConfigManager.mob());
            inverse &= Math.abs(hp + dmg - 2) < 1e-3 && Math.abs(z.getMaxHealth() / 25 - hp) < 1e-4;
            lo = Math.min(lo, hp);
            hi = Math.max(hi, hp);
            z.discard();
        }
        Mob w = EntityType.WITHER_SKELETON.create(p.serverLevel());
        w.moveTo(p.getX(), p.getY(), p.getZ() + 4);
        p.serverLevel().addFreshEntity(w);
        w.getData(ModAttachments.MOB_DATA).setLevel(1);
        MobScaling.apply(w, 1, ConfigManager.mob());
        check("一般怪體質差異在 5% 內", lo >= 0.95 && hi <= 1.05 && hi - lo > 0.05 && inverse, String.format("血量 x%.3f ~ x%.3f", lo, hi));
        check("菁英怪不骰體質", Math.abs(w.getMaxHealth() - 30) < 1e-3, "" + w.getMaxHealth());
        w.discard();
    }

    private static void ruleChecks(ServerPlayer p) {
        Mob mob = spawn(p, EntityType.ZOMBIE, 1);
        MobLevelData m = mob.getData(ModAttachments.MOB_DATA);
        for (String c : List.of("min_hits 0", "standard_health 1000")) cmd(p, "rpg admin set mob difficulty " + c); // 單獨量倍率，不受單下上限影響
        cmd(p, "rpg admin set mob difficulty crowd_relief 0");
        double out1 = dealt(p, mob, 80, true), in1 = taken(p, mob, 3, 40, true);
        m.setLevel(11);
        double out11 = dealt(p, mob, 80, true), in11 = taken(p, mob, 3, 40, true);
        check("等壓：1 級打 11 級 -16.5% / +16.5%", Math.abs(out11 / out1 - 0.835) < 0.005 && Math.abs(in11 / in1 - 1.165) < 0.005,
                String.format("打出 x%.3f　承受 x%.3f", out11 / out1, in11 / in1));
        RpgService.data(p).setLevel(11);
        double outSame = dealt(p, mob, 80, true), inSame = taken(p, mob, 3, 40, true);
        check("等壓：同一隻怪，11 級隊友不受影響", Math.abs(outSame / out1 - 1) < 0.005 && Math.abs(inSame / in1 - 1) < 0.005,
                String.format("x%.3f / x%.3f", outSame / out1, inSame / in1));
        m.setLevel(1);
        double outLow = dealt(p, mob, 80, true), inLow = taken(p, mob, 3, 40, true);
        check("11 級打 1 級：打出不變、承受少 10%", Math.abs(outLow / out1 - 1) < 0.005 && Math.abs(inLow / in1 - 0.9) < 0.005,
                String.format("x%.3f / x%.3f", outLow / out1, inLow / in1));
        for (String c : List.of("min_hits", "standard_health")) cmd(p, "rpg admin default mob difficulty " + c);
        double std = ConfigManager.mob().standardHealth(11) / p.getMaxHealth();
        double capped = taken(p, mob, 500, 1) / p.getMaxHealth();
        check("一般怪至少要五下", Math.abs(capped - 0.9 * std / 5) < 0.01, String.format("%.2f", capped));
        p.setHealth(p.getMaxHealth());
        p.invulnerableTime = 0;
        p.hurt(p.damageSources().explosion(mob, mob), 500);
        double blast = (p.getMaxHealth() - p.getHealth()) / p.getMaxHealth();
        check("爆炸單次上限是標準血量 60%", Math.abs(blast - 0.9 * 0.6 * std) < 0.02, String.format("%.2f", blast));
        for (String c : List.of("min_hits 0", "standard_health 1000")) cmd(p, "rpg admin set mob difficulty " + c);
        gearChecks(p);

        cmd(p, "rpg admin set mob difficulty burst_relief 0"); // 剛剛才被同一隻炸過
        Arrow arrow = new Arrow(p.serverLevel(), mob, new ItemStack(Items.ARROW), new ItemStack(Items.BOW));
        double least = Double.MAX_VALUE;
        for (int i = 0; i < 40; i++) {
            p.setHealth(p.getMaxHealth());
            p.invulnerableTime = 0;
            p.hurt(p.damageSources().arrow(arrow, mob), 4);
            least = Math.min(least, p.getMaxHealth() - p.getHealth());
        }
        cmd(p, "rpg admin default mob difficulty burst_relief");
        cmd(p, "rpg admin default mob difficulty crowd_relief");
        double alone = 0, four = 0;
        List<Mob> gang = new ArrayList<>();
        for (int i = 0; i < 4; i++) gang.add(spawn(p, EntityType.ZOMBIE, 11));
        for (Mob x : gang) four = taken(p, x, 3, 40, true);
        cmd(p, "rpg admin set mob difficulty crowd_relief 0");
        alone = taken(p, gang.get(3), 3, 40, true);
        cmd(p, "rpg admin default mob difficulty crowd_relief");
        gang.forEach(Entity::discard);
        check("被圍毆時每一下變輕", four / alone > 0.59 && four / alone < 0.65, String.format("x%.2f", four / alone));
        check("怪物的箭也有強度加成", Math.abs(least - 4.5) < 0.1, "4 → " + least);
        for (String c : List.of("min_hits", "standard_health")) cmd(p, "rpg admin default mob difficulty " + c);
        mob.discard();

        Mob heavy = spawn(p, EntityType.WARDEN, 11);
        double[] row = new double[4];
        for (int i = 0; i < 4; i++) row[i] = taken(p, heavy, 30, 1);
        Mob light = spawn(p, EntityType.ZOMBIE, 11);
        double l1 = taken(p, light, 3, 40, true) / taken(p, light, 3, 40, true);
        check("同一隻 Boss 連續重擊會越來越輕，小怪不變", row[1] < row[0] * 0.8 && row[2] < row[1] && row[3] >= row[0] * 0.39 && Math.abs(l1 - 1) < 0.01,
                String.format("%.1f → %.1f → %.1f → %.1f，小怪 x%.2f", row[0], row[1], row[2], row[3], l1));
        heavy.discard();
        light.discard();
        int was = RpgService.data(p).getLevel();
        RpgService.data(p).setLevel(1);
        AttributeUpdater.reapply(p);
        double at1 = p.getMaxHealth();
        RpgService.data(p).setLevel(41);
        AttributeUpdater.reapply(p);
        check("每級自動 +0.25 血", Math.abs(p.getMaxHealth() - at1 - 10) < 0.01, at1 + " → " + p.getMaxHealth());
        RpgService.data(p).setLevel(was);
        AttributeUpdater.reapply(p);

        Mob boss = spawn(p, EntityType.WARDEN, 60);
        double guard = boss.getData(ModAttachments.MOB_DATA).getGuard();
        check("Boss 血量可以超過 1024，不再用減傷補足", boss.getMaxHealth() > 1500 && Math.abs(guard - 1) < 0.01,
                String.format("等效血量 %.0f", boss.getMaxHealth() * guard));
        boss.discard();

        // 舊存檔的怪物：等級 55、沒有版本號
        CompoundTag tag = new CompoundTag();
        tag.putInt("level", 55);
        tag.putBoolean("initialized", true);
        Zombie old = EntityType.ZOMBIE.create(p.serverLevel());
        old.moveTo(p.getX(), p.getY(), p.getZ() + 4);
        old.setCustomName(Component.literal("[Lv.55] 殭屍"));
        old.setData(ModAttachments.MOB_DATA, MobLevelData.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow());
        p.serverLevel().addFreshEntity(old);
        int lv = old.getData(ModAttachments.MOB_DATA).getLevel();
        check("舊存檔的 55 級怪會重新計算", lv >= 9 && lv <= 13 && old.getCustomName().getString().contains("Lv." + lv),
                old.getCustomName().getString());
        old.discard();
    }

    private static void commandChecks(ServerPlayer p) {
        Mob mob = spawn(p, EntityType.ZOMBIE, 1);
        float before = mob.getMaxHealth();
        cmd(p, "rpg admin difficulty normal 2");
        check("指令：難度立即套用到現有怪物", Math.abs(mob.getMaxHealth() / before - 2) < 0.01, before + " → " + mob.getMaxHealth());
        cmd(p, "rpg admin default mob difficulty normal");
        check("指令：還原預設值", Math.abs(mob.getMaxHealth() - before) < 0.01, "" + mob.getMaxHealth());
        cmd(p, "rpg admin suppression 2");
        check("指令：等級壓制", Math.abs(ConfigManager.mob().suppression(11, 1) - 0.2) < 1e-6, "" + ConfigManager.mob().suppression(11, 1));
        cmd(p, "rpg admin default mob difficulty suppression_per_level");

        cmd(p, "rpg admin tier minecraft:zombie elite");
        check("指令：改成菁英", ConfigManager.mob().tier(EntityType.ZOMBIE) == RpgMobSetting.Tier.ELITE, "" + mob.getMaxHealth());
        cmd(p, "rpg admin tier minecraft:zombie off");
        check("指令：關閉等級後恢復原版", mob.getMaxHealth() == 20 && !mob.hasData(ModAttachments.MOB_DATA) && !mob.hasCustomName(), "" + mob.getMaxHealth());
        cmd(p, "rpg admin tier minecraft:zombie normal");
        cmd(p, "rpg admin default mob tier_list normal");
        check("指令：改回一般", ConfigManager.mob().tier(EntityType.ZOMBIE) == RpgMobSetting.Tier.NORMAL
                && ConfigManager.mob().isMobEnabled(EntityType.ZOMBIE), "");
        mob.discard();

        cmd(p, "rpg admin set setting stat.VIT effects minecraft:generic.max_health, 3; minecraft:generic.armor, 0.1, ADD_VALUE, 5");
        check("指令：修改屬性效果", RpgSetting.get().stats().stream().anyMatch(d -> d.id().equals("VIT")
                && d.effects().size() == 2 && d.effects().get(0).amount() == 3), "");
        cmd(p, "rpg admin default setting stat.VIT effects");

        String formula = ConfigManager.view(false).getRaw("leveling", "xp_formula");
        for (String bad : List.of("set setting leveling xp_formula 100 + levl", "set setting leveling max_level abc",
                "set mob general enabled maybe", "set mob difficulty player 0", "set mob general balance_version 1",
                "set setting stat.VIT effects hello", "set setting nope nothing 1", "set mob difficulty boss NaN")) {
            cmd(p, "rpg admin " + bad);
        }
        RpgMobSetting ms = ConfigManager.mob();
        check("指令：擋下錯誤的輸入", formula.equals(ConfigManager.view(false).getRaw("leveling", "xp_formula"))
                && RpgSetting.get().maxLevel() == 60 && ms.enabled() && ms.strengthFactor(EntityType.WARDEN) == 1.5 / 0.8
                && ConfigManager.view(true).getInt("general", "balance_version", 0) == ConfigManager.BALANCE_VERSION, formula + " / " + ConfigManager.view(false).getRaw("leveling", "xp_formula") + " 上限 " + RpgSetting.get().maxLevel() + " 監守者 " + ms.strengthFactor(EntityType.WARDEN) + " 版本 " + ConfigManager.view(true).getInt("general", "balance_version", 0));

        Path file = ConfigManager.dir().resolve("mob_setting.toml");
        try {
            String text = Files.readString(file);
            check("存檔後保留中文說明", text.contains("等級壓制") && text.contains("平衡版本"), "");
            Files.writeString(file, text.replace("suppression_per_level = 0.0165", "suppression_per_level = 0.03"));
            cmd(p, "rpg reload");
            check("/rpg reload 讀到手動修改", Math.abs(ConfigManager.mob().suppression(2, 1) - 0.03) < 1e-6, "");
            Files.writeString(file, text);
        } catch (Exception e) {
            check("設定檔讀寫", false, e.toString());
        }
        cmd(p, "rpg reload");
        check("設定檔全部還原", Math.abs(ConfigManager.mob().suppression(2, 1) - 0.0165) < 1e-6 && ConfigManager.mob().minLevel() == 1, "");

        int denied = 0;
        for (String c : List.of("rpg admin difficulty player 5", "rpg reload")) {
            var parsed = p.server.getCommands().getDispatcher().parse(c, p.createCommandSourceStack().withPermission(0));
            if (parsed.getReader().canRead()) denied++;
        }
        check("一般玩家不能用管理指令", denied == 2, "");
    }

    /** 多層血條：每 20 滴換一色。 */
    private static void heartShots() {
        for (float hp : new float[] {19, 33, 55, 75, 93, 115, 140, 151}) {
            step(3, () -> srv(p -> {
                p.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(160);
                p.setHealth(hp);
            }));
            step(25, () -> shot("heart_" + (int) hp));
        }
        step(1, () -> srv(p -> {
            p.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(20);
            p.setHealth(p.getMaxHealth());
        }));
    }

    private static String raceWas;
    private static Mob raceFoe;

    /** 種族機制：真的打、真的被打、真的擊殺。 */
    private static void raceSteps() {
        step(2, () -> srv(p -> {
            raceWas = RpgService.data(p).getRace();
            race(p, "DEMON");
            raceFoe = spawn(p, EntityType.IRON_GOLEM, 60);
            raceFoe.setNoAi(true);
            float max = p.getMaxHealth();
            check("惡魔：還沒擊殺沒有狂血", near(ClassAbilities.raceDamage(p, RpgService.data(p)), 1.0), "");
            p.setHealth(max);
            raceFoe.hurt(p.damageSources().playerAttack(p), 60);
            check("惡魔：滿血不吸血", p.getHealth() == max, p.getHealth() + "/" + max);
            p.setHealth(max * 0.2F);
            float low = p.getHealth();
            ClassAbilities.bloodPact(p, raceFoe, 5000);
            double cap = ClassAbilities.standardHealth(p) * RpgSetting.get().ability("blood_cap");
            check("惡魔：血契有每秒上限", raceFoe.hasData(ModAttachments.MOB_DATA) && near(p.getHealth() - low, cap), low + " → " + p.getHealth() + "，上限 " + cap);
            check("惡魔：隊友補血 -20%", near(ClassAbilities.healTaken(p), 0.8), "" + ClassAbilities.healTaken(p));
        }));
        step(25, () -> srv(p -> { // 過了一秒，量不同血量的吸血比例
            float max = p.getMaxHealth();
            p.setHealth(max * 0.9F);
            float a = p.getHealth();
            ClassAbilities.bloodPact(p, raceFoe, 10);
            float high = p.getHealth() - a;
            p.setHealth(max * 0.1F);
            a = p.getHealth();
            ClassAbilities.bloodPact(p, raceFoe, 10);
            float low = p.getHealth() - a;
            check("惡魔：血越少吸越多", near(high, 10 * 0.03 * (1 + 2 * 0.1 / 0.7) / 3) && near(low, 0.3), high + " → " + low);
            Mob z = spawn(p, EntityType.ZOMBIE, 1);
            z.hurt(p.damageSources().playerAttack(p), 1.0E6F);
            check("惡魔：擊殺後狂血 +8%", !z.isAlive() && near(ClassAbilities.raceDamage(p, RpgService.data(p)), 1.08), "" + ClassAbilities.raceDamage(p, RpgService.data(p)));
            p.setHealth(max);
        }));
        step(105, () -> srv(p -> {
            check("惡魔：狂血 5 秒後結束", near(ClassAbilities.raceDamage(p, RpgService.data(p)), 1.0), "");
            race(p, "ORC");
        }));
        for (int i = 0; i < 7; i++) step(12, () -> srv(p -> {
            p.setHealth(p.getMaxHealth());
            p.invulnerableTime = 0;
            p.hurt(p.damageSources().mobAttack(raceFoe), 1);
        }));
        step(1, () -> srv(p -> check("獸人：連續挨打最多 +10%", near(ClassAbilities.raceDamage(p, RpgService.data(p)), 1.10), "" + ClassAbilities.raceDamage(p, RpgService.data(p)))));
        step(125, () -> srv(p -> {
            check("獸人：6 秒沒挨打就消退", near(ClassAbilities.raceDamage(p, RpgService.data(p)), 1.0), "");
            race(p, "ANGEL");
            check("天使：補血 +10%", near(ClassAbilities.healTaken(p), 1.1), "" + ClassAbilities.healTaken(p));
            p.setHealth(p.getMaxHealth());
            raceFoe.discard();
            race(p, raceWas);
        }));
    }

    private static boolean near(double a, double b) { return Math.abs(a - b) < 0.02; }

    private static void race(ServerPlayer p, String id) {
        RpgService.data(p).setRace(id);
        AttributeUpdater.reapply(p);
    }

    private static void serverChecks(ServerPlayer p, boolean magic, boolean apothic, String cls, String other, String stat, String otherStat) {
        p.getInventory().clearContent();
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
        RpgService.data(p).setRace("DWARF");
        if (stat.equals("DEX")) {
            set(p, "WARRIOR", null, 0);
            float base = arrowDamage(p, 40);
            set(p, "WARRIOR", "DEX", 40);
            float dex = arrowDamage(p, 40);
            set(p, "ARCHER", "DEX", 40);
            float archer = arrowDamage(p, 40);
            check("靈巧增加遠程傷害", dex > base * 1.3, base + " → " + dex);
            check("弓箭手特色增加遠程傷害", archer > dex * 1.02, dex + " → " + archer);
        }

        life(p, "FARMER", 0);
        int normal = harvest(p, 200);
        life(p, "FARMER", 25);
        int farmer = harvest(p, 200);
        check("農夫雙倍收成", normal < 225 && farmer > normal + 15 && farmer < 300, normal + " → " + farmer);

        RpgService.data(p).setLevel(15);
        set(p, "WARRIOR", null, 0);
        double armor = p.getAttributeValue(Attributes.ARMOR);
        set(p, "PRIEST", null, 0);
        double after = p.getAttributeValue(Attributes.ARMOR);
        check("職業特色不會殘留", Math.abs(armor - after - 1.95) < 1e-6, armor + " → " + after);

        if (!apothic) {
            set(p, "WARRIOR", "AGI", 100);
            Zombie attacker = EntityType.ZOMBIE.create(p.serverLevel());
            attacker.setPos(p.position());
            int dodged = 0;
            for (int i = 0; i < 400; i++) {
                p.setHealth(p.getMaxHealth());
                p.invulnerableTime = 0;
                if (!p.hurt(p.damageSources().mobAttack(attacker), 1)) dodged++;
            }
            check("內建閃避 (應約 15%)", dodged > 35 && dodged < 95, dodged + "/400");
        }

        // 模組增減後的舊存檔轉換
        RpgSetting setting = RpgSetting.get();
        for (String old : List.of("MAGE", "ARCHER", "GUNNER")) {
            set(p, old, "INT", 7);
            RpgService.data(p).setStat("DEX", 5);
            RpgService.data(p).setStatusPoints(0);
            RpgService.migrate(p);
            PlayerRpgData d = RpgService.data(p);
            String want = setting.isActiveClass(old) ? old : "NONE";
            int total = d.getStat("INT") + d.getStat("DEX") + d.getStatusPoints();
            boolean statsOk = total == 12 && (setting.isValidStat("INT") || d.getStat("INT") == 0) && d.getStat("DEX") == 5;
            check("模組增減後免費重選 " + old, want.equals(d.getPlayerClass()) && statsOk,
                    d.getPlayerClass() + " 智力 " + d.getStat("INT") + " 靈巧 " + d.getStat("DEX"));
        }

        Zombie z = EntityType.ZOMBIE.create(p.serverLevel());
        z.moveTo(p.getX(), p.getY(), p.getZ() + 4);
        z.setNoAi(true);
        p.serverLevel().addFreshEntity(z);
        MobLevelData m = z.getData(ModAttachments.MOB_DATA);
        check("怪物等級", m.isInitialized() && z.getMaxHealth() > 20, "Lv." + m.getLevel() + " HP " + z.getMaxHealth());
        z.discard();

        set(p, stat.equals("INT") ? "WARRIOR" : "ARCHER", stat, 40);
        RpgSync.sync(p);
        p.getInventory().add(new ItemStack(Items.ARROW, 16));
        p.setInvulnerable(true);
    }
}
