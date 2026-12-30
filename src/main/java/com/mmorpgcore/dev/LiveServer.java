package com.mmorpgcore.dev;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.PartyService;
import com.mmorpgcore.logic.RpgService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/** 專用伺服器 + 伺服器備份的玩家檔 + 四個真實客戶端 (live.sh)：登入、重選職業、組隊、打怪、重新登入。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class LiveServer {
    private LiveServer() {}

    /** 測試伺服器沒有限速，自己維持 20 TPS。 */
    private static long last;

    @SubscribeEvent
    public static void tick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post e) {
        if (server == null) return;
        // 等待可能被提早叫醒，所以要等到時間真的到
        for (long left; (left = 50_000_000L - (System.nanoTime() - last)) > 0; ) {
            try { Thread.sleep(left / 1_000_000L, (int) (left % 1_000_000L)); } catch (InterruptedException x) { throw new IllegalStateException(x); }
        }
        last = System.nanoTime();
    }

    /** 每一下玩家受傷都記下來，查死因用。 */
    @SubscribeEvent
    public static void hurt(net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post e) {
        if (server == null || !(e.getEntity() instanceof ServerPlayer x)) return;
        var by = e.getSource().getEntity();
        var md = by instanceof Mob m ? m.getData(com.mmorpgcore.data.ModAttachments.MOB_DATA) : null;
        System.out.printf(Locale.ROOT, "[受傷] t%d %s Lv%d 血%.1f/%.1f 甲%d ← %s %s Lv%s 攻擊力%.1f 原始%.1f 實際%.1f%n", server.getTickCount(), x.getScoreboardName(), RpgService.data(x).getLevel(), x.getHealth(), x.getMaxHealth(), x.getArmorValue(),
                e.getSource().getMsgId(), by == null ? "-" : by.getType().toShortString(), md == null ? "-" : "" + md.getLevel(), by instanceof Mob m && m.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) != null ? m.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE) : 0.0, e.getOriginalDamage(), e.getNewDamage());
    }

    private static final Path DIR = Path.of(System.getProperty("mmorpgcore.sync", "."));
    private static final List<String> WHO = List.of("S1", "S2", "S3", "S4"), CLS = List.of("GUARDIAN", "PRIEST", "WARRIOR", "ARCHER"), JOB = List.of("CHEF", "FARMER", "MINER", "FISHER");
    private static final Map<String, Integer> SENT = new HashMap<>();
    private static MinecraftServer server;
    private static int fails;

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void started(ServerStartedEvent e) {
        if (!"liveserver".equals(System.getProperty("mmorpgcore.scenario"))) return;
        server = e.getServer();
        try { // 測試伺服器預設只收 1 人、不開網路
            var max = net.minecraft.server.players.PlayerList.class.getDeclaredField("maxPlayers");
            max.setAccessible(true);
            max.setInt(server.getPlayerList(), 8);
            server.setUsesAuthentication(false);
            server.setFlightAllowed(true);
            server.getPlayerList().setViewDistance(5);
            server.getPlayerList().setSimulationDistance(5);
            server.getConnection().startTcpServerListener(java.net.InetAddress.getByName("127.0.0.1"), 25573);
        } catch (Exception x) { throw new IllegalStateException(x); }
        Thread t = new Thread(() -> {
            try {
                script();
            } catch (Throwable x) {
                x.printStackTrace();
                ok("例外", false, x.toString());
            }
            WHO.forEach(w -> order(w, "quit"));
            sleep(3000);
            say("結束，失敗 " + fails);
            Runtime.getRuntime().halt(0); // 一次性的測試世界
        }, "live-test");
        t.setDaemon(true);
        t.start();
    }

    private static void say(String s) { System.out.println("[連線測試] " + s); }
    private static void ok(String n, boolean pass, String info) { if (!pass) fails++; say((pass ? "PASS " : "FAIL ") + n + "  " + info); }
    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { throw new IllegalStateException(e); } }
    private static <T> T on(Supplier<T> s) { return server.submit(s).join(); }
    private static void run(Runnable r) { server.submit(r).join(); }
    private static ServerPlayer p(String n) { return server.getPlayerList().getPlayerByName(n); }
    private static void cmd(String c) { run(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), c)); }

    private static boolean until(int seconds, BooleanSupplier b) {
        for (int i = 0; i < seconds * 5; i++) {
            if (on(b::getAsBoolean)) return true;
            sleep(200);
        }
        return false;
    }

    private static void write(String name, String value) {
        try {
            Path tmp = DIR.resolve(name + ".tmp");
            Files.writeString(tmp, value);
            Files.move(tmp, DIR.resolve(name));
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    private static void order(String who, String cmd) { write("cmd_" + who + "_" + SENT.merge(who, 1, Integer::sum), cmd); }

    /** 下指令並等回覆。 */
    private static String waited = "";

    /** 伺服器忙的時候畫面會晚一點才換頁：等按鈕出現再點，最多 15 秒。 */
    private static boolean pressWhenShown(String who, String order) throws Exception {
        long t = System.currentTimeMillis();
        boolean hit;
        while (!(hit = ask(who, order).equals("true")) && System.currentTimeMillis() - t < 15000) sleep(300);
        waited = "等畫面 " + (System.currentTimeMillis() - t) + " 毫秒";
        return hit;
    }

    private static String ask(String who, String cmd) {
        order(who, cmd);
        Path f = DIR.resolve("ack_" + who + "_" + SENT.get(who));
        for (int i = 0; i < 300; i++) {
            try { if (Files.exists(f)) return Files.readString(f); } catch (Exception ignored) { }
            sleep(100);
        }
        ok(who + " 沒有回應 " + cmd, false, "");
        return "";
    }

    private static void script() throws Exception {
        for (String c : List.of("gamerule doMobSpawning false", "gamerule doDaylightCycle false", "gamerule doImmediateRespawn true", "gamerule keepInventory true", "gamerule mobGriefing false", "time set 18000")) cmd(c);
        write("open", "1");
        ok("四個客戶端連上專用伺服器", until(300, () -> server.getPlayerList().getPlayerCount() == 4), String.join("、", server.getPlayerNames()));
        sleep(6000);
        int[] points = new int[4], levels = new int[4];
        for (int i = 0; i < 4; i++) {
            PlayerRpgData d = RpgService.data(p(WHO.get(i)));
            int n = i;
            on(() -> { points[n] = d.getStatusPoints(); levels[n] = d.getLevel(); return 0; });
            ok("舊存檔登入 " + WHO.get(i), d.getVersion() == 2 && d.getPlayerClass().equals("NONE") && d.getFocus().equals("NONE") && points[i] == RpgSetting.get().totalPointsForLevel(levels[i]),
                    "食物 " + d.getEatenFoods().size() + " 種，熟練 " + com.mmorpgcore.util.RpgRules.PROFS.stream().map(k -> k + " " + Math.round(d.getProficiencyExp(k)) + " (Lv" + d.getProficiencyLevel(k) + ")").toList() + "，Lv." + levels[i] + " " + d.getRace() + "，退還 " + points[i] + " 點，血 " + p(WHO.get(i)).getMaxHealth());
        }
        ask("S2", "shot live_login");
        // 每個人用介面選主職與副職
        for (int i = 0; i < 4; i++) {
            String w = WHO.get(i);
            ask(w, "screen");
            sleep(700);
            if (i == 0) ask(w, "shot live_reselect");
            if (RpgService.data(p(w)).getRace().equals("NONE")) { // RPG系統升級.bat 會清掉種族
                ok(w + " 重選種族", pressWhenShown(w, "press HUMAN"), waited);
                sleep(300);
                ask(w, "press confirm");
                sleep(500);
            }
            ok(w + " 點主職 " + CLS.get(i), pressWhenShown(w, "press " + CLS.get(i)), waited);
            sleep(300);
            ask(w, "press confirm");
            int n = i;
            sleep(500);
            ok(w + " 點副職 " + JOB.get(i), pressWhenShown(w, "press " + JOB.get(i)), waited);
            sleep(300);
            ask(w, "press confirm");
            ok(w + " 重選完成", until(5, () -> RpgService.data(p(w)).hasIdentity()), RpgService.data(p(w)).getPlayerClass() + "/" + RpgService.data(p(w)).getFocus() + "，" + JOB.get(i) + " Lv." + RpgSetting.get().jobLevel(RpgService.data(p(w)), JOB.get(i)));
            sleep(500);
            ask(w, "press plus_VIT");
            ask(w, "press apply");
            ok(w + " 配點", until(5, () -> RpgService.data(p(w)).getStat("VIT") == 1 && RpgService.data(p(w)).getStatusPoints() == points[n] - 1), "");
        }
        ask("S1", "press tab_CLASS");
        sleep(400);
        ask("S1", "shot live_class");
        ask("S2", "press tab_JOB");
        sleep(400);
        ask("S2", "shot live_job");
        // 集合、組隊
        run(() -> {
            BlockPos c = new BlockPos(0, 250, 0);
            for (BlockPos b : BlockPos.betweenClosed(c.offset(-20, -1, -20), c.offset(20, -1, 20))) server.overworld().setBlockAndUpdate(b, Blocks.SMOOTH_STONE.defaultBlockState());
            for (BlockPos b : BlockPos.betweenClosed(c.offset(-16, 0, -16), c.offset(16, 3, 16))) if (Math.abs(b.getX()) == 16 || Math.abs(b.getZ()) == 16) server.overworld().setBlockAndUpdate(b, Blocks.GLASS.defaultBlockState());
            for (int i = 0; i < 4; i++) {
                ServerPlayer x = p(WHO.get(i));
                x.teleportTo(server.overworld(), i * 2 - 3, 250, -6, 0, 0);
                x.getInventory().clearContent();
                for (String s : List.of("helmet", "chestplate", "leggings", "boots")) {
                    ItemStack a = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace("iron_" + s)));
                    x.setItemSlot(x.getEquipmentSlotForItem(a), a);
                }
                x.getInventory().selected = 0; // 存檔裡選的格子和客戶端不一定一樣
                x.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(0));
                x.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace("iron_sword"))));
                x.setHealth(x.getMaxHealth());
                PlayerRpgData d = RpgService.data(x);
                int pts = d.getStatusPoints();
                d.addStat("VIT", pts / 3);
                d.addStat(i == 3 ? "DEX" : "STR", pts / 2);
                d.setStatusPoints(pts - pts / 3 - pts / 2);
                com.mmorpgcore.util.AttributeUpdater.reapply(x);
                com.mmorpgcore.util.RpgSync.sync(x);
                x.setHealth(x.getMaxHealth());
                if (i > 0) { PartyService.invite(p("S1"), x); PartyService.accept(x); }
            }
        });
        sleep(1500);
        for (String w : WHO) {
            ask(w, "close");
            String r = ask(w, "report");
            ok(w + " 客戶端收到 4 人隊伍", r.startsWith("4;"), r);
        }
        double[] xp = new double[4];
        for (int i = 0; i < 4; i++) xp[i] = RpgService.data(p(WHO.get(i))).getXp() + RpgService.data(p(WHO.get(i))).getLevel() * 1e6;
        wave("小怪 8 隻", 8, false);
        wave("穿鐵裝的怪 6 隻", 6, true);
        boolean gained = true;
        for (int i = 0; i < 4; i++) if (RpgService.data(p(WHO.get(i))).getLevel() < 60) gained &= RpgService.data(p(WHO.get(i))).getXp() + RpgService.data(p(WHO.get(i))).getLevel() * 1e6 > xp[i];
        ok("沒滿級的人都得到經驗", gained, "");
        ask("S3", "tab on");
        sleep(600);
        ask("S3", "shot live_tab");
        ask("S3", "tab off");
        // 死亡重生後能力還在
        double before = on(() -> p("S1").getMaxHealth() * 1.0);
        cmd("kill S1");
        sleep(3000);
        ok("死亡重生：血上限與職業不變", until(5, () -> p("S1").isAlive() && Math.abs(p("S1").getMaxHealth() - before) < 0.01 && RpgService.data(p("S1")).getPlayerClass().equals("GUARDIAN")), before + " → " + p("S1").getMaxHealth());
        // 重新登入
        PlayerRpgData was = on(() -> RpgService.data(p("S2")).copy());
        ask("S2", "relog");
        until(10, () -> server.getPlayerList().getPlayerCount() == 3);
        ok("重新登入", until(60, () -> server.getPlayerList().getPlayerCount() == 4), "");
        sleep(4000);
        PlayerRpgData now = RpgService.data(p("S2"));
        ok("重新登入後資料不變", now.getPlayerClass().equals(was.getPlayerClass()) && now.getFocus().equals(was.getFocus()) && now.getStat("VIT") == was.getStat("VIT") && now.getStatusPoints() == was.getStatusPoints()
                && now.getLifeXp("FARMER") == was.getLifeXp("FARMER"), "點數 " + was.getStatusPoints() + " → " + now.getStatusPoints());
        String r = ask("S2", "report");
        ok("重新登入後還在隊伍裡", r.startsWith("4;"), r);
        ask("S2", "shot live_relog");
    }

    private static void wave(String name, int n, boolean geared) {
        Mob[] mobs = new Mob[n];
        run(() -> {
            for (Mob old : server.overworld().getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(-40, 230, -40, 40, 280, 40))) old.discard();
            for (String w : WHO) {
                p(w).getInventory().selected = 0;
                p(w).connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(0));
            }
            for (int i = 0; i < 4; i++) { ServerPlayer x = p(WHO.get(i)); x.setHealth(x.getMaxHealth()); x.getFoodData().setFoodLevel(18); x.fallDistance = 0; x.teleportTo(server.overworld(), i * 2 - 3, 250, -6, 0, 0); }
            for (int i = 0; i < n; i++) {
                EntityType<? extends Mob> type = i % 3 == 2 ? EntityType.SKELETON : EntityType.ZOMBIE;
                Mob m = mobs[i] = type.create(server.overworld());
                m.moveTo(i * 2 - n, 250, 8, 180, 0);
                m.setPersistenceRequired();
                if (geared) for (String s : List.of("helmet", "chestplate", "leggings", "boots")) {
                    ItemStack a = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace("iron_" + s)));
                    m.setItemSlot(m.getEquipmentSlotForItem(a), a);
                }
                m.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(type == EntityType.SKELETON ? "bow" : geared ? "iron_sword" : "air"))));
                server.overworld().addFreshEntity(m);
                var d = m.getData(com.mmorpgcore.data.ModAttachments.MOB_DATA);
                d.setLevel(26); // 四人等級 22~60，固定用中間值
                d.setBody(0);
                d.markInitialized();
                com.mmorpgcore.logic.MobScaling.apply(m, 26, com.mmorpgcore.config.ConfigManager.mob());
                m.setHealth(m.getMaxHealth());
                m.setTarget(p(WHO.get(i % 4)));
            }
        });
        long t = System.nanoTime();
        int t0 = server.getTickCount();
        for (String w : WHO) order(w, "walk on");
        sleep(3500);
        order("S1", "shot live_fight_" + (geared ? "geared" : "mobs"));
        boolean done = until(90, () -> { for (Mob m : mobs) if (m.isAlive()) return false; return true; });
        StringBuilder s = new StringBuilder();
        for (String w : WHO) s.append(String.format(Locale.ROOT, " %s %.0f/%.0f", w, p(w).getHealth(), p(w).getMaxHealth()));
        ok("組隊打" + name, done, String.format(Locale.ROOT, "%.0f 秒，%.1f TPS，剩餘血量%s", (System.nanoTime() - t) / 1e9, (server.getTickCount() - t0) / ((System.nanoTime() - t) / 1e9), s));
        for (String w : WHO) ask(w, "walk off");
        run(() -> { for (Mob m : mobs) m.discard(); });
        sleep(500);
    }
}
