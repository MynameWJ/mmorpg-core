package com.mmorpgcore.dev;

import com.mmorpgcore.client.RpgStatusScreen;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.network.PartyPayload;
import com.mmorpgcore.util.RpgRules.XpSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** 四個真實客戶端組隊：S1 是主機兼隊長，S2～S4 依照主機寫的指令檔行動，全部經過真正的介面與網路。 */
final class SquadTest {
    private SquadTest() {}

    private static final Path DIR = Path.of(System.getProperty("mmorpgcore.sync", "."));
    private static final String ME = System.getProperty("mmorpgcore.squad", "S1");
    private static final List<String> OTHERS = List.of("S2", "S3", "S4");
    private static final int PORT = 25573;
    private static final Map<String, Integer> SENT = new HashMap<>();
    private static final Map<String, Double> XP = new HashMap<>();
    private static int next = 1, swings, target, cool;
    private static boolean quit;
    private static Mob mob;
    private static float hp;

    private static void write(String name, String value) {
        try {
            Path tmp = DIR.resolve(name + ".tmp");
            Files.writeString(tmp, value);
            Files.move(tmp, DIR.resolve(name));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String read(String name) {
        try {
            return Files.exists(DIR.resolve(name)) ? Files.readString(DIR.resolve(name)) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void ok(String n, boolean pass, String info) { AutoTest.check(n, pass, info); }

    // ------------------------------------------------------------------ 隊員
    static void guest() {
        AutoTest.await(() -> read("open") != null, 6000, () -> {
            String at = "127.0.0.1:" + PORT;
            ConnectScreen.startConnecting(new TitleScreen(), AutoTest.mc(), ServerAddress.parseString(at), new ServerData("squad", at, ServerData.Type.OTHER), false, null);
        });
        AutoTest.await(SquadTest::obey, 20 * 600, AutoTest::finish);
    }

    private static boolean obey() {
        var mc = AutoTest.mc();
        if (quit) return true;
        if (mc.player == null) return false;
        if (swings > 0) {
            Entity e = mc.level.getEntity(target);
            if (--cool > 0) return false;
            if (e == null || !e.isAlive()) swings = 0;
            else {
                look(e);
                mc.gameMode.attack(mc.player, e);
                mc.player.swing(InteractionHand.MAIN_HAND);
                cool = 14;
                swings--;
            }
            if (swings == 0) ack("done");
            return false;
        }
        if (walking) fight(mc);
        String c = read("cmd_" + ME + "_" + next);
        if (c == null) return false;
        String[] w = c.split(" ");
        switch (w[0]) {
            case "attack" -> { target = Integer.parseInt(w[1]); swings = Integer.parseInt(w[2]); cool = 3; }
            case "screen" -> { mc.setScreen(new RpgStatusScreen()); ack("ok"); }
            case "close" -> { mc.setScreen(null); ack("ok"); }
            case "press" -> {
                boolean hit = mc.screen instanceof RpgStatusScreen s && s.press(w[1]);
                if (!hit) System.out.println("[點不到] " + w[1] + " 目前畫面 " + (mc.screen == null ? "無" : mc.screen.getClass().getName()) + " 視窗有焦點 " + mc.isWindowActive());
                ack(String.valueOf(hit));
            }
            case "shot" -> { AutoTest.shot(w[1]); ack("ok"); }
            case "relog" -> {
                ack("ok");
                mc.level.disconnect();
                mc.disconnect(new TitleScreen());
                String at = "127.0.0.1:" + PORT;
                ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(at), new ServerData("squad", at, ServerData.Type.OTHER), false, null);
            }
            case "tab" -> { mc.options.keyPlayerList.setDown(w[1].equals("on")); ack("ok"); }
            case "walk" -> { walking = w[1].equals("on"); if (!walking) mc.options.keyUp.setDown(false); ack("ok"); }
            case "respawn" -> { mc.player.respawn(); mc.setScreen(null); ack("ok"); }
            case "report" -> {
                PartyPayload p = PartyPayload.current;
                ack(p.members().size() + ";" + p.inviter() + ";" + p.friendlyFire() + ";" + Math.round(p.bonus() * 100) + ";" + p.boss().hits().size());
            }
            default -> { ack("bye"); quit = true; }
        }
        return false;
    }

    private static boolean walking;

    /** 自動走向最近的怪物並揮劍，走的是真正的移動與攻擊封包。 */
    private static void fight(net.minecraft.client.Minecraft mc) {
        Mob best = null;
        for (Entity e : mc.level.entitiesForRendering()) if (e instanceof net.minecraft.world.entity.monster.Enemy && e instanceof Mob m && m.isAlive() && (best == null || m.distanceTo(mc.player) < best.distanceTo(mc.player))) best = m;
        if (best == null || !mc.player.isAlive()) { mc.options.keyUp.setDown(false); return; }
        look(best);
        mc.options.keyUp.setDown(best.distanceTo(mc.player) > 2.6);
        if (best.distanceTo(mc.player) < 3.2 && mc.player.getAttackStrengthScale(0) >= 1) {
            mc.gameMode.attack(mc.player, best);
            mc.player.swing(InteractionHand.MAIN_HAND);
        }
    }

    private static void ack(String value) { write("ack_" + ME + "_" + next++, value); }

    private static void look(Entity e) {
        var p = AutoTest.mc().player;
        Vec3 d = e.getBoundingBox().getCenter().subtract(p.getEyePosition());
        p.setYRot((float) -Math.toDegrees(Math.atan2(d.x, d.z)));
        p.setXRot((float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
    }

    // ------------------------------------------------------------------ 主機
    private static void order(String who, String cmd) { write("cmd_" + who + "_" + SENT.merge(who, 1, Integer::sum), cmd); }
    private static String reply(String who) { return read("ack_" + who + "_" + SENT.getOrDefault(who, 0)); }

    /** 等前面的指令都做完再執行。 */
    private static void then(int wait, Runnable r) {
        AutoTest.await(() -> OTHERS.stream().allMatch(o -> SENT.getOrDefault(o, 0) == 0 || reply(o) != null), 600, () -> {
            for (String o : OTHERS) if (SENT.getOrDefault(o, 0) > 0 && reply(o) == null) ok(o + " 沒有回應", false, "第 " + SENT.get(o) + " 個指令");
        });
        AutoTest.step(wait, r);
    }

    private static void all(String cmd) { OTHERS.forEach(o -> order(o, cmd)); }
    private static ServerPlayer get(ServerPlayer h, String name) { return h.server.getPlayerList().getPlayerByName(name); }
    private static void press(String id) { ok("隊長點 " + id, AutoTest.mc().screen instanceof RpgStatusScreen r && r.press(id), ""); }

    private static void reset(ServerPlayer h) {
        for (ServerPlayer p : h.server.getPlayerList().getPlayers()) {
            RpgService.data(p).setLevel(30);
            RpgService.data(p).setXp(0);
            p.setHealth(p.getMaxHealth());
        }
    }

    private static void zombie(ServerPlayer h, EntityType<? extends Mob> type, float health) {
        mob = AutoTest.spawn(h, type, 30);
        mob.setNoAi(true);
        mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        Vec3 c = home;
        mob.moveTo(c.x, c.y, c.z);
        if (health > 0) mob.setHealth(health);
    }

    /** 站在怪物四周，每個人都打得到，也不會擋到別人。 */
    private static void circle(ServerPlayer h) {
        double[][] at = {{2.2, 0}, {-2.2, 0}, {0, 2.2}, {0, -2.2}};
        int i = 0;
        for (String n : List.of("S1", "S2", "S3", "S4")) {
            ServerPlayer p = get(h, n);
            p.teleportTo(h.server.overworld(), home.x + at[i][0], home.y, home.z + at[i][1], 0, 0);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
            i++;
        }
    }

    private static Vec3 home;

    /** 這個人拿到幾倍的單刷經驗。 */
    private static double part(ServerPlayer h, String who) {
        ServerPlayer p = get(h, who);
        double solo = RpgSetting.get().combatXp(20, 30, 30) * ConfigManager.mob().tierDef(EntityType.ZOMBIE).xp()
                * RpgSetting.get().classMultiplier(RpgService.data(p).getPlayerClass(), XpSource.COMBAT);
        return RpgService.data(p).getXp() / solo / 1.1; // 人類種族多 10%
    }

    private static String parts(ServerPlayer h) {
        StringBuilder sb = new StringBuilder();
        for (String n : List.of("S1", "S2", "S3", "S4")) sb.append(n).append(String.format(Locale.ROOT, " %.0f%%　", part(h, n) * 100));
        return sb.toString();
    }

    private static boolean near(double a, double b) { return Math.abs(a - b) < 0.04; }

    private static void server(int wait, Consumer<ServerPlayer> c) { then(wait, () -> AutoTest.srv(x -> c.accept(get(x, "S1")))); }

    static void host() {
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            AutoTest.flatten(p);
            for (String c : List.of("gamerule doMobSpawning false", "kill @e[type=minecraft:slime]", "gamerule naturalRegeneration false", "gamerule doImmediateRespawn true", "time set 18000")) AutoTest.cmd(p, c);
            home = new Vec3(p.getBlockX() + 0.5, p.getBlockY(), p.getBlockZ() + 0.5);
            p.server.setUsesAuthentication(false);
            p.server.setPvpAllowed(true);
        }));
        AutoTest.step(5, () -> {
            AutoTest.mc().getSingleplayerServer().publishServer(GameType.SURVIVAL, false, PORT);
            write("open", "1");
        });
        AutoTest.await(() -> AutoTest.mc().getSingleplayerServer().getPlayerList().getPlayerCount() == 4, 3000, () ->
                ok("四個客戶端同時在線", AutoTest.mc().getSingleplayerServer().getPlayerList().getPlayerCount() == 4,
                        String.join("、", AutoTest.mc().getSingleplayerServer().getPlayerNames())));
        server(60, h -> {
            for (ServerPlayer p : h.server.getPlayerList().getPlayers()) {
                AutoTest.set(p, "WARRIOR", "STR", 5);
                RpgService.data(p).setRace("HUMAN");
                com.mmorpgcore.util.AttributeUpdater.reapply(p);
                com.mmorpgcore.util.RpgSync.sync(p);
            }
            reset(h);
            circle(h);
        });
        // ---- 邀請與接受，全部用介面 ----
        AutoTest.step(20, () -> AutoTest.mc().setScreen(new RpgStatusScreen()));
        AutoTest.step(5, () -> press("tab_PARTY"));
        for (String o : OTHERS) AutoTest.step(10, () -> press("party_invite_" + o));
        then(20, () -> { AutoTest.shot("squad_invite"); all("report"); });
        then(1, () -> {
            for (String o : OTHERS) ok(o + " 收到邀請", reply(o).contains(";S1;"), reply(o));
            all("screen");
        });
        then(5, () -> all("press tab_PARTY"));
        then(5, () -> order("S3", "shot squad_invited"));
        then(5, () -> all("press party_accept"));
        then(30, () -> all("report"));
        then(1, () -> {
            for (String o : OTHERS) ok(o + " 加入後看到 4 人與 +60%", reply(o).equals("4;;false;60;0"), reply(o));
            AutoTest.shot("squad_members");
            order("S2", "shot squad_members_guest");
        });
        // ---- 遊戲畫面左上角的隊友血量、TAB 名單的等級 ----
        server(5, h -> { get(h, "S2").setHealth(7); get(h, "S3").setHealth(14); all("close"); });
        AutoTest.step(5, () -> AutoTest.mc().setScreen(null));
        AutoTest.step(25, () -> { AutoTest.shot("squad_hud"); AutoTest.mc().options.keyPlayerList.setDown(true); });
        AutoTest.step(10, () -> {
            AutoTest.shot("squad_tab");
            AutoTest.mc().options.keyPlayerList.setDown(false);
            int named = 0;
            for (var i : AutoTest.mc().getConnection().getOnlinePlayers()) if (i.getTabListDisplayName() != null && i.getTabListDisplayName().getString().replaceAll("§.", "").matches("Lv\\.30 (戰士|刺客|守護者|弓箭手|法師|神槍手|牧師) .*")) named++;
            ok("TAB 名單顯示等級與職業", named == 4, named + " 人");
            for (var m : PartyPayload.current.members()) if (m.name().equals("S2")) ok("隊友血量與等級同步", Math.abs(m.health() * m.maxHealth() - 7) < 1.1 && m.level() == 30, m.toString());
            AutoTest.mc().setScreen(new RpgStatusScreen());
        });
        AutoTest.step(5, () -> press("tab_PARTY"));
        // ---- 踢人、再邀請 ----
        then(5, () -> press("party_kick_S4"));
        then(30, () -> order("S4", "report"));
        then(1, () -> { ok("S4 被踢出後沒有隊伍", reply("S4").startsWith("0;"), reply("S4")); press("party_invite_S4"); });
        then(10, () -> order("S4", "screen"));
        then(10, () -> order("S4", "press tab_PARTY"));
        then(10, () -> order("S4", "press party_accept"));
        then(20, () -> { ok("重新加入", PartyPayload.current.members().size() == 4, ""); all("close"); });
        // ---- 友傷：S2 用自己的客戶端砍 S3 ----
        server(10, h -> {
            ServerPlayer s2 = get(h, "S2"), s3 = get(h, "S3");
            s2.teleportTo(home.x + 1.5, home.y, home.z);
            s3.teleportTo(home.x - 0.5, home.y, home.z);
            hp = s3.getHealth();
            order("S2", "attack " + s3.getId() + " 2");
        });
        server(10, h -> {
            ok("友傷關閉：S2 砍 S3 沒有扣血", get(h, "S3").getHealth() == hp, hp + " → " + get(h, "S3").getHealth());
        });
        then(1, () -> press("party_fire"));
        server(30, h -> order("S2", "attack " + get(h, "S3").getId() + " 1"));
        server(10, h -> ok("隊長打開友傷後打得到", get(h, "S3").getHealth() < hp, hp + " → " + get(h, "S3").getHealth()));
        then(1, () -> press("party_fire"));
        // ---- 小怪：S2 一個人打，S3 在旁邊，S4 在地獄 ----
        server(30, h -> {
            circle(h);
            reset(h);
            get(h, "S4").teleportTo(h.server.getLevel(Level.NETHER), 0, 100, 0, 0, 0);
            get(h, "S4").setInvulnerable(true);
            zombie(h, EntityType.ZOMBIE, 0);
        });
        server(20, h -> { reset(h); order("S2", "attack " + mob.getId() + " 60"); });
        server(10, h -> ok("S2 打死殭屍：附近 3 人分 (+40%)，地獄的 S4 沒有", !mob.isAlive() && near(part(h, "S2"), 1.4 * (0.5 / 3 + 0.5))
                && near(part(h, "S3"), 1.4 * 0.5 / 3) && near(part(h, "S1"), 1.4 * 0.5 / 3) && part(h, "S4") == 0, parts(h)));
        // ---- 隊長切換分法、轉讓隊長 ----
        then(1, () -> press("party_share"));
        server(20, h -> { circle(h); zombie(h, EntityType.ZOMBIE, 0); reset(h); order("S2", "attack " + mob.getId() + " 60"); });
        server(10, h -> ok("平均分：4 人附近各拿 1/4 的 160%", !mob.isAlive() && OTHERS.stream().allMatch(o -> near(part(h, o), 0.4)) && near(part(h, "S1"), 0.4), parts(h)));
        then(1, () -> press("party_share"));
        server(20, h -> { zombie(h, EntityType.ZOMBIE, 0); reset(h); order("S2", "attack " + mob.getId() + " 60"); });
        server(10, h -> ok("看傷害：只有 S2 拿到，其他人 0", !mob.isAlive() && near(part(h, "S2"), 1.6) && part(h, "S3") == 0 && part(h, "S1") == 0, parts(h)));
        then(1, () -> press("party_share"));
        then(20, () -> press("party_leader_S2"));
        then(20, () -> {
            ok("轉讓後 S2 是隊長，原隊長不能踢人", PartyPayload.current.members().get(0).name().equals("S2") && PartyPayload.current.even() == 50
                    && AutoTest.mc().screen instanceof RpgStatusScreen r && !r.press("party_kick_S3"), "");
            order("S2", "screen");
        });
        then(5, () -> { order("S2", "press party_leader_S1"); });
        then(20, () -> { ok("S2 用介面還給 S1", PartyPayload.current.members().get(0).name().equals("S1"), reply("S2")); order("S2", "close"); });
        // ---- S3 打過之後死掉、重生在遠方，S2 才打死 ----
        server(5, h -> {
            circle(h);
            zombie(h, EntityType.ZOMBIE, 0);
            AutoTest.cmd(h, "spawnpoint S3 " + (int) (home.x + 300) + " " + (int) home.y + " " + (int) home.z);
        });
        server(20, h -> { reset(h); hp = mob.getHealth(); order("S3", "attack " + mob.getId() + " 3"); });
        server(5, h -> {
            hp = (hp - mob.getHealth()) / mob.getMaxHealth();
            AutoTest.cmd(h, "kill S3");
        });
        AutoTest.step(20, () -> order("S3", "respawn"));
        server(30, h -> {
            ServerPlayer s3 = get(h, "S3");
            ok("S3 死後重生在遠方", s3.isAlive() && s3.distanceTo(mob) > 100, String.format(Locale.ROOT, "離怪 %.0f 格，死前打了 %.0f%%", s3.distanceTo(mob), hp * 100));
            order("S2", "attack " + mob.getId() + " 60");
        });
        server(10, h -> ok("S3 死掉跑回來的路上照樣分到經驗", !mob.isAlive() && hp > 0.05 && near(part(h, "S3"), 1.6 * (0.125 + 0.5 * hp)), parts(h)));
        // ---- Boss：四個人一起打 ----
        server(5, h -> {
            circle(h);
            get(h, "S4").setInvulnerable(false);
            zombie(h, EntityType.WARDEN, 0);
        });
        server(20, h -> {
            reset(h);
            order("S2", "attack " + mob.getId() + " 12");
        });
        // 輪流打：同時砍會被原版的受擊無敵時間擋掉
        server(10, h -> order("S3", "attack " + mob.getId() + " 8"));
        server(10, h -> order("S4", "attack " + mob.getId() + " 4"));
        server(10, h -> { mob.setHealth(1); order("S2", "attack " + mob.getId() + " 3"); });
        server(30, h -> ok("Boss 死後四人都有經驗 (主機沒動手也有)", !mob.isAlive() && part(h, "S1") > 0 && part(h, "S2") > part(h, "S3") && part(h, "S3") > part(h, "S4") && part(h, "S4") > part(h, "S1"), parts(h)));
        then(1, () -> { all("report"); });
        then(1, () -> {
            for (String o : OTHERS) ok(o + " 看得到 Boss 傷害表 3 人", reply(o).endsWith(";3"), reply(o));
            var hits = PartyPayload.current.boss().hits();
            ok("傷害排名 S2 > S3 > S4", hits.size() == 3 && hits.get(0).name().equals("S2") && hits.get(1).name().equals("S3") && hits.get(2).name().equals("S4"), hits.toString());
            press("party_view_1");
            all("screen");
        });
        AutoTest.step(5, () -> { AutoTest.shot("squad_totals"); press("party_view_2"); });
        AutoTest.step(5, () -> AutoTest.shot("squad_boss"));
        then(3, () -> order("S3", "press party_leave"));
        then(1, () -> press("party_view_0"));
        AutoTest.step(5, () -> press("party_disband"));
        AutoTest.step(20, () -> ok("解散後沒有隊伍", PartyPayload.current.members().isEmpty(), ""));
        then(1, () -> all("quit"));
        then(20, AutoTest::finish);
    }
}
