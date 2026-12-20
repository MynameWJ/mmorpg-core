package com.mmorpgcore.dev;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.client.RpgStatusScreen;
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

    private static Minecraft mc() { return Minecraft.getInstance(); }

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

    private static void srv(Consumer<ServerPlayer> c) {
        var s = mc().getSingleplayerServer();
        s.executeBlocking(() -> c.accept(s.getPlayerList().getPlayers().get(0)));
    }

    private static void check(String n, boolean ok, String info) {
        String l = (ok ? "PASS " : "FAIL ") + n + "  " + info;
        OUT.add(l);
        LogUtils.getLogger().info("[RPG測試] {}", l);
    }

    private static void step(int wait, Runnable r) { STEPS.add(new Step(wait, () -> true, r)); }
    private static void when(BooleanSupplier u, Runnable r) { STEPS.add(new Step(3, u, r)); }
    private static void shot(String n) { Screenshot.grab(mc().gameDirectory, n + ".png", mc().getMainRenderTarget(), c -> {}); }
    private static PlayerRpgData cd() { return mc().player.getData(ModAttachments.PLAYER_DATA); }
    private static void press(String id) { check("點擊 " + id, mc().screen instanceof RpgStatusScreen r && r.press(id), ""); }

    private static void guiScale(int scale) {
        mc().getWindow().setGuiScale(scale);
        mc().screen.resize(mc(), mc().getWindow().getGuiScaledWidth(), mc().getWindow().getGuiScaledHeight());
    }

    private static void set(ServerPlayer p, String cls, String stat, int pts) {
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
        boolean apothic = ModCompat.isLoaded("apothic_attributes");
        String cls = magic ? "MAGE" : "ARCHER";
        String other = magic ? "ARCHER" : "MAGE";
        String stat = magic ? "INT" : "DEX";
        String otherStat = magic ? "DEX" : "INT";
        RpgSetting s = RpgSetting.get();
        List<String> ids = s.stats().stream().map(RpgSetting.StatDef::id).toList();
        check("模式偵測", s.magicMode() == magic, "魔法模組=" + magic + " Apothic=" + apothic);
        check("職業二選一", s.activeClasses().contains(cls) && !s.activeClasses().contains(other), s.activeClasses().toString());
        check("屬性二選一", ids.contains(stat) && !ids.contains(otherStat), ids.toString());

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
            check("拉弓速度", magic ? Math.abs(ratio - 1) < 0.1 : ratio > 1.35 && ratio < 1.65, used + " / " + real + " tick");
        }));
        step(1, () -> mc().options.keyUse.setDown(false));
        step(10, () -> srv(p -> check("放開後射出箭", p.getInventory().countItem(Items.ARROW) == 15, "剩 " + p.getInventory().countItem(Items.ARROW))));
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

    private static void serverChecks(ServerPlayer p, boolean magic, boolean apothic, String cls, String other, String stat, String otherStat) {
        p.getInventory().clearContent();
        p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
        RpgService.data(p).setRace("DWARF");
        if (!magic) {
            set(p, "FARMER", null, 0);
            float base = arrowDamage(p, 40);
            set(p, "FARMER", "DEX", 20);
            float dex = arrowDamage(p, 40);
            set(p, "ARCHER", "DEX", 20);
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
            check("內建閃避 (應約 30%)", dodged > 80 && dodged < 165, dodged + "/400");
        }

        // 模組增減後的舊存檔轉換
        set(p, other, otherStat, 7);
        RpgService.migrateMode(p);
        PlayerRpgData d = RpgService.data(p);
        check("舊角色自動轉換", cls.equals(d.getPlayerClass()) && d.getStat(stat) == 7 && d.getStat(otherStat) == 0,
                d.getPlayerClass() + " " + stat + "=" + d.getStat(stat));

        Zombie z = EntityType.ZOMBIE.create(p.serverLevel());
        z.moveTo(p.getX(), p.getY(), p.getZ() + 4);
        z.setNoAi(true);
        p.serverLevel().addFreshEntity(z);
        MobLevelData m = z.getData(ModAttachments.MOB_DATA);
        check("怪物等級", m.isInitialized() && z.getMaxHealth() > 20, "Lv." + m.getLevel() + " HP " + z.getMaxHealth());
        z.discard();

        set(p, magic ? "MINER" : "ARCHER", stat, 40);
        RpgSync.sync(p);
        p.getInventory().add(new ItemStack(Items.ARROW, 16));
        p.setInvulnerable(true);
    }
}
