package com.mmorpgcore.dev;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.logic.PartyService;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.network.PartyPayload;
import com.mmorpgcore.util.RpgSync;
import com.tacz.guns.api.client.gameplay.IClientPlayerGunOperator;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;

/** 給人試玩組隊用 (play-duo.sh)：主機是真人，Mate 是自動慢慢開槍的隊友。-Ppart=selftest 會自己跑一遍後關閉。 */
@EventBusSubscriber(modid = MmorpgCore.MODID, value = Dist.CLIENT)
final class PlayDuo {
    private PlayDuo() {}

    private static final String SCENARIO = System.getProperty("mmorpgcore.scenario", "");
    private static final boolean SELFTEST = "selftest".equals(System.getProperty("mmorpgcore.part"));
    private static final boolean BOSS = "boss".equals(System.getProperty("mmorpgcore.part"));
    private static final Path OPEN = Path.of(System.getProperty("mmorpgcore.sync", "."), "open");
    private static final int FOREVER = Integer.MAX_VALUE / 2, LEVEL = 40;

    private enum Mode { HELP, STAY, HIT_ME }
    private static Mode mode = Mode.HELP;
    private static int gap = 12, t, gone, invited;

    @SubscribeEvent
    static void onChat(ClientChatReceivedEvent.Player event) {
        if (!SCENARIO.startsWith("duo")) return;
        String s = event.getMessage().getString();
        if (s.contains("打我")) mode = Mode.HIT_ME;
        else if (s.contains("停")) mode = Mode.STAY;
        else if (s.contains("過來") || s.contains("打怪")) mode = Mode.HELP;
        if (s.contains("快")) gap = BOSS ? 1 : 3;
        else if (s.contains("慢")) gap = 12;
    }

    // ------------------------------------------------------------------ 主機 (真人)
    private static ServerPlayer mate(ServerPlayer h) { return h.server.getPlayerList().getPlayerByName("Mate"); }

