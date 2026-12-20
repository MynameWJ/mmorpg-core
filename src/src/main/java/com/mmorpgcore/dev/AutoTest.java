package com.mmorpgcore.dev;

import com.mmorpgcore.MmorpgCore;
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
import com.mmorpgcore.data.MobLevelData;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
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

    private record Step(int delay, BooleanSupplier until, Runnable run) {}

    private static final boolean ON = Boolean.getBoolean("mmorpgcore.autotest");
    private static final List<Step> STEPS = new ArrayList<>();
    private static final List<String> OUT = new ArrayList<>();
    private static int phase, at, ticks, idle, drawStart, drawUsed;

    static Minecraft mc() { return Minecraft.getInstance(); }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!ON) return;
        Minecraft mc = mc();
        if (phase == 0) {
            if (mc.getOverlay() != null) return;
            if (!(mc.screen instanceof TitleScreen)) {
                if (++idle > 60) { mc.setScreen(new TitleScreen()); idle = 0; }
                return;
            }
            phase = 1;
            idle = 0;
            mc.options.pauseOnLostFocus = false;
            LevelSettings ls = new LevelSettings("rpgtest", GameType.SURVIVAL, false, Difficulty.NORMAL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel("rpgtest", ls, new WorldOptions(1L, false, false),
                    r -> r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(), mc.screen);
        } else if (phase == 1) {
            if (mc.player == null || mc.getSingleplayerServer() == null || mc.screen != null || ++idle < 80) return;
            phase = 2;
            script();
        } else if (at < STEPS.size()) {
            Step s = STEPS.get(at);
            if (++ticks < s.delay || !s.until.getAsBoolean() && ticks < s.delay + 200) return;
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

    static void srv(Consumer<ServerPlayer> c) {
        var s = mc().getSingleplayerServer();
        s.executeBlocking(() -> c.accept(s.getPlayerList().getPlayers().get(0)));
    }

    static void check(String n, boolean ok, String info) {
        String l = (ok ? "PASS " : "FAIL ") + n + "  " + info;
        OUT.add(l);
        LogUtils.getLogger().info("[RPG測試] {}", l);
    }

    static void step(int wait, Runnable r) { STEPS.add(new Step(wait, () -> true, r)); }
    static void when(BooleanSupplier u, Runnable r) { STEPS.add(new Step(3, u, r)); }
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
        d.resetStats();
        if (stat != null) d.setStat(stat, pts);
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
        String other = gun || magic ? "ARCHER" : "MAGE";
        String stat = magic && !gun ? "INT" : "DEX";
        String otherStat = stat.equals("INT") ? "DEX" : "INT";
        RpgSetting s = RpgSetting.get();
        List<String> ids = s.stats().stream().map(RpgSetting.StatDef::id).toList();
        check("模式偵測", s.magicMode() == magic && s.gunMode() == gun, s.modeName() + " Apothic=" + apothic);
        List<String> special = s.activeClasses().stream().filter(List.of("MAGE", "ARCHER", "GUNNER")::contains).toList();
        check("職業組合", special.equals(magic && gun ? List.of("MAGE", "GUNNER") : List.of(cls)), s.activeClasses().toString());
        check("屬性組合", ids.contains("DEX") == (gun || !magic) && ids.contains("INT") == magic, ids.toString());

        step(5, () -> {
            srv(p -> {
                GameRules r = p.serverLevel().getGameRules();
                r.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, p.server);
                r.getRule(GameRules.RULE_DAYLIGHT).set(false, p.server);
                p.serverLevel().setDayTime(6000);
            });
            shot("01_hud_new");
            mc().setScreen(new RpgStatusScreen());
        });
        step(10, () -> {
            shot("02_create_empty");
            PacketDistributor.sendToServer(new SelectIdentityPayload("ELF", other));
        });
        step(10, () -> {
            check("伺服器拒絕未開放職業", !cd().hasIdentity(), other);
            press("ELF");
            press(cls);
        });
        step(10, () -> { shot("03_create_picked"); press("confirm"); });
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
            d.addProficiencyExp("CRAFT_LIFE", 120);
            RpgService.addRawXp(p, 700);
            RpgSync.sync(p);
        }));
        when(() -> cd().getLevel() == 20, () -> check("等級同步", cd().getLevel() == 20, ""));
        step(5, () -> {
            shot("04_stats");
            for (int i = 0; i < 3; i++) press("plus_" + stat);
            press("plus_VIT");
        });
        step(5, () -> press("minus_" + stat));
        step(10, () -> {
            shot("05_stats_pending");
            check("未確認前不會扣點", cd().getStatusPoints() == 57, "" + cd().getStatusPoints());
            press("apply");
        });
        when(() -> cd().getStatusPoints() == 54, () -> check("確認配點", cd().getStat(stat) == 2 && cd().getStat("VIT") == 1
                && cd().getStatusPoints() == 54, "剩 " + cd().getStatusPoints()));
        step(10, () -> { shot("06_stats_applied"); press("tab_PROFS"); });
        step(10, () -> { shot("07_profs"); press("tab_TALENT"); });
        step(10, () -> { shot("08_talent"); press("tab_FOOD"); });
        step(10, () -> { shot("09_food"); press("tab_STATS"); guiScale(4); });
        step(10, () -> { shot("10_small_window"); guiScale(3); mc().setScreen(null); });
        step(20, () -> shot("11_hud"));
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
        step(10, () -> {
            long fail = OUT.stream().filter(l -> l.startsWith("FAIL")).count();
            OUT.add("合計 " + OUT.size() + " 項，失敗 " + fail);
            try {
                Files.write(mc().gameDirectory.toPath().resolve("test-report.txt"), OUT);
            } catch (Exception e) {
                LogUtils.getLogger().error("[RPG測試] 無法寫入報告", e);
            }
            mc().stop();
        });
    }

    // ------------------------------------------------------------------ 平衡實測
    private static final int[] LEVELS = {1, 20, 40, 60};
    /** 各等級的參考裝備：護甲材質、劍、鋒利、保護、熟練度 (與 balance/sim.py 相同的假設)。 */
    private static final String[] MATERIAL = {null, "iron", "diamond", "netherite"};
    private static final int[] PROTECTION = {0, 0, 2, 3};
    private static final int[] SHARPNESS = {0, 0, 2, 5};
    private static final int[] PROF = {0, 15, 24, 30};
    private static final double[][] START = new double[1][];

    private static Holder<Enchantment> ench(ServerPlayer p, ResourceKey<Enchantment> key) {
        return p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key);
    }

    private static Item item(String name) { return BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(name)); }

    private static void equip(ServerPlayer p, int i) {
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
        d.setLevel(rpg ? LEVELS[i] : 1);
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
            MobScaling.apply(mob, level, ConfigManager.mob());
        }
        mob.setHealth(mob.getMaxHealth());
        return mob;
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
            })));
        }
        step(2, () -> srv(p -> {
            equip(p, 0);
            build(p, 0, false);
        }));
        step(6, () -> srv(AutoTest::ruleChecks));
        step(2, () -> srv(AutoTest::commandChecks));
        step(5, () -> {
            mc().gui.getChat().clearMessages(true);
            mc().setScreen(null);
            srv(p -> { cmd(p, "rpg admin"); cmd(p, "rpg admin difficulty"); });
        });
        step(5, () -> mc().setScreen(new ChatScreen("/rpg admin ")));
        step(10, () -> { shot("12_admin"); mc().setScreen(null); });
    }

    private static void report(ServerPlayer p, int i, String name, EntityType<? extends Mob> type, float base,
                               double[] ref, double target, boolean apothic) {
        double[] r = fight(p, type, LEVELS[i], base);
        double index = 0.8 * Math.sqrt(r[0] / ref[0] * r[1] / ref[1]);
        double tol = apothic ? 0.15 : 0.25;
        check("平衡 Lv." + LEVELS[i] + " " + name, Math.abs(index / target - 1) <= tol,
                String.format("強度 %.2f (目標 %.1f)　擊殺 %.1f 秒　每擊 %.0f%% 血", index, target, r[0], r[1] * 100));
    }

    private static void ruleChecks(ServerPlayer p) {
        Mob mob = spawn(p, EntityType.ZOMBIE, 1);
        MobLevelData m = mob.getData(ModAttachments.MOB_DATA);
        double out1 = dealt(p, mob, 80, true), in1 = taken(p, mob, 3, 40, true);
        m.setLevel(11);
        double out11 = dealt(p, mob, 80, true), in11 = taken(p, mob, 3, 40, true);
        check("等壓：1 級打 11 級 -15% / +15%", Math.abs(out11 / out1 - 0.85) < 0.005 && Math.abs(in11 / in1 - 1.15) < 0.005,
                String.format("打出 x%.3f　承受 x%.3f", out11 / out1, in11 / in1));
        RpgService.data(p).setLevel(11);
        double outSame = dealt(p, mob, 80, true), inSame = taken(p, mob, 3, 40, true);
        check("等壓：同一隻怪，11 級隊友不受影響", Math.abs(outSame / out1 - 1) < 0.005 && Math.abs(inSame / in1 - 1) < 0.005,
                String.format("x%.3f / x%.3f", outSame / out1, inSame / in1));
        m.setLevel(1);
        double outLow = dealt(p, mob, 80, true), inLow = taken(p, mob, 3, 40, true);
        check("等壓：11 級打 1 級沒有壓制", Math.abs(outLow / out1 - 1) < 0.005 && Math.abs(inLow / in1 - 1) < 0.005,
                String.format("x%.3f / x%.3f", outLow / out1, inLow / in1));
        double capped = taken(p, mob, 500, 1) / p.getMaxHealth();
        check("單次傷害上限 70%", Math.abs(capped - 0.7) < 0.01, String.format("%.2f", capped));

        Arrow arrow = new Arrow(p.serverLevel(), mob, new ItemStack(Items.ARROW), new ItemStack(Items.BOW));
        double least = Double.MAX_VALUE;
        for (int i = 0; i < 40; i++) {
            p.setHealth(p.getMaxHealth());
            p.invulnerableTime = 0;
            p.hurt(p.damageSources().arrow(arrow, mob), 4);
            least = Math.min(least, p.getMaxHealth() - p.getHealth());
        }
        check("怪物的箭也有強度加成", Math.abs(least - 5) < 0.05, "4 → " + least);
        mob.discard();

        Mob boss = spawn(p, EntityType.WARDEN, 60);
        double guard = boss.getData(ModAttachments.MOB_DATA).getGuard();
        check("Boss 血量超過 1024 改用減傷補足", boss.getMaxHealth() == 1024 && guard > 1.5,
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
                && ConfigManager.view(true).getInt("general", "balance_version", 0) == 2, "");

        Path file = ConfigManager.dir().resolve("mob_setting.toml");
        try {
            String text = Files.readString(file);
            check("存檔後保留中文說明", text.contains("等級壓制") && text.contains("平衡版本"), "");
            Files.writeString(file, text.replace("suppression_per_level = 0.015", "suppression_per_level = 0.03"));
            cmd(p, "rpg reload");
            check("/rpg reload 讀到手動修改", Math.abs(ConfigManager.mob().suppression(2, 1) - 0.03) < 1e-6, "");
            Files.writeString(file, text);
        } catch (Exception e) {
            check("設定檔讀寫", false, e.toString());
        }
        cmd(p, "rpg reload");
        check("設定檔全部還原", Math.abs(ConfigManager.mob().suppression(2, 1) - 0.015) < 1e-6 && ConfigManager.mob().minLevel() == 1, "");

        int denied = 0;
        for (String c : List.of("rpg admin difficulty player 5", "rpg reload")) {
            var parsed = p.server.getCommands().getDispatcher().parse(c, p.createCommandSourceStack().withPermission(0));
            if (parsed.getReader().canRead()) denied++;
        }
        check("一般玩家不能用管理指令", denied == 2, "");
    }

    private static void serverChecks(ServerPlayer p, boolean magic, boolean apothic, String cls, String other, String stat, String otherStat) {
        p.getInventory().clearContent();
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
        RpgService.data(p).setRace("DWARF");
        if (stat.equals("DEX")) {
            set(p, "FARMER", null, 0);
            float base = arrowDamage(p, 40);
            set(p, "FARMER", "DEX", 40);
            float dex = arrowDamage(p, 40);
            set(p, "ARCHER", "DEX", 40);
            float archer = arrowDamage(p, 40);
            check("靈巧增加遠程傷害", dex > base * 1.3, base + " → " + dex);
            check("弓箭手特色增加遠程傷害", archer > dex * 1.02, dex + " → " + archer);
        }

        set(p, "MINER", null, 0);
        int normal = harvest(p, 200);
        set(p, "FARMER", null, 0);
        int farmer = harvest(p, 200);
        check("農夫雙倍收成", normal == 200 && farmer > 220 && farmer < 290, normal + " → " + farmer);

        set(p, "CHEF", null, 0);
        p.setHealth(5);
        ItemStack bread = new ItemStack(Items.BREAD);
        EventHooks.onItemUseFinish(p, bread, 0, bread);
        check("廚師進食回血", Math.abs(p.getHealth() - 7) < 0.01, "5 → " + p.getHealth());

        set(p, "WARRIOR", null, 0);
        double armor = p.getAttributeValue(Attributes.ARMOR);
        set(p, "MINER", null, 0);
        double after = p.getAttributeValue(Attributes.ARMOR);
        check("職業特色不會殘留", armor - after == 2, armor + " → " + after);

        if (!apothic) {
            set(p, "MINER", "AGI", 100);
            Zombie attacker = EntityType.ZOMBIE.create(p.serverLevel());
            attacker.setPos(p.position());
            int dodged = 0;
            for (int i = 0; i < 400; i++) {
                p.setHealth(p.getMaxHealth());
                p.invulnerableTime = 0;
                if (!p.hurt(p.damageSources().mobAttack(attacker), 1)) dodged++;
            }
            check("內建閃避 (應約 15%)", dodged > 32 && dodged < 92, dodged + "/400");
        }

        // 模組增減後的舊存檔轉換
        RpgSetting setting = RpgSetting.get();
        for (String old : List.of("MAGE", "ARCHER", "GUNNER")) {
            set(p, old, "INT", 7);
            RpgService.data(p).setStat("DEX", 5);
            RpgService.migrateMode(p);
            PlayerRpgData d = RpgService.data(p);
            String want = setting.isActiveClass(old) ? old : cls;
            int total = d.getStat("INT") + d.getStat("DEX");
            boolean statsOk = total == 12 && (setting.isValidStat("INT") || d.getStat("INT") == 0) && (setting.isValidStat("DEX") || d.getStat("DEX") == 0);
            check("舊角色轉換 " + old, want.equals(d.getPlayerClass()) && statsOk,
                    d.getPlayerClass() + " 智力 " + d.getStat("INT") + " 靈巧 " + d.getStat("DEX"));
        }

        Zombie z = EntityType.ZOMBIE.create(p.serverLevel());
        z.moveTo(p.getX(), p.getY(), p.getZ() + 4);
        z.setNoAi(true);
        p.serverLevel().addFreshEntity(z);
        MobLevelData m = z.getData(ModAttachments.MOB_DATA);
        check("怪物等級", m.isInitialized() && z.getMaxHealth() > 20, "Lv." + m.getLevel() + " HP " + z.getMaxHealth());
        z.discard();

        set(p, stat.equals("INT") ? "MINER" : "ARCHER", stat, 40);
        RpgSync.sync(p);
        p.getInventory().add(new ItemStack(Items.ARROW, 16));
        p.setInvulnerable(true);
    }
}
