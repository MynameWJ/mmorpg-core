package com.mmorpgcore.dev;

import com.github.tartaricacid.touhoulittlemaid.entity.passive.EntityMaid;
import com.mmorpgcore.client.AdminScreen;
import com.mmorpgcore.client.RpgStatusScreen;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.MaidService;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.network.AdminEditPayload;
import com.mmorpgcore.util.RpgSync;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.server.LanServerDetection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

/** 兩個遊戲用區域網路連線的測試：一個當主機 (host)、一個當客人 (guest)，用檔案互相通知進度。 */
final class LanTest {
    private LanTest() {}

    private static final int LONG = 1200;
    private static final Path DIR = Path.of(System.getProperty("mmorpgcore.sync", "."));
    private static double xpGuest, xpHost, health;
    private static Mob a, b;
    private static int t0a, t0b, t1a, t1b;
    private static EntityMaid maid;
    private static LanServerDetection.LanServerList lan;
    private static LanServerDetection.LanServerDetector detector;
    private static String address;

    // ------------------------------------------------------------------ 共用
    private static void sig(String name, Object value) {
        try {
            Path tmp = DIR.resolve(name + ".tmp");
            Files.writeString(tmp, String.valueOf(value));
            Files.move(tmp, DIR.resolve(name));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean has(String name) { return Files.exists(DIR.resolve(name)); }

    private static String val(String name) {
        try {
            return Files.readString(DIR.resolve(name));
        } catch (Exception e) {
            return "";
        }
    }

    private static void on(String signal, Runnable r) { AutoTest.await(() -> has(signal), LONG, r); }
    private static void ok(String n, boolean pass, String info) { AutoTest.check(n, pass, info); }
    private static PlayerRpgData me() { return AutoTest.mc().player.getData(ModAttachments.PLAYER_DATA); }
    private static AdminScreen admin() { return AutoTest.mc().screen instanceof AdminScreen s ? s : null; }
    private static void tap(String id) { if (admin() == null || !admin().press(id)) ok("點擊 " + id, false, "找不到"); }
    private static void type(String s) { for (char c : s.toCharArray()) AutoTest.mc().screen.charTyped(c, 0); }
    private static boolean online() { return AutoTest.mc().player != null && AutoTest.mc().level != null && AutoTest.mc().getConnection() != null; }

    private static ServerPlayer guestOf(ServerPlayer host) {
        return host.server.getPlayerList().getPlayers().stream().filter(p -> p != host && p.getGameProfile().getName().equals("Guest")).findFirst().orElse(null);
    }

    private static int count() { return AutoTest.mc().getSingleplayerServer().getPlayerList().getPlayerCount(); }

    private static void both(BiConsumer<ServerPlayer, ServerPlayer> c) {
        AutoTest.srv(h -> {
            ServerPlayer host = h.server.getPlayerList().getPlayerByName("Host");
            c.accept(host, guestOf(host));
        });
    }

    private static void aim(Entity e) {
        var p = AutoTest.mc().player;
        Vec3 d = e.getBoundingBox().getCenter().subtract(p.getEyePosition());
        p.setYRot((float) -Math.toDegrees(Math.atan2(d.x, d.z)));
        p.setXRot((float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
    }

    /** 以玩家自己的客戶端開槍，直到目標死亡。 */
    private static boolean shootAt(int id) {
        Entity e = AutoTest.mc().level.getEntity(id);
        if (!(e instanceof LivingEntity l) || !l.isAlive()) return true;
        aim(e);
        IClientPlayerGunOperator op = IClientPlayerGunOperator.fromLocalPlayer(AutoTest.mc().player);
        switch (op.shoot()) {
            case NEED_BOLT -> op.bolt();
            case NO_AMMO -> op.reload();
            default -> { }
        }
        return false;
    }

    // ------------------------------------------------------------------ 主機
    /** 打一隻怪：主機打 mine、客人打 theirs，最後由主機補刀。回傳 {主機經驗, 客人經驗} 除以單刷經驗。 */
    private static double[] kill(ServerPlayer h, ServerPlayer g, EntityType<? extends Mob> type, float mine, float theirs) {
        for (ServerPlayer p : List.of(h, g)) RpgService.data(p).setXp(0);
        Mob z = AutoTest.spawn(h, type, 5);
        z.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).removeModifiers();
        double max = z.getMaxHealth();
        double base = z.getAttributeBaseValue(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
        z.setHealth((float) max);
        // 直接用紀錄與結算的入口，避開武器與護甲的變數；真的打怪的部分由客人用劍擊殺那項涵蓋
        com.mmorpgcore.logic.CombatXp.record(z, h, max * mine);
        com.mmorpgcore.logic.CombatXp.record(z, g, max * theirs);
        com.mmorpgcore.logic.CombatXp.distribute(z, h);
        z.discard();
        double[] out = new double[2];
        int i = 0;
        for (ServerPlayer p : List.of(h, g)) {
            PlayerRpgData d = RpgService.data(p);
            double solo = RpgSetting.get().combatXp(base, 5, d.getLevel()) * ConfigManager.mob().tierDef(type).xp()
                    * RpgSetting.get().classMultiplier(d.getPlayerClass(), com.mmorpgcore.util.RpgRules.XpSource.COMBAT);
            out[i++] = d.getXp() / solo;
        }
        return out;
    }

    private static void share(String name, double[] got, double h, double g) {
        // 種族加成會讓兩個人各自多一點，所以比的是比例，不是絕對值
        ok(name, Math.abs(got[0] - h) < 0.12 && Math.abs(got[1] - g) < 0.12, String.format(Locale.ROOT, "主機 %.0f%%、客人 %.0f%%", got[0] * 100, got[1] * 100));
    }

    private static boolean hits(ServerPlayer from, ServerPlayer to) {
        to.setInvulnerable(false);
        to.invulnerableTime = 0;
        to.setHealth(to.getMaxHealth());
        to.hurt(to.damageSources().playerAttack(from), 4F);
        boolean out = to.getHealth() < to.getMaxHealth();
        to.setHealth(to.getMaxHealth());
        to.invulnerableTime = 0;
        return out;
    }

    private static void partyTest(ServerPlayer h, ServerPlayer g) {
        for (ServerPlayer p : List.of(h, g)) RpgService.data(p).setLevel(30); // 等級高，一隻怪不會升級
        h.server.setPvpAllowed(true);
        share("沒組隊：依傷害 6:4 分", kill(h, g, EntityType.ZOMBIE, 0.6F, 0.4F), 0.6, 0.4);
        share("沒組隊：只摸 3% 的人分不到", kill(h, g, EntityType.ZOMBIE, 0.97F, 0.03F), 1.0, 0.0);
        ok("沒組隊時打得到對方", hits(h, g), "");
        AutoTest.cmd(h, "rpg party invite Guest");
        ok("邀請與接受組隊", com.mmorpgcore.logic.PartyService.accept(g)
                && com.mmorpgcore.logic.PartyService.members(h.server, h.getUUID()).size() == 2, "");
        share("組隊 6:4：一半平分、一半依傷害、總共 +20%", kill(h, g, EntityType.ZOMBIE, 0.6F, 0.4F), 0.66, 0.54);
        share("組隊：沒打到的隊友也有份", kill(h, g, EntityType.ZOMBIE, 1F, 0F), 0.9, 0.3);
        ok("組隊後打不到隊友", !hits(h, g) && !hits(g, h), "");
        com.mmorpgcore.logic.PartyService.friendlyFire(h, true);
        ok("隊長開友傷後打得到", hits(h, g) && !com.mmorpgcore.logic.PartyService.friendlyFire(g, false), "");
        com.mmorpgcore.logic.PartyService.friendlyFire(h, false);
        Vec3 near = g.position();
        g.connection.teleport(near.x + 100, near.y, near.z, 0, 0);
        share("隊友在 100 格外：分不到也沒有加成", kill(h, g, EntityType.ZOMBIE, 1F, 0F), 1.0, 0.0);
        share("隊友打過之後跑到 100 格外：照樣有份", kill(h, g, EntityType.ZOMBIE, 0.6F, 0.4F), 0.66, 0.54);
        share("隊友只摸 2% 就跑掉：分不到", kill(h, g, EntityType.ZOMBIE, 0.98F, 0.02F), 1.0, 0.0);
        g.setHealth(0F);
        share("隊友打過之後死掉：照樣有份", kill(h, g, EntityType.ZOMBIE, 0.6F, 0.4F), 0.66, 0.54);
        g.setHealth(g.getMaxHealth());
        g.connection.teleport(near.x, near.y, near.z, 0, 20);
        share("Boss 傷害表", kill(h, g, EntityType.WARDEN, 0.7F, 0.3F), 0.72, 0.48);
        com.mmorpgcore.logic.PartyService.sync(h);
        for (ServerPlayer p : List.of(h, g)) p.setInvulnerable(true);
    }

    private static com.mmorpgcore.network.PartyPayload partyNow() { return com.mmorpgcore.network.PartyPayload.current; }

    /** 客戶端收到的隊伍資料與三個分頁的截圖。 */
    static void partyScreens(String who) {
        AutoTest.step(5, () -> {
            var p = partyNow();
            var boss = p.boss();
            ok("畫面收到隊伍、加成與 Boss 傷害", p.members().size() == 2 && Math.abs(p.bonus() - 0.2F) < 0.001 && !p.friendlyFire() && boss.hits().size() == 2
                            && Math.abs(boss.hits().get(0).damage() / boss.hits().get(1).damage() - 0.7 / 0.3) < 0.05,
                    p.members().size() + " 人、+" + p.bonus() + "、" + boss.name() + " " + boss.hits());
            AutoTest.mc().setScreen(new RpgStatusScreen());
        });
        AutoTest.step(5, () -> status("tab_PARTY"));
        for (int i = 0; i < 3; i++) {
            int n = i;
            AutoTest.step(3, () -> status("party_view_" + n));
            AutoTest.step(5, () -> AutoTest.shot("lan_" + who + "_party" + n));
        }
        AutoTest.step(3, () -> AutoTest.mc().setScreen(null));
    }

    static void host() {
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            AutoTest.flatten(p);
            p.setInvulnerable(true);
            AutoTest.cmd(p, "gamerule doMobSpawning false");
            AutoTest.cmd(p, "time set 18000");
            AutoTest.cmd(p, "gamerule doDaylightCycle false");
            AutoTest.cmd(p, "rpg admin set setting leveling max_level 77");
            p.server.setUsesAuthentication(false); // 開發環境沒有登入正版帳號
        }));
        AutoTest.step(5, () -> {
            ok("對區域網路開放", AutoTest.mc().getSingleplayerServer().publishServer(GameType.SURVIVAL, false, 25571), "");
            sig("open", 25571);
        });
        on("joined", () -> ok("兩位玩家同時在線", count() == 2, String.join("、", AutoTest.mc().getSingleplayerServer().getPlayerNames())));
        on("identity", () -> both((h, g) -> {
            PlayerRpgData d = RpgService.data(g);
            ok("只有客人創角，主機不受影響", d.getRace().equals("ELF") && d.getPlayerClass().equals("GUNNER") && !RpgService.data(h).hasIdentity(), d.getRace() + "/" + d.getPlayerClass());
            AutoTest.cmd(h, "rpg admin setlevel Guest 5");
            AutoTest.cmd(h, "rpg admin setlevel Host 40");
        }));
        on("noperm", () -> { });
        AutoTest.step(10, () -> both((h, g) -> {
            ok("客人配點只影響自己", RpgService.data(g).getStat("DEX") == 3 && RpgService.data(h).getStat("DEX") == 0, "客人靈巧 " + RpgService.data(g).getStat("DEX"));
            ok("客人沒有權限，指令與偽造封包都改不了設定", ConfigManager.view(true).getDouble("difficulty", "player", 0) == 0.8, "");
            Vec3 c = h.position();
            g.connection.teleport(c.x + 5, c.y, c.z, 0, 20);
            a = AutoTest.spawn(h, EntityType.ZOMBIE, 5);
            a.moveTo(c.x + 5, c.y, c.z + 2);
            a.setHealth(0.5F);
            xpGuest = RpgService.data(g).getXp();
            xpHost = RpgService.data(h).getXp();
        }));
        AutoTest.step(20, () -> sig("melee", a.getId()));
        on("meleed", () -> both((h, g) -> {
            ok("客人用劍擊殺，經驗只給客人", !a.isAlive() && RpgService.data(g).getXp() > xpGuest && RpgService.data(h).getXp() == xpHost,
                    String.format(Locale.ROOT, "客人 +%.1f、主機 +%.1f、怪物%s、死因 %s", RpgService.data(g).getXp() - xpGuest, RpgService.data(h).getXp() - xpHost,
                            a.isAlive() ? "還活著" : "已死", a.getLastDamageSource() == null ? "無" : a.getLastDamageSource().getMsgId()));
            partyTest(h, g);
            // 同一隻怪、同樣能力，只有等級較低的客人被壓制
            GunTest.gunner(h, 15);
            GunTest.gunner(g, 5);
            for (ServerPlayer p : List.of(h, g)) {
                RpgService.data(p).resetStats();
                com.mmorpgcore.util.AttributeUpdater.reapply(p);
                p.setInvulnerable(false);
            }
            Mob z = AutoTest.spawn(h, EntityType.ZOMBIE, 15);
            for (String c : List.of("min_hits 0", "standard_health 1000", "relief_per_level 0", "crowd_relief 0")) AutoTest.cmd(h, "rpg admin set mob difficulty " + c); // 單獨量壓制
            double rh = taken(h, z), rg = taken(g, z);
            for (String c : List.of("min_hits", "standard_health", "relief_per_level", "crowd_relief")) AutoTest.cmd(h, "rpg admin default mob difficulty " + c);
            ok("等級壓制依個別玩家計算", Math.abs(rg / rh - 1.165) < 0.01, String.format(Locale.ROOT, "主機 15 級承受 %.2f、客人 5 級承受 %.2f (x%.3f)", rh, rg, rg / rh));
            z.discard();
            arm(h, 40, h.position());
            arm(g, 5, g.position());
            for (ServerPlayer p : List.of(h, g)) { // 沒種族會被帶去選種族頁，拍不到隊伍頁
                RpgService.data(p).setRace("HUMAN");
                com.mmorpgcore.util.RpgSync.sync(p);
            }
            a = AutoTest.spawn(h, EntityType.ZOMBIE, 40);
            b = AutoTest.spawn(h, EntityType.ZOMBIE, 5);
            b.moveTo(g.getX(), g.getY(), g.getZ() + 6);
            a.moveTo(h.getX(), h.getY(), h.getZ() + 6);
            t0a = t0b = t1a = t1b = -1;
        }));
        partyScreens("host");
        AutoTest.step(50, () -> sig("shoot", b.getId())); // 等拔槍
        AutoTest.await(() -> {
            shootAt(a.getId());
            both((h, g) -> {
                int now = h.server.getTickCount();
                if (t0a < 0 && a.getHealth() < a.getMaxHealth()) t0a = now;
                if (t0b < 0 && b.getHealth() < b.getMaxHealth()) t0b = now;
                if (t1a < 0 && !a.isAlive()) t1a = now;
                if (t1b < 0 && !b.isAlive()) t1b = now;
            });
            return t1a >= 0 && t1b >= 0;
        }, 600, () -> {
            double sa = (t1a - t0a) / 20.0, sb = (t1b - t0b) / 20.0;
            ok("兩人同時開 AK47，各依自己的等級平衡", t1a >= 0 && t1b >= 0 && sa > 1 && sa < 9 && sb > 1 && sb < 9,
                    String.format(Locale.ROOT, "主機 40 級 %.1f 秒、客人 5 級 %.1f 秒 (各打同級殭屍)", sa, sb));
            AutoTest.shot("lan_host_gun");
            sig("shot", "");
        });
        on("panel", () -> AutoTest.mc().player.connection.sendCommand("rpg admin"));
        AutoTest.when(() -> admin() != null, () -> tap("page_LEVELING"));
        AutoTest.step(5, () -> tap("setting|leveling|max_level+"));
        AutoTest.step(3, () -> tap("apply"));
        on("live", () -> tap("page_PLAYERS"));
        AutoTest.when(() -> admin() != null && admin().press("player_Guest"), () -> { });
        AutoTest.when(() -> admin().press("amount"), () -> { });
        AutoTest.step(2, () -> { type("20"); tap("p_level"); AutoTest.shot("lan_host_players"); });
        on("lv20", () -> both((h, g) -> {
            ok("主機用介面改客人等級", RpgService.data(g).getLevel() == 20 && RpgService.data(h).getLevel() == 40, "客人 Lv." + RpgService.data(g).getLevel() + "、主機 Lv." + RpgService.data(h).getLevel());
            AutoTest.cmd(h, "rpg admin set setting item.reset_stats craft true");
            maid = new EntityMaid(h.serverLevel());
            maid.moveTo(g.getX(), g.getY(), g.getZ() + 3, 180, 0);
            maid.tame(h);
            maid.setNoAi(true);
            h.serverLevel().addFreshEntity(maid);
            MaidService.setLevel(maid, 33);
            g.connection.teleport(g.getX(), g.getY(), g.getZ(), 0, 18);
        }));
        on("maid33", () -> AutoTest.srv(h -> MaidService.setLevel(maid, 34)));
        // 客人取得權限後，兩位管理員同時修改
        on("maid34", () -> {
            AutoTest.srv(h -> maid.discard());
            AutoTest.mc().setScreen(null);
            AutoTest.mc().player.connection.sendCommand("rpg admin");
        });
        AutoTest.when(() -> admin() != null, () -> tap("page_DIFFICULTY"));
        AutoTest.step(5, () -> both((h, g) -> {
            h.server.getPlayerList().setAllowCommandsForAllPlayers(true);
            h.server.getPlayerList().sendPlayerPermissionLevel(g);
            sig("op", "");
        }));
        on("gedit", () -> tap("mob|difficulty|boss+"));
        AutoTest.step(3, () -> tap("apply"));
        AutoTest.await(() -> admin() != null && admin().state().startsWith("0|"), 200, () -> {
            double elite = ConfigManager.view(true).getDouble("difficulty", "elite", 0), boss = ConfigManager.view(true).getDouble("difficulty", "boss", 0);
            ok("兩位管理員各改一項，不會互相覆蓋", elite == 1.25 && boss == 1.55, "菁英 " + elite + "、Boss " + boss);
            AutoTest.mc().setScreen(null);
            both((h, g) -> {
                health = g.getMaxHealth();
                g.setInvulnerable(false);
                g.kill();
            });
            sig("die", "");
        });
        on("respawned", () -> both((h, g) -> {
            ok("客人死亡重生後等級與血量正確", g.isAlive() && RpgService.data(g).getLevel() == 20 && Math.abs(g.getMaxHealth() - health) < 0.01 && Math.abs(g.getHealth() - health) < 0.01,
                    "Lv." + RpgService.data(g).getLevel() + " HP " + g.getHealth() + "/" + g.getMaxHealth() + "，死前上限 " + health);
            g.setInvulnerable(true);
            AutoTest.cmd(h, "execute in minecraft:the_nether run tp Guest 0 130 0");
        }));
        on("nether", () -> both((h, g) -> {
            ok("客人換維度後能力保留", RpgService.data(g).getLevel() == 20 && Math.abs(g.getMaxHealth() - health) < 0.01, g.level().dimension().location().toString());
            AutoTest.cmd(h, String.format(Locale.ROOT, "execute in minecraft:overworld run tp Guest %.1f %.1f %.1f", h.getX() + 300, h.getY(), h.getZ()));
        }));
        // 兩人分開時，各自周圍的怪物等級
        AutoTest.await(() -> {
            boolean[] ready = new boolean[1];
            both((h, g) -> ready[0] = g.level() == h.level() && h.serverLevel().isPositionEntityTicking(g.blockPosition()));
            return ready[0];
        }, 400, () -> both((h, g) -> {
            int[] hr = natural(h), gr = natural(g);
            ok("怪物等級依各自附近的玩家", hr[0] >= 38 && hr[1] <= 42 && gr[0] >= 18 && gr[1] <= 22,
                    "主機 40 級旁 Lv." + hr[0] + "~" + hr[1] + "、客人 20 級旁 Lv." + gr[0] + "~" + gr[1]);
            sig("leave", "");
        }));
        AutoTest.await(() -> has("left") && count() == 1, LONG, () -> { ok("客人離線", count() == 1, ""); sig("back", ""); });
        on("rejoined", () -> both((h, g) -> ok("客人重新連線後角色保留", g != null && RpgService.data(g).getLevel() == 20 && Math.abs(g.getMaxHealth() - health) < 0.01,
                g == null ? "沒有連線" : "Lv." + RpgService.data(g).getLevel() + " HP " + g.getMaxHealth())));
        on("guestdone", AutoTest::finish);
    }

    private static double taken(ServerPlayer p, Mob z) {
        double min = 1e9;
        for (int i = 0; i < 5; i++) {
            p.setHealth(p.getMaxHealth());
            p.invulnerableTime = 0;
            p.hurt(p.damageSources().mobAttack(z), 4);
            min = Math.min(min, p.getMaxHealth() - p.getHealth());
        }
        p.setHealth(p.getMaxHealth());
        return min;
    }

    private static int[] natural(ServerPlayer p) {
        int[] r = {99, 0};
        for (int i = 0; i < 40; i++) {
            Mob m = EntityType.ZOMBIE.create(p.serverLevel());
            m.moveTo(p.getX() + 5, p.getY(), p.getZ());
            p.serverLevel().addFreshEntity(m);
            int lv = m.getData(ModAttachments.MOB_DATA).getLevel();
            r[0] = Math.min(r[0], lv);
            r[1] = Math.max(r[1], lv);
            m.discard();
        }
        return r;
    }

    private static void arm(ServerPlayer p, int level, Vec3 at) {
        GunTest.gunner(p, level);
        RpgSync.sync(p);
        p.setInvulnerable(true);
        p.getInventory().clearContent();
        p.getInventory().selected = 0;
        p.connection.send(new net.minecraft.network.protocol.game.ClientboundSetCarriedItemPacket(0));
        for (int i = 0; i < 4; i++) p.getInventory().setItem(10 + i, GunTest.ammo("ak47", 60));
        p.setItemInHand(InteractionHand.MAIN_HAND, GunTest.gun(p, "ak47", 30));
        p.connection.teleport(at.x, at.y, at.z, 0, 0);
    }

    // ------------------------------------------------------------------ 客人
    static void guest() {
        on("open", () -> {
            try {
                lan = new LanServerDetection.LanServerList();
                detector = new LanServerDetection.LanServerDetector(lan);
                detector.start();
            } catch (Exception e) {
                ok("搜尋區域網路世界", false, e.toString());
            }
        });
        AutoTest.await(() -> {
            var found = lan == null ? null : lan.takeDirtyServers();
            if (found != null) for (var s : found) if (s.getAddress().endsWith(":" + val("open"))) address = s.getAddress();
            return address != null;
        }, 300, () -> {
            if (detector != null) detector.interrupt();
            ok("在區域網路列表找到主機的世界", address != null, "");
            connect();
        });
        AutoTest.await(() -> online() && RpgSetting.get().maxLevel() == 77, LONG, () -> {
            ok("連線成功並收到主機的設定", online() && RpgSetting.get().maxLevel() == 77 && ConfigManager.view(false).getInt("leveling", "max_level", 0) == 60,
                    "主機上限 " + RpgSetting.get().maxLevel() + "、客人自己的設定檔仍是 " + ConfigManager.view(false).getInt("leveling", "max_level", 0));
            AutoTest.mc().setScreen(new RpgStatusScreen());
            sig("joined", "");
        });
        // 2.0：種族 → 主職 → 副職
        AutoTest.when(() -> status("ELF"), () -> { });
        AutoTest.step(8, () -> { });
        AutoTest.when(() -> status("confirm"), () -> { });
        AutoTest.when(() -> status("GUNNER"), () -> { });
        AutoTest.step(8, () -> { });
        AutoTest.when(() -> status("confirm"), () -> { });
        AutoTest.when(() -> status("CHEF"), () -> { });
        AutoTest.step(8, () -> { });
        AutoTest.when(() -> status("confirm"), () -> { });
        AutoTest.await(() -> me().hasIdentity(), 200, () -> {
            ok("客人用介面創角", me().hasIdentity(), me().getRace() + "/" + me().getPlayerClass());
            sig("identity", "");
        });
        AutoTest.await(() -> me().getLevel() == 5, 400, () -> AutoTest.mc().setScreen(new RpgStatusScreen()));
        for (int i = 0; i < 3; i++) AutoTest.when(() -> status("plus_DEX"), () -> { });
        AutoTest.step(5, () -> status("apply"));
        AutoTest.await(() -> me().getStat("DEX") == 3, 200, () -> {
            ok("客人用介面配點", me().getStat("DEX") == 3, "剩 " + me().getStatusPoints() + " 點");
            ok("沒有權限時不顯示「管理」按鈕", !status("admin"), "");
            AutoTest.shot("lan_guest_status");
            AutoTest.mc().player.connection.sendCommand("rpg admin set mob difficulty player 2");
            AutoTest.mc().player.connection.sendCommand("rpg admin");
            PacketDistributor.sendToServer(new AdminEditPayload(List.of(new AdminEditPayload.Edit(true, "difficulty", "player", "2"))));
            PacketDistributor.sendToServer(new AdminEditPayload(List.of()));
        });
        AutoTest.step(20, () -> {
            ok("沒有權限時打不開管理介面", admin() == null, "");
            AutoTest.mc().setScreen(null);
            sig("noperm", "");
        });
        on("melee", () -> {
            Entity e = AutoTest.mc().level.getEntity(Integer.parseInt(val("melee")));
            ok("客人看得到怪物的等級名稱", e != null && e.hasCustomName() && e.getCustomName().getString().contains("Lv."), e == null ? "看不到" : String.valueOf(e.getCustomName().getString()));
            if (e == null) return;
            aim(e);
            AutoTest.mc().gameMode.attack(AutoTest.mc().player, e);
        });
        AutoTest.step(10, () -> sig("meleed", ""));
        AutoTest.await(() -> partyNow().members().size() == 2 && partyNow().boss().hits().size() == 2, 900, () -> { });
        partyScreens("guest");
        on("shoot", () -> { });
        AutoTest.await(() -> shootAt(Integer.parseInt(val("shoot"))), 600, () -> AutoTest.shot("lan_guest_gun"));
        on("shot", () -> {
            AutoTest.mc().setScreen(new RpgStatusScreen());
            sig("panel", "");
        });
        AutoTest.await(() -> RpgSetting.get().maxLevel() == 78, 400, () -> {
            ok("主機套用設定，客人不用重連就生效", RpgSetting.get().maxLevel() == 78 && AutoTest.mc().screen instanceof RpgStatusScreen, "上限 " + RpgSetting.get().maxLevel());
            sig("live", "");
        });
        AutoTest.await(() -> me().getLevel() == 20, 400, () -> {
            ok("客人畫面同步新等級", me().getLevel() == 20, "Lv." + me().getLevel());
            AutoTest.mc().setScreen(null);
            sig("lv20", "");
        });
        ResourceLocation ticket = ResourceLocation.fromNamespaceAndPath("mmorpgcore", "ticket/reset_stats");
        AutoTest.await(() -> AutoTest.mc().level.getRecipeManager().byKey(ticket).isPresent(), 200,
                () -> ok("客人收到新合成表", AutoTest.mc().level.getRecipeManager().byKey(ticket).isPresent(), ""));
        AutoTest.await(() -> maidLevel() == 33, 200, () -> ok("客人看得到主機女僕的等級", maidLevel() == 33, "Lv." + maidLevel()));
        AutoTest.step(20, () -> { AutoTest.shot("lan_guest_maid"); sig("maid33", ""); });
        AutoTest.await(() -> maidLevel() == 34, 200, () -> { ok("女僕升級即時同步給客人", maidLevel() == 34, "Lv." + maidLevel()); sig("maid34", ""); });
        on("op", () -> AutoTest.mc().player.connection.sendCommand("rpg admin"));
        AutoTest.await(() -> admin() != null, 200, () -> { ok("取得權限後能開管理介面", admin() != null, ""); tap("page_DIFFICULTY"); });
        AutoTest.step(5, () -> tap("mob|difficulty|elite+"));
        AutoTest.step(3, () -> tap("apply"));
        AutoTest.await(() -> admin() != null && admin().state().startsWith("0|"), 200, () -> {
            ok("客人管理員套用成功", admin().state().contains("已套用"), admin().state());
            AutoTest.shot("lan_guest_admin");
            AutoTest.mc().setScreen(null);
            sig("gedit", "");
        });
        on("die", () -> { });
        AutoTest.await(() -> AutoTest.mc().player.isDeadOrDying(), 200, () -> AutoTest.mc().player.respawn());
        AutoTest.await(() -> online() && AutoTest.mc().player.isAlive() && me().getLevel() == 20, 400, () -> {
            ok("重生後客人畫面資料正確", me().getLevel() == 20 && me().getPlayerClass().equals("GUNNER") && me().getStat("DEX") > 0, "Lv." + me().getLevel() + " " + me().getPlayerClass());
            AutoTest.mc().setScreen(null);
            sig("respawned", "");
        });
        AutoTest.await(() -> online() && AutoTest.mc().level.dimension() == Level.NETHER && me().getLevel() == 20, LONG, () -> {
            ok("換維度後客人畫面資料正確", me().getLevel() == 20, AutoTest.mc().level.dimension().location().toString());
            sig("nether", "");
        });
        on("leave", LanTest::leave);
        AutoTest.await(() -> AutoTest.mc().level == null, 200, () -> sig("left", ""));
        on("back", LanTest::connect);
        AutoTest.await(() -> online() && me().getLevel() == 20, LONG, () -> {
            ok("重新連線後客人畫面資料正確", online() && me().getLevel() == 20 && RpgSetting.get().maxLevel() == 78, online() ? "Lv." + me().getLevel() : "");
            sig("rejoined", "");
        });
        // 離開後開自己的單人世界，不能沿用主機的設定
        AutoTest.step(20, LanTest::leave);
        AutoTest.step(20, AutoTest::newWorld);
        AutoTest.await(() -> online() && AutoTest.mc().getSingleplayerServer() != null && AutoTest.mc().screen == null, LONG, () -> { });
        AutoTest.step(20, () -> AutoTest.srv(p -> ok("回到自己的世界後使用自己的設定與角色", RpgSetting.get().maxLevel() == 60 && RpgService.data(p).getLevel() == 1
                && ConfigManager.mob().suppression(2, 1) > 0, "上限 " + RpgSetting.get().maxLevel() + "、Lv." + RpgService.data(p).getLevel())));
        AutoTest.step(2, () -> { sig("guestdone", ""); AutoTest.finish(); });
    }

    private static boolean status(String id) { return AutoTest.mc().screen instanceof RpgStatusScreen s && s.press(id); }

    private static int maidLevel() {
        for (Entity e : AutoTest.mc().level.entitiesForRendering()) {
            if (e instanceof EntityMaid m) return m.getData(ModAttachments.MAID_DATA).getLevel();
        }
        return -1;
    }

    private static void connect() {
        String to = address == null ? "localhost:" + val("open") : address;
        ConnectScreen.startConnecting(new TitleScreen(), AutoTest.mc(), ServerAddress.parseString(to), new ServerData("lan", to, ServerData.Type.LAN), false, null);
    }

    private static void leave() {
        AutoTest.mc().level.disconnect();
        AutoTest.mc().disconnect(new TitleScreen());
    }
}
