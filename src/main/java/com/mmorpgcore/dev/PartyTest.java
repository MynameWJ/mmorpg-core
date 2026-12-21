package com.mmorpgcore.dev;

import com.mmorpgcore.client.RpgStatusScreen;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.logic.CombatXp;
import com.mmorpgcore.logic.PartyService;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.network.PartyPayload;
import com.mojang.authlib.GameProfile;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import io.netty.channel.embedded.EmbeddedChannel;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import io.redspace.ironsspellbooks.api.spells.CastSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/** 組隊的範圍攻擊：所有鐵魔法法術與槍械爆炸各放一次，隊友就站在目標旁邊。隊友是沒有連線的假玩家，走的是一般玩家的流程。 */
final class PartyTest {
    private PartyTest() {}

    private static final boolean QUICK = System.getProperty("mmorpgcore.part", "").equals("quick");
    private static ServerPlayer mate;
    private static Vec3 home;
    private static final List<Mob> MOBS = new ArrayList<>();
    private static final Map<String, String> HURT = new TreeMap<>(), HURT_ON = new TreeMap<>();
    private static final List<String> HEALED = new ArrayList<>();
    private static boolean watch;
    private static String shotResult;
    private static float low, high;
    private static double push;
    private static String bad;
    private static int start;

    static void steps() {
        NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e) -> {
            if (!watch) return;
            low = Math.min(low, mate.getHealth());
            high = Math.max(high, mate.getHealth());
            push = Math.max(push, mate.getDeltaMovement().horizontalDistance());
            if (mate.getTicksFrozen() > 0) bad = "冰凍";
            if (mate.isOnFire()) bad = "著火";
            for (MobEffectInstance x : mate.getActiveEffects()) {
                if (x.getEffect().value().getCategory() == MobEffectCategory.HARMFUL) bad = x.getEffect().getRegisteredName();
            }
        });
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            for (String c : List.of("gamerule doMobSpawning false", "gamerule doDaylightCycle false", "gamerule mobGriefing false",
                    "gamerule naturalRegeneration false", "time set 18000", "tick rate 100")) AutoTest.cmd(p, c);
            home = new Vec3(p.getBlockX() + 0.5, p.getBlockY(), p.getBlockZ() + 0.5);
            AutoTest.flatten(p);
            AutoTest.set(p, "GUNNER", "VIT", 20);
            RpgService.data(p).setLevel(30);
            RpgService.data(p).setRace("ELF");
            p.setInvulnerable(true);
            join(p);
            ok("組隊", PartyService.invite(p, mate) && PartyService.accept(mate), "");
        }));
        AutoTest.step(80, PartyTest::rules);
        List<AbstractSpell> spells = SpellRegistry.getEnabledSpells();
        for (boolean fire : new boolean[] {false, true}) {
            AutoTest.step(2, () -> AutoTest.srv(p -> PartyService.friendlyFire(p, fire)));
            // 對照組只要證明測試方法打得到人，-Ppart=quick 時只放幾種
            for (AbstractSpell s : fire && QUICK ? spells.subList(0, 20) : spells) spell(s, fire);
            if (!fire) shoot("rpg7", false);
            if (!fire) shoot("m320", false);
            if (fire) shoot("rpg7", true);
        }
        AutoTest.step(2, () -> AutoTest.srv(p -> {
            ok("友傷關閉：" + spells.size() + " 種法術都不會傷到隊友", HURT.isEmpty(), HURT.toString());
            ok("對照：友傷開啟時真的會打到", HURT_ON.size() > (QUICK ? 5 : 40), HURT_ON.size() + " 種 " + HURT_ON);
            ok("友傷關閉時補血照樣補得到隊友", HEALED.size() > 1, String.join("、", HEALED));
            PartyService.friendlyFire(p, false);
            PartyService.sync(p);
        }));
        AutoTest.step(20, () -> AutoTest.mc().setScreen(new RpgStatusScreen()));
        AutoTest.step(5, () -> press("tab_PARTY"));
        for (int i = 0; i < 3; i++) {
            int n = i;
            AutoTest.step(3, () -> press("party_view_" + n));
            AutoTest.step(5, () -> AutoTest.shot("party" + n));
        }
        AutoTest.step(5, AutoTest::finish);
    }

    private static void press(String id) { if (!(AutoTest.mc().screen instanceof RpgStatusScreen r && r.press(id))) ok("點擊 " + id, false, ""); }
    private static void ok(String n, boolean pass, String info) { AutoTest.check(n, pass, info); }

    /** 和原版 GameTest 的假玩家做法相同。 */
    static ServerPlayer mate() { return mate; }

    static void join(ServerPlayer p) {
        if (home == null) home = p.position();
        GameProfile profile = new GameProfile(UUID.randomUUID(), "Mate");
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        mate = new ServerPlayer(p.server, p.serverLevel(), profile, ClientInformation.createDefault());
        Connection c = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(c);
        NetworkRegistry.configureMockConnection(c);
        p.server.getPlayerList().placeNewPlayer(c, mate, cookie);
        mate.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        mate.getAttribute(Attributes.MAX_HEALTH).setBaseValue(400);
        RpgService.data(mate).setLevel(30);
        mate.absMoveTo(home.x, home.y, home.z + 4, 180, 0);
    }

    private static void rules() {
        AutoTest.srv(p -> {
            ok("隊友丟的中毒無效、回復有效", !mate.addEffect(new MobEffectInstance(MobEffects.POISON, 60), p)
                    && mate.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 20), p), "");
            mate.removeAllEffects();
            // 補血算貢獻：隊長打完整隻怪，隊友只負責補血
            double[] none = share(p), some;
            mate.setHealth(300);
            p.setHealth(1);
            PartyService.addHeal(mate, p, 20);
            some = share(p);
            p.setHealth(p.getMaxHealth());
            ok("補隊友的血會多分到經驗", Math.abs(none[1] - 0.3) < 0.1 && some[1] > none[1] + 0.05 && some[0] < none[0] - 0.05,
                    String.format(Locale.ROOT, "沒補 %.0f%%/%.0f%%，補了 %.0f%%/%.0f%% (主攻/補師)", none[0] * 100, none[1] * 100, some[0] * 100, some[1] * 100));
        });
    }

    private static double[] share(ServerPlayer p) {
        for (ServerPlayer x : List.of(p, mate)) RpgService.data(x).setXp(0);
        Mob z = AutoTest.spawn(p, EntityType.ZOMBIE, 5);
        CombatXp.record(z, p, z.getMaxHealth());
        CombatXp.distribute(z, p);
        z.discard();
        double solo = RpgSetting.get().combatXp(20, 5, 30) * ConfigManager.mob().tierDef(EntityType.ZOMBIE).xp();
        double[] out = new double[2];
        int i = 0;
        for (ServerPlayer x : List.of(p, mate)) out[i++] = RpgService.data(x).getXp() / solo
                / RpgSetting.get().classMultiplier(RpgService.data(x).getPlayerClass(), com.mmorpgcore.util.RpgRules.XpSource.COMBAT);
        return out;
    }

    /** 隊友在正前方 4 格，三隻殭屍圍在他旁邊。 */
    private static void place(ServerPlayer p) {
        for (Entity e : p.serverLevel().getEntities(p, p.getBoundingBox().inflate(80))) if (e != mate) e.discard();
        MOBS.clear();
        p.teleportTo(home.x, home.y, home.z);
        p.removeAllEffects();
        p.setYRot(0);
        p.setYHeadRot(0);
        p.setXRot(5);
        mate.removeAllEffects();
        mate.setTicksFrozen(0);
        mate.clearFire();
        mate.setDeltaMovement(Vec3.ZERO);
        mate.absMoveTo(home.x, home.y, home.z + 4, 180, 0);
        mate.invulnerableTime = 0;
        mate.setHealth(200);
        for (double[] at : new double[][] {{0, 5.5}, {1.5, 4}, {-1.5, 4}}) {
            Mob z = AutoTest.spawn(p, EntityType.ZOMBIE, 30);
            z.setNoAi(true);
            z.moveTo(home.x + at[0], home.y, home.z + at[1]);
            MOBS.add(z);
        }
        low = high = 200;
        push = 0;
        bad = null;
        start = p.server.getTickCount();
        watch = true;
    }

    private static boolean waited(int n) { return AutoTest.mc().getSingleplayerServer().getTickCount() - start >= n; }

    private static void result(String name, boolean fire) {
        watch = false;
        if (high > 200.5F && !fire) HEALED.add(name + String.format(Locale.ROOT, " +%.0f", high - 200));
        String what = (low < 199.5F ? String.format(Locale.ROOT, "扣血 %.1f ", 200 - low) : "") + (push > 0.38 ? String.format(Locale.ROOT, "擊退 %.2f ", push) : "") + (bad == null ? "" : bad);
        if (!what.isEmpty()) (fire ? HURT_ON : HURT).put(name, what);
    }

    private static void spell(AbstractSpell s, boolean fire) {
        int lv = Math.max(1, s.getMaxLevel());
        AutoTest.step(1, () -> AutoTest.srv(p -> {
            place(p);
            MagicData m = MagicData.getPlayerMagicData(p);
            m.resetCastingState();
            m.getPlayerCooldowns().clearCooldowns();
            m.setMana(100000);
            s.attemptInitiateCast(net.minecraft.world.item.ItemStack.EMPTY, lv, p.level(), p, CastSource.COMMAND, true, "mainhand");
        }));
        int wait = Math.min(200, s.getCastTime(lv) + 45);
        AutoTest.await(() -> waited(wait), 600, () -> AutoTest.srv(p -> result(s.getSpellResource().getPath(), fire)));
    }

    private static void gun(ServerPlayer p, String id) {
        GunTest.hold(p, GunItemBuilder.create().setId(ResourceLocation.fromNamespaceAndPath("tacz", id)).setAmmoCount(1).setAmmoInBarrel(false)
                .setFireMode(FireMode.SEMI).build(p.registryAccess()));
        start = p.server.getTickCount();
    }

    private static void shoot(String id, boolean fire) {
        AutoTest.step(1, () -> AutoTest.srv(p -> gun(p, id)));
        double[] hp = new double[1];
        int[] fired = new int[1];
        long[] ms = new long[1]; // 拔槍看的是真實時間，不是遊戲刻
        AutoTest.step(1, () -> ms[0] = System.currentTimeMillis());
        AutoTest.await(() -> System.currentTimeMillis() - ms[0] > 3000, 600, () -> AutoTest.srv(p -> {
            place(p);
            PartyService.resetDamage(p);
            for (Mob m : MOBS) { m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(2000); m.setHealth(m.getMaxHealth()); hp[0] += m.getHealth(); }
            // 瞄準右邊那隻，不讓隊友擋在彈道上
            fired[0] = GunTest.fire(p, MOBS.get(1)) ? 1 : 0;
            shotResult = GunTest.lastResult;
        }));
        AutoTest.await(() -> waited(60), 600, () -> AutoTest.srv(p -> {
            double lost = hp[0];
            int hit = 0;
            for (Mob m : MOBS) { lost -= m.getHealth(); if (m.getHealth() < m.getMaxHealth()) hit++; }
            PartyService.sync(p);
            HP[0] = lost;
            result("槍 " + id, fire);
            String mine = (fire ? HURT_ON : HURT).remove("槍 " + id);
            ok((fire ? "對照：友傷開啟時 " : "友傷關閉時 ") + id + " 爆炸" + (fire ? "會" : "不會") + "傷到隊友", fired[0] == 1 && hit > 1 && (mine != null) == fire,
                    "射擊 " + shotResult + "，炸到 " + hit + " 隻怪，隊友：" + (mine == null ? "沒事" : mine));
        }));
        AutoTest.step(10, () -> {
            double got = PartyPayload.current.members().get(0).damage();
            ok(id + " 範圍傷害全部算給開槍的人", Math.abs(got - HP[0]) < 1 && got > 0, String.format(Locale.ROOT, "怪扣血 %.1f，傷害表 %.1f", HP[0], got));
        });
    }

    private static final double[] HP = new double[1];
}