    private static void kit(ServerPlayer p) {
        p.getInventory().clearContent();
        p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
        p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
        p.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
        p.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.IRON_BOOTS));
        p.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, -1, 0, false, false));
    }

    static void host() {
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            for (String c : new String[] {"gamerule doMobSpawning false", "gamerule keepInventory true", "gamerule doDaylightCycle false", "time set 18000"}) AutoTest.cmd(p, c);
            p.server.setUsesAuthentication(false); // 開發環境沒有登入正版帳號
            kit(p);
            var inv = p.getInventory();
            inv.setItem(0, new ItemStack(Items.IRON_SWORD));
            inv.setItem(1, GunTest.gun(p, "ak47", 30));
            inv.setItem(2, GunTest.gun(p, "rpg7", 1));
            inv.setItem(3, new ItemStack(Items.ZOMBIE_SPAWN_EGG, 64));
            inv.setItem(4, new ItemStack(Items.SKELETON_SPAWN_EGG, 64));
            inv.setItem(5, new ItemStack(Items.PIGLIN_BRUTE_SPAWN_EGG, 64));
            inv.setItem(6, new ItemStack(Items.WARDEN_SPAWN_EGG, 64));
            inv.setItem(8, new ItemStack(Items.COOKED_BEEF, 64));
            for (int i = 0; i < 6; i++) inv.setItem(9 + i, GunTest.ammo("ak47", 60));
            inv.setItem(18, GunTest.ammo("rpg7", 5));
            RpgService.setLevel(p, LEVEL);
            RpgSync.sync(p);
        }));
        AutoTest.step(5, () -> {
            AutoTest.check("開放區網", AutoTest.mc().getSingleplayerServer().publishServer(GameType.SURVIVAL, true, 25572), "");
            try { Files.writeString(OPEN, "25572"); } catch (Exception e) { throw new IllegalStateException(e); }
        });
        AutoTest.await(() -> AutoTest.mc().getSingleplayerServer().getPlayerList().getPlayerCount() == 2, FOREVER, () -> AutoTest.srv(p -> {
            ServerPlayer h = p.server.getPlayerList().getPlayerByName("Me"), m = mate(h);
            GunTest.gunner(m, LEVEL);
            RpgService.data(m).setRace("HUMAN");
            kit(m);
            m.getInventory().setItem(0, GunTest.gun(m, "ak47", 30));
            m.setHealth(m.getMaxHealth());
            m.connection.teleport(h.getX() + 3, h.getY(), h.getZ(), 0, 0);
            RpgSync.sync(m);
            for (String s : new String[] {"§a隊友 Mate 來了！§f按 O 選種族職業、配點，再到「隊伍」分頁邀請他。",
                    "§f用生怪蛋叫怪，他會跟著你慢慢開槍。",
                    "§e聊天打：§f停（原地不動）／過來／打我（測友傷）／快／慢"}) h.sendSystemMessage(Component.literal(s));
        }));
        if (SELFTEST) selftest();
        if (BOSS) bossTest();
        AutoTest.await(() -> {
            if (++t % 40 == 0 && AutoTest.mc().getSingleplayerServer() != null) AutoTest.srv(PlayDuo::care);
            return false;
        }, FOREVER, () -> { });
    }

    /** 補隊友的子彈與飽食度；離太遠就帶過來 (說了「停」就不動他，才能試距離限制)。 */
    private static void care(ServerPlayer any) {
        ServerPlayer h = any.server.getPlayerList().getPlayerByName("Me"), m = mate(any);
        if (h == null || m == null || !m.isAlive() || BOSS) return;
        m.getFoodData().eat(20, 1F);
        ItemStack ammo = GunTest.ammo("ak47", 60);
        if (m.getInventory().countItem(ammo.getItem()) < 60) m.getInventory().add(ammo);
        if (!m.hasEffect(MobEffects.NIGHT_VISION)) m.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, -1, 0, false, false));
        if (mode != Mode.STAY && h.isAlive() && (h.level() != m.level() || h.distanceTo(m) > 40)) {
            m.teleportTo(h.serverLevel(), h.getX() + 2, h.getY(), h.getZ(), m.getYRot(), 0);
        }
    }

    private static Entity foe;
    private static float before;

    private static void selftest() {
        AutoTest.step(40, () -> AutoTest.srv(p -> {
            RpgService.data(p).setRace("HUMAN");
            RpgService.data(p).setPlayerClass("GUNNER");
            RpgSync.sync(p);
            AutoTest.cmd(p, "rpg party invite Mate");
        }));
        AutoTest.await(() -> PartyPayload.current.members().size() == 2, 400, () -> {
            AutoTest.check("隊友自動接受邀請", PartyPayload.current.members().size() == 2, "");
            AutoTest.srv(p -> {
                foe = EntityType.ZOMBIE.spawn(p.serverLevel(), p.blockPosition().offset(0, 0, 9), net.minecraft.world.entity.MobSpawnType.SPAWN_EGG);
                p.setInvulnerable(true);
            });
            t = 0;
        });
        AutoTest.await(() -> { t++; return !foe.isAlive(); }, 1200, () -> {
            AutoTest.check("隊友慢慢打死生怪蛋的殭屍", !foe.isAlive(), foe.getName().getString() + "，" + t / 20.0 + " 秒");
            AutoTest.shot("duo_fight");
        });
        AutoTest.step(30, () -> {
            AutoTest.srv(p -> { p.setInvulnerable(false); before = p.getHealth(); });
            AutoTest.mc().player.connection.sendChat("打我");
        });
        AutoTest.step(100, () -> AutoTest.srv(p -> {
            AutoTest.check("友傷關：隊友打我不扣血", p.getHealth() >= before, before + " → " + p.getHealth());
            PartyService.friendlyFire(p, true);
        }));
        AutoTest.step(60, () -> {
            AutoTest.srv(p -> AutoTest.check("友傷開：會扣血", p.getHealth() < before, before + " → " + p.getHealth()));
            AutoTest.mc().player.connection.sendChat("停");
        });
        AutoTest.step(40, () -> AutoTest.srv(p -> before = p.getHealth()));
        AutoTest.step(40, () -> AutoTest.srv(p -> AutoTest.check("說停就停", p.getHealth() >= before, before + " → " + p.getHealth())));
        AutoTest.step(5, AutoTest::finish);
    }

    // ------------------------------------------------------------------ 單人 / 雙人打 Boss
    private static int deathsMe, deathsMate, began;
    private static boolean live;
    private static float hurtMe, hurtMate;
    private static int hits;
    private static double gapSum;
    private static int gapN;

    /** 60 級、鐵裝、15% 體質、M249，兩個人都站著不閃不補血，看各死幾次、多久打完。死了原地滿血復活。 */
    private static void bossTest() {
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.living.LivingDeathEvent e) -> {
            if (!live || !(e.getEntity() instanceof ServerPlayer p)) return;
            e.setCanceled(true);
            p.setHealth(p.getMaxHealth());
            p.removeEffect(MobEffects.WITHER);
            if (p.getGameProfile().getName().equals("Me")) deathsMe++; else deathsMate++;
        });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post e) -> {
            if (!live || !(e.getEntity() instanceof ServerPlayer p)) return;
            hits++;
            if (p.getGameProfile().getName().equals("Me")) hurtMe += e.getNewDamage(); else hurtMate += e.getNewDamage();
        });
        AutoTest.step(40, () -> AutoTest.srv(p -> {
            RpgService.data(p).setRace("HUMAN");
            RpgSync.sync(p);
            AutoTest.cmd(p, "gamerule naturalRegeneration false");
            AutoTest.cmd(p, "gamerule mobGriefing false");
            AutoTest.cmd(p, "rpg party invite Mate");
        }));
        AutoTest.await(() -> PartyPayload.current.members().size() == 2, 400, () -> { });
        for (EntityType<?> type : java.util.List.of(EntityType.WARDEN, EntityType.WITHER)) for (boolean duo : new boolean[] {false, true}) fight(type, duo);
        AutoTest.step(5, AutoTest::finish);
    }

    private static void fight(EntityType<?> type, boolean duo) {
        AutoTest.step(20, () -> {
            AutoTest.mc().player.connection.sendChat(duo ? "過來 快" : "停");
            AutoTest.srv(p -> {
                ServerPlayer m = mate(p);
                for (Entity e : p.serverLevel().getEntities(p, p.getBoundingBox().inflate(120))) if (!(e instanceof Player)) e.discard();
                for (ServerPlayer x : new ServerPlayer[] {p, m}) {
                    GunTest.gunner(x, 60);
                    var d = RpgService.data(x);
                    d.setRace("HUMAN");
                    d.resetStats();
                    d.setStat("VIT", 27);
                    d.setStat("AGI", 30);
                    d.setStat("DEX", 120);
                    com.mmorpgcore.util.AttributeUpdater.reapply(x);
                    kit(x);
                    for (ItemStack s : x.getArmorSlots()) s.set(net.minecraft.core.component.DataComponents.UNBREAKABLE, new net.minecraft.world.item.component.Unbreakable(false)); // 站著挨打幾十下會打壞，後半場就變裸裝
                    x.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, GunTest.gun(x, "m249", 100));
                    for (int i = 9; i < 36; i++) x.getInventory().setItem(i, GunTest.ammo("m249", 60));
                    x.getInventory().selected = 0;
                    x.setHealth(x.getMaxHealth());
                    RpgSync.sync(x);
                }
                p.connection.teleport(0.5, -60, 0.5, 0, 0);
                m.connection.teleport(duo ? 5.5 : 0.5, -60, duo ? 0.5 : -100, 0, 0);
            });
        });
        AutoTest.step(80, () -> AutoTest.srv(p -> {
            foe = AutoTest.spawn(p, (EntityType<? extends net.minecraft.world.entity.Mob>) type, 60);
            foe.moveTo(3, type == EntityType.WARDEN ? -60 : -58, type == EntityType.WARDEN ? 4 : 14);
            ((net.minecraft.world.entity.Mob) foe).setNoAi(false);
            if (foe instanceof net.minecraft.world.entity.monster.warden.Warden w) {
                w.increaseAngerAt(p, 150, false);
                w.getBrain().setMemoryWithExpiry(net.minecraft.world.entity.ai.memory.MemoryModuleType.DIG_COOLDOWN, net.minecraft.util.Unit.INSTANCE, 6000L);
                w.setAttackTarget(p);
            }
            deathsMe = deathsMate = hits = gapN = 0;
            hurtMe = hurtMate = 0;
            gapSum = 0;
            began = p.tickCount;
            live = true;
        }));
        AutoTest.await(() -> {
            LocalPlayer me = AutoTest.mc().player;
            Entity e = AutoTest.mc().level.getEntity(foe.getId());
            if (AutoTest.mc().screen != null) AutoTest.mc().setScreen(null);
            if (e != null) { look(me, e); shoot(me); gapSum += me.distanceTo(e); gapN++; }
            return !foe.isAlive();
        }, 3600, () -> AutoTest.srv(p -> {
            live = false;
            for (ItemStack s : p.getArmorSlots()) if (s.isEmpty()) AutoTest.check("裝備還在", false, "");
            AutoTest.check((duo ? "雙人" : "單人") + "打 " + foe.getType().getDescription().getString(), true, String.format("%s，%.0f 秒，剩血 %.0f/%.0f，我死 %d 次、隊友死 %d 次　受傷 %d 下，我 %.0f、隊友 %.0f，平均離我 %.0f 格",
                    foe.isAlive() ? "沒打完" : "打完", (p.tickCount - began) / 20.0, ((LivingEntity) foe).getHealth(), ((LivingEntity) foe).getMaxHealth(), deathsMe, deathsMate, hits, hurtMe, hurtMate, gapSum / Math.max(1, gapN)));
        }));
    }

    private static void shoot(LocalPlayer me) {
        IClientPlayerGunOperator op = IClientPlayerGunOperator.fromLocalPlayer(me);
        switch (op.shoot()) {
            case NEED_BOLT -> op.bolt();
            case NO_AMMO -> op.reload();
            default -> { }
        }
    }

    // ------------------------------------------------------------------ 隊友 (自動)
    static void mateClient() {
        AutoTest.await(() -> Files.exists(OPEN), FOREVER, () -> { });
        AutoTest.step(20, () -> ConnectScreen.startConnecting(new TitleScreen(), AutoTest.mc(), ServerAddress.parseString("localhost:25572"),
                new ServerData("duo", "localhost:25572", ServerData.Type.LAN), false, null));
        AutoTest.await(() -> AutoTest.mc().player != null, 1200, () -> { });
        AutoTest.await(() -> {
            Minecraft mc = AutoTest.mc();
            if (mc.player == null || mc.level == null) return ++gone > 100; // 主機關了，跟著關
            gone = 0;
            act(mc, mc.player);
            return false;
        }, FOREVER, () -> AutoTest.mc().stop());
    }

    private static void act(Minecraft mc, LocalPlayer me) {
        t++;
        if (mc.screen instanceof DeathScreen || !me.isAlive()) {
            if (t % 40 == 0) { me.respawn(); mc.setScreen(null); }
            return;
        }
        if (mc.screen != null) mc.setScreen(null);
        invited = PartyPayload.current.inviter().isEmpty() ? 0 : invited + 1;
        if (invited == 30) me.connection.sendCommand("rpg party accept");

        Player boss = mc.level.players().stream().filter(p -> p.getGameProfile().getName().equals("Me")).findFirst().orElse(null);
        LivingEntity target = mode == Mode.HIT_ME ? boss : mode == Mode.STAY ? null : mc.level.getEntitiesOfClass(LivingEntity.class, me.getBoundingBox().inflate(24),
                e -> e instanceof Enemy && e.isAlive() && me.hasLineOfSight(e)).stream().min(Comparator.comparingDouble(me::distanceToSqr)).orElse(null);
        boolean follow = mode != Mode.STAY && boss != null && me.distanceTo(boss) > (target == null ? 6 : 18);
        mc.options.keyUp.setDown(follow);
        mc.options.keyJump.setDown(follow && me.horizontalCollision);
        me.setSprinting(follow);
        if (follow) look(me, boss);
        else if (target != null && target.isAlive()) {
            look(me, target);
            if (t % gap != 0) return;
            shoot(me);
        }
    }

    private static void look(LocalPlayer me, Entity e) {
        Vec3 d = e.getBoundingBox().getCenter().subtract(me.getEyePosition());
        me.setYRot((float) -Math.toDegrees(Math.atan2(d.x, d.z)));
        me.setXRot((float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
    }
}
