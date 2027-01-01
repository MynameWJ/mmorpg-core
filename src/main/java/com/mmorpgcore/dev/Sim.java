package com.mmorpgcore.dev;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.ClassAbilities;
import com.mmorpgcore.logic.PartyService;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

/**
 * 無視窗戰鬥模擬 (runServerSim -Pscenario=sim -Ppart=...)：同一個世界開很多個互不影響的場地，
 * 模擬玩家是沒有連線的真 ServerPlayer，走一般玩家的攻擊、受傷、組隊流程。
 */
@GameTestHolder(MmorpgCore.MODID)
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class Sim {
    private Sim() {}

    static final boolean ON = "sim".equals(System.getProperty("mmorpgcore.scenario"));
    /** 在真的 MC 視窗裡打 (SimShow)。 */
    static final boolean SHOW = "show".equals(System.getProperty("mmorpgcore.scenario"));
    static final String PART = System.getProperty("mmorpgcore.part", "");

    /** 只是讓測試伺服器保持運作，模擬結束後由 finish 關閉。 */
    @PrefixGameTestTemplate(false)
    @GameTest(templateNamespace = "minecraft", template = "igloo/top", timeoutTicks = 100000000)
    public static void hold(GameTestHelper h) { if (!ON && !"liveserver".equals(System.getProperty("mmorpgcore.scenario"))) h.succeed(); }

    // ------------------------------------------------------------------ 模擬玩家
    static final class Bot {
        ServerPlayer p;
        EmbeddedChannel channel;
        String cls;
        int level, tier;
        Arena arena;
        double dealt, taken, healed, guarded, lowest = 1;
        final List<Double> hits = new ArrayList<>(); // 死前每一下掉多少血
        int diedAt = -1, nextUse, shots, struck = -99;
        /** 打法：0 一般、1 站定不動對打、2 拉打 (打一下退一下、遠程保持距離)。 */
        int style;
        boolean poor; // 運氣差的法師：只有兩個普通法術，等級也低
        boolean shield; // 舉盾擋、放下打
        Consumer<Bot> brain;
        Bot rival; // 玩家對打：打這個人，不打怪

        void reset() {
            dealt = taken = healed = guarded = 0;
            hits.clear();
            lowest = 1;
            diedAt = -1;
            nextUse = shots = 0;
            shield = poor = false;
            style = 0;
            brain = null;
            rival = null;
        }
    }

    /** 一場戰鬥。 */
    static final class Arena {
        String name;
        Vec3 pos;
        final List<Bot> bots = new ArrayList<>();
        final List<Mob> mobs = new ArrayList<>();
        int time, limit = 20 * 60;
        boolean ready, done, endless;
        double mobHealth;
        Consumer<Arena> setup = a -> {}, tick = a -> {}, end = a -> {};
    }

    static MinecraftServer server;
    static ServerLevel level;
    private static final List<Bot> POOL = new ArrayList<>();
    private static final Map<UUID, Bot> BY_ID = new HashMap<>();
    static final List<Arena> LIVE = new ArrayList<>();
    static final List<Runnable> BATCHES = new ArrayList<>();
    private static int batch, wait;
    private static boolean paused;
    static boolean realtime; // 槍械看真實時間，不能加速
    /** 大表用：TaC 的計時改成跟遊戲拍數走，電腦忙不忙都一樣準，也能加速。 */
    private static boolean gunClock;
    private static volatile long gunNanos;
    private static void gunClock() {
        try {
            Class<?> time = Class.forName("com.tacz.guns.util.time.GunTime");
            var field = time.getDeclaredField("CLOCK");
            field.setAccessible(true);
            Object old = field.get(null);
            Class<?> type = field.getType();
            var now = type.getMethod("nowNanos");
            gunNanos = (Long) now.invoke(old) + 1_000_000_000L;
            Object ours = java.lang.reflect.Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (o, m, a) -> switch (m.getName()) {
                case "nowNanos" -> gunNanos;
                case "hashCode" -> 1;
                case "equals" -> o == a[0];
                case "toString" -> "模擬時鐘";
                default -> m.invoke(old, a);
            });
            var get = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            get.setAccessible(true);
            var unsafe = (sun.misc.Unsafe) get.get(null);
            unsafe.putObjectVolatile(unsafe.staticFieldBase(field), unsafe.staticFieldOffset(field), ours);
            long a = (Long) time.getMethod("nowMillis").invoke(null);
            gunNanos += 50_000_000L;
            gunClock = (Long) time.getMethod("nowMillis").invoke(null) - a == 50;
        } catch (ReflectiveOperationException | RuntimeException e) { out("時鐘 " + e); }
        out("槍的時鐘：" + (gunClock ? "跟遊戲拍數" : "真實時間"));
    }
    private static long lastTick;
    private static int ticks, late; // 即時模式：總拍數、來不及跑完的拍數
    static int fails;

    static void out(String s) { System.out.println("[模擬] " + s); }
    static void check(String name, boolean ok, String info) {
        if (!ok) fails++;
        out((ok ? "PASS " : "FAIL ") + name + "  " + info);
    }
    static void cmd(ServerPlayer p, String c) {
        p.server.getCommands().performPrefixedCommand(p.createCommandSourceStack().withPermission(4).withSuppressedOutput(), c);
    }
    static String f(String fmt, Object... a) { return String.format(Locale.ROOT, fmt, a); }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void started(ServerStartedEvent e) {
        if (!ON) return;
        start(e.getServer());
        if ((PART.startsWith("grid@") || PART.startsWith("every@") || PART.startsWith("relicboss@") || PART.startsWith("fcaboss@") || PART.startsWith("real@") || PART.startsWith("take@")) && com.mmorpgcore.util.ModCompat.gunInstalled() && System.getenv("REALCLOCK") == null) gunClock();
        SimCases.register();
        out("開始 " + PART + "，設定：" + RpgSetting.get().modeName());
    }

    static void start(MinecraftServer from) {
        server = from;
        level = server.overworld();
        GameRules r = level.getGameRules();
        r.getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        r.getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        r.getRule(GameRules.RULE_MOBGRIEFING).set(false, server);
        r.getRule(GameRules.RULE_DOINSOMNIA).set(false, server);
        r.getRule(GameRules.RULE_DOENTITYDROPS).set(false, server);
        r.getRule(GameRules.RULE_DOMOBLOOT).set(false, server);
        r.getRule(GameRules.RULE_KEEPINVENTORY).set(true, server);
        level.setDayTime(18000); // 殭屍骷髏不會被太陽燒
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (LivingDamageEvent.Post d) -> {
            Bot v = BY_ID.get(d.getEntity().getUUID());
            if (v != null) {
                v.taken += d.getNewDamage();
                if (v.diedAt < 0 && (d.getSource().getEntity() instanceof Mob || d.getSource().getEntity() instanceof ServerPlayer o && o != v.p)) v.hits.add((double) d.getNewDamage());
            }
            if (System.getenv("SIMDMG") != null) out(f("傷害\t%d\t%s\t%.1f\t%s\t人 %s\t直接 %s", server.getTickCount(), d.getEntity().getType().toShortString(), d.getNewDamage(), d.getSource().typeHolder().unwrapKey().map(k -> k.location().toString()).orElse("?"), d.getSource().getEntity() == null ? "-" : d.getSource().getEntity().getType().toShortString(), d.getSource().getDirectEntity() == null ? "-" : d.getSource().getDirectEntity().getType().toShortString()));
            Entity by = d.getSource().getEntity();
            if (by != null && com.mmorpgcore.util.ModCompat.isLoaded(com.mmorpgcore.util.ModCompat.IRONS_SPELLBOOKS)) by = SimMods.summoner(by); // 召喚物的傷害算主人的
            Bot a = by == null ? null : BY_ID.get(by.getUUID());
            if (a != null && (v == null || v != a && a.rival == v)) a.dealt += d.getNewDamage();
            if (a != null && d.getNewDamage() > 2000) out("大傷害 " + d.getEntity().getType() + " 原始 " + d.getOriginalDamage() + " 實際 " + d.getNewDamage() + " 來源 " + d.getSource().getMsgId() + " 直接 " + d.getSource().getDirectEntity() + " " + StackWalker.getInstance().walk(s -> s.skip(3).limit(26).map(f -> f.getClassName().replaceAll(".*\\.", "") + "." + f.getMethodName()).filter(f -> !f.startsWith("EventBus") && !f.startsWith("Consumer")).toList()));
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (LivingHealEvent h) -> {
            Bot b = BY_ID.get(h.getEntity().getUUID());
            if (b != null) b.healed += Math.min(h.getAmount(), b.p.getMaxHealth() - b.p.getHealth());
        });
        ClassAbilities.onGuard = (p, v) -> { Bot b = BY_ID.get(p.getUUID()); if (b != null) b.guarded += v; };
    }

    @SubscribeEvent
    public static void tick(ServerTickEvent.Post e) {
        if (!ON && !SHOW || server == null) return;
        try {
            step();
        } catch (Throwable t) {
            t.printStackTrace();
            check("例外", false, t.toString());
            finish();
        }
    }

    private static void step() {
        for (Bot b : POOL) {
            if (b.arena == null) continue;
            if (!b.p.isRemoved() && b.p.isAlive()) try { b.p.doTick(); } catch (net.minecraft.ReportedException e) { if (!PART.startsWith("mix") && !PART.startsWith("grid@")) throw e; }
            b.channel.releaseOutbound();
            b.channel.outboundMessages().clear();
        }
        gunNanos += 50_000_000L;
        if (realtime && !SHOW && !gunClock) {
            long now = System.nanoTime(), left = 50_000_000L - (now - lastTick);
            ticks++;
            if (left < -5_000_000L) late++;
            if (left > 0) try { Thread.sleep(left / 1_000_000L, (int) (left % 1_000_000L)); } catch (InterruptedException x) { Thread.currentThread().interrupt(); }
            lastTick = System.nanoTime();
        }
        if (wait > 0) { wait--; return; }
        if (!LIVE.isEmpty() && !LIVE.get(0).ready) for (Arena a : LIVE) if (!level.isPositionEntityTicking(at(a, 0, 0, 0)) || !level.isPositionEntityTicking(at(a, 32, 0, 32))) {
            try { Thread.sleep(5); } catch (InterruptedException x) { Thread.currentThread().interrupt(); }
            return; // 等區塊真的開始運作，怪物才會動
        }
        boolean busy = false;
        for (Arena a : List.copyOf(LIVE)) {
            if (a.done) continue;
            busy = true;
            if (!a.ready) {
                a.ready = true;
                a.setup.accept(a);
                a.mobHealth = a.mobs.stream().mapToDouble(Mob::getHealth).sum();
                continue;
            }
            a.time++;
            for (Bot b : a.bots) {
                if (b.diedAt >= 0) continue;
                b.lowest = Math.min(b.lowest, b.p.getHealth() / b.p.getMaxHealth());
                if (!b.p.isAlive()) { b.diedAt = a.time; continue; }
                Vec3 out = b.p.position().subtract(a.pos).multiply(1, 0, 1); // 玩家也不能飛出場外，否則怪搆不到，等於無敵
                if (out.length() > 23) b.p.moveTo(a.pos.x + out.x * 23 / out.length(), b.p.getY(), a.pos.z + out.z * 23 / out.length(), b.p.getYRot(), b.p.getXRot());
                if (b.brain != null) b.brain.accept(b);
            }
            for (Mob m : a.mobs) { // 場地邊界：怪物不能退到玩家追不到的地方
                Vec3 off = m.position().subtract(a.pos).multiply(1, 0, 1);
                if (m.isAlive() && off.length() > 25) m.setPos(a.pos.x + off.x * 24 / off.length(), m.getY(), a.pos.z + off.z * 24 / off.length());
            }
            a.tick.accept(a);
            boolean win = !a.endless && !a.mobs.isEmpty() && a.mobs.stream().noneMatch(LivingEntity::isAlive);
            boolean lost = !a.bots.isEmpty() && a.bots.stream().allMatch(b -> b.diedAt >= 0);
            if (win || lost || a.time >= a.limit) {
                a.end.accept(a);
                a.done = true;
                a.mobs.forEach(Entity::discard);
            }
        }
        if (busy) return;
        if (SHOW && !LIVE.isEmpty() && !paused) { paused = true; wait = 50; return; } // 打完停一下，看得到結果
        paused = false;
        LIVE.clear();
        for (Bot b : POOL) if (b.arena != null) free(b);
        List<Entity> old = new ArrayList<>();
        for (Entity x : level.getAllEntities()) if (x != null && !(x instanceof ServerPlayer)) old.add(x);
        old.forEach(Entity::discard);
        if (batch >= BATCHES.size()) { finish(); return; }
        realtime = false;
        BATCHES.get(batch++).run();
        wait = 5;
    }

    static void finish() {
        if (ticks > 0) out("慢拍 " + late + "/" + ticks);
        out("結束，失敗 " + fails);
        if (SHOW) { SimShow.done(); server = null; return; }
        server.halt(false);
        ConfigManager.loadAll();
        Runtime.getRuntime().halt(0); // 不等存檔，這是一次性的測試世界
    }

    // ------------------------------------------------------------------ 建立場地與玩家
    static Arena arena(String name) {
        Arena a = new Arena();
        a.name = name;
        int i = LIVE.size();
        a.pos = new Vec3(i % 8 * 112 + 0.5, -60, i / 8 * 112 + 0.5);
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) level.setChunkForced((int) Math.floor(a.pos.x / 16) + x, (int) Math.floor(a.pos.z / 16) + z, true);
        LIVE.add(a);
        return a;
    }

    static Bot bot(Arena a, String cls, int lv) {
        Bot b = POOL.stream().filter(x -> x.arena == null).findFirst().orElse(null);
        if (b == null) {
            b = new Bot();
            GameProfile profile = new GameProfile(UUID.randomUUID(), "Bot" + POOL.size());
            CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
            b.p = new ServerPlayer(server, level, profile, ClientInformation.createDefault());
            Connection c = new Connection(PacketFlow.SERVERBOUND);
            b.channel = new EmbeddedChannel(c);
            NetworkRegistry.configureMockConnection(c);
            server.getPlayerList().placeNewPlayer(c, b.p, cookie);
            b.p.setGameMode(GameType.SURVIVAL);
            POOL.add(b);
            BY_ID.put(b.p.getUUID(), b);
        }
        b.reset();
        b.arena = a;
        b.cls = cls;
        b.level = lv;
        a.bots.add(b);
        ServerPlayer p = b.p;
        if (!p.isAlive() || p.isRemoved()) revive(b);
        try { // 剛出生的 3 秒無敵
            var spawn = ServerPlayer.class.getDeclaredField("spawnInvulnerableTime");
            spawn.setAccessible(true);
            spawn.setInt(p, 0);
        } catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
        double angle = a.bots.size() * 1.3;
        p.moveTo(a.pos.x + Math.cos(angle) * 2, a.pos.y, a.pos.z - 6 + Math.sin(angle) * 2, 0, 0);
        level.getChunkSource().move(p);
        p.removeAllEffects();
        p.getInventory().clearContent();
        PlayerRpgData d = RpgService.data(p);
        d.setRace("NONE");
        d.setPlayerClass(cls);
        d.setFocus("CHEF");
        for (String j : com.mmorpgcore.util.RpgRules.JOBS) d.setLifeXp(j, 0);
        d.resetStats();
        d.setLevel(lv);
        for (String k : List.of("MELEE", "RANGED", "MAGIC")) d.addProficiencyExp(k, RpgSetting.get().profThreshold(lv / 2) - d.getProficiencyExp(k));
        points(b);
        gear(b, lv >= 60 ? 4 : lv >= 45 ? 3 : lv >= 30 ? 2 : lv >= 15 ? 1 : 0);
        p.getFoodData().setFoodLevel(18); // 只有慢速自然回血
        p.getFoodData().setSaturation(0);
        AttributeUpdater.reapply(p);
        p.setHealth(p.getMaxHealth());
        return b;
    }

    private static void revive(Bot b) {
        ServerPlayer old = b.p;
        BY_ID.remove(old.getUUID());
        ServerPlayer fresh = server.getPlayerList().respawn(old, false, Entity.RemovalReason.KILLED);
        fresh.connection.player = fresh;
        b.p = fresh;
        BY_ID.put(fresh.getUUID(), b);
    }

    private static void free(Bot b) {
        PartyService.leave(b.p);
        b.arena = null;
        if (!b.p.isAlive()) revive(b);
        b.p.moveTo(b.p.getX(), 300, b.p.getZ()); // 移開，不影響下一批
    }

    static void party(Arena a) {
        ServerPlayer leader = a.bots.get(0).p;
        for (Bot b : a.bots.subList(1, a.bots.size())) {
            PartyService.invite(leader, b.p);
            PartyService.accept(b.p);
        }
    }

    static String mainStat(String cls) {
        return switch (cls) {
            case "WARRIOR", "ASSASSIN", "GUARDIAN" -> "STR";
            case "MAGE" -> "INT";
            default -> "DEX";
        };
    }

    /** 輸出職業：一半主屬性、三分之一體質、其餘敏捷。守護者和牧師以體質為主。 */
    static void points(Bot b) {
        PlayerRpgData d = RpgService.data(b.p);
        int pts = 3 * (b.level - 1);
        boolean tank = b.cls.equals("GUARDIAN") || b.cls.equals("PRIEST");
        int vit = tank ? pts * 6 / 10 : pts / 3, main = tank ? pts * 3 / 10 : pts / 2;
        if (b.cls.equals("ASSASSIN")) { vit = pts / 5; main = pts / 2; }
        d.setStat("VIT", vit);
        d.setStat(mainStat(b.cls), main);
        d.setStat("AGI", pts - vit - main);
    }

    static ItemStack item(String id) { return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id))); }

    static ItemStack enchant(ItemStack s, ResourceKey<Enchantment> key, int lv) {
        if (lv > 0) s.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(key), lv);
        s.set(DataComponents.UNBREAKABLE, new Unbreakable(false));
        return s;
    }

    static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    static final String[] PIECE = {"helmet", "chestplate", "leggings", "boots"};
    /** 1、15、30、45、60 級的裝備：皮、鐵、鐵＋附魔、鑽、鑽＋滿附魔。 */
    static final String[] ARMOR = {"leather", "iron", "iron", "diamond", "diamond"};
    static final String[] SWORD = {"stone", "iron", "iron", "diamond", "diamond"};
    static final int[] PROT = {0, 0, 2, 2, 4}, SHARP = {0, 0, 2, 3, 5};

    static void armor(LivingEntity e, String mat, int prot) {
        for (int i = 0; i < 4; i++) e.setItemSlot(SLOTS[i], enchant(item("minecraft:" + mat + "_" + PIECE[i]), Enchantments.PROTECTION, prot));
    }

    static void gear(Bot b, int tier) {
        b.tier = tier;
        armor(b.p, ARMOR[tier], PROT[tier]);
        switch (b.cls) {
            case "ARCHER", "PRIEST" -> {
                b.p.setItemInHand(InteractionHand.MAIN_HAND, enchant(new ItemStack(Items.BOW), Enchantments.POWER, SHARP[tier]));
                for (int i = 9; i < 14; i++) b.p.getInventory().setItem(i, new ItemStack(Items.ARROW, 64));
                b.brain = Sim::archer;
            }
            case "MAGE" -> SimMods.mage(b);
            case "GUNNER" -> SimMods.gunner(b);
            default -> sword(b);
        }
    }

    static void sword(Bot b) {
        b.p.setItemInHand(InteractionHand.MAIN_HAND, enchant(item("minecraft:" + SWORD[b.tier] + "_sword"), Enchantments.SHARPNESS, SHARP[b.tier]));
        b.brain = Sim::melee;
    }

    // ------------------------------------------------------------------ 怪物
    static Mob mob(Arena a, String id, int lv, double dx, double dz) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(ResourceLocation.parse(id));
        Mob m = (Mob) type.create(level);
        m.moveTo(a.pos.x + dx, a.pos.y, a.pos.z + dz, 180, 0);
        m.setPersistenceRequired();
        // 這個模組的 Boss 要走正常生成流程，血量攻擊才照它的設定、雪怪才會醒
        if (id.startsWith("block_factorys_bosses:")) m.finalizeSpawn(level, level.getCurrentDifficultyAt(m.blockPosition()), net.minecraft.world.entity.MobSpawnType.SPAWN_EGG, null);
        level.addFreshEntity(m);
        com.mmorpgcore.data.MobLevelData d = m.getData(com.mmorpgcore.data.ModAttachments.MOB_DATA);
        d.setLevel(lv);
        d.setBody(0);
        d.markInitialized();
        com.mmorpgcore.logic.MobScaling.apply(m, lv, ConfigManager.mob());
        m.setHealth(m.getMaxHealth());
        a.mobs.add(m);
        Bot near = a.bots.isEmpty() ? null : a.bots.get(0);
        if (near != null) anger(m, near.p);
        return m;
    }

    static void anger(Mob m, ServerPlayer p) {
        if (m instanceof Warden && m.getTarget() == p) return; // 重複激怒會讓音波一直重新倒數，永遠放不出來
        m.setTarget(p);
        if (m instanceof Warden w) {
            w.increaseAngerAt(p, 150, false);
            w.getBrain().setMemoryWithExpiry(net.minecraft.world.entity.ai.memory.MemoryModuleType.DIG_COOLDOWN, net.minecraft.util.Unit.INSTANCE, 12000L);
            w.setAttackTarget(p);
        }
    }

    /** 穿裝備的殭屍或骷髏：依等級給鐵或鑽石套與附魔武器。 */
    static Mob geared(Arena a, boolean bow, int lv, double dx, double dz) {
        Mob m = mob(a, bow ? "minecraft:skeleton" : "minecraft:zombie", lv, dx, dz);
        int t = lv >= 60 ? 4 : lv >= 45 ? 3 : lv >= 30 ? 2 : 1;
        armor(m, ARMOR[t], PROT[t]);
        m.setItemSlot(EquipmentSlot.MAINHAND, bow ? enchant(new ItemStack(Items.BOW), Enchantments.POWER, SHARP[t])
                : enchant(item("minecraft:" + SWORD[t] + "_sword"), Enchantments.SHARPNESS, SHARP[t]));
        if (m instanceof AbstractSkeleton s) s.reassessWeaponGoal();
        return m;
    }

    // ------------------------------------------------------------------ 玩家的簡單 AI
    static LivingEntity target(Bot b) {
        if (b.rival != null) return b.rival.p.isAlive() ? b.rival.p : null;
        LivingEntity best = null;
        for (Mob m : b.arena.mobs) if (m.isAlive() && (best == null || m.distanceToSqr(b.p) < best.distanceToSqr(b.p))) best = m;
        return best;
    }

    static void look(ServerPlayer p, Vec3 at) {
        Vec3 d = at.subtract(p.getEyePosition());
        p.setYRot((float) -Math.toDegrees(Math.atan2(d.x, d.z)));
        p.setYHeadRot(p.getYRot());
        p.setXRot((float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
    }

    /** 朝目標走 (speed > 0) 或後退，不會離開場地。 */
    static void walk(Bot b, Vec3 to, double speed) {
        if (b.style == 1) return;
        Vec3 d = to.subtract(b.p.position()).multiply(1, 0, 1);
        if (d.length() < 0.01) return;
        Vec3 next = b.p.position().add(d.normalize().scale(speed));
        Vec3 off = b.p.position().subtract(b.arena.pos).multiply(1, 0, 1);
        if (next.subtract(b.arena.pos).horizontalDistance() > 21 && next.subtract(b.arena.pos).horizontalDistance() > off.length()) { // 到邊了就沿著邊繞
            Vec3 side = new Vec3(-off.z, 0, off.x).normalize();
            if (side.dot(d) < 0) side = side.reverse();
            next = b.p.position().add(side.scale(speed));
        }
        b.p.moveTo(next.x, b.arena.pos.y, next.z, b.p.getYRot(), b.p.getXRot());
    }

    static double gap(Bot b, LivingEntity m) { return Math.sqrt(m.getBoundingBox().distanceToSqr(b.p.getEyePosition())); }

    static void melee(Bot b) {
        LivingEntity m = target(b);
        if (m == null) return;
        look(b.p, m.getBoundingBox().getCenter());
        double speed = b.p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) * 2.8;
        if (b.style == 2 && b.p.getAttackStrengthScale(0) < 0.85) { if (gap(b, m) < 5) walk(b, b.p.position().scale(2).subtract(m.position()), speed); } // 冷卻時退開，快好了再上
        else if (gap(b, m) > 2.6) walk(b, m.position(), speed);
        boolean strike = b.p.getAttackStrengthScale(0) >= 1 && gap(b, m) <= 3.0 && (m.invulnerableTime <= 10 || b.arena.bots.size() == 1 && b.arena.time - b.struck >= 10); // 怪還紅著時不揮；中毒、凋零讓怪一直閃紅時，真人還是會照自己的節奏揮
        if (b.shield) { // 揮刀的那一刻放下盾牌
            if (strike) b.p.stopUsingItem();
            else if (!b.p.isUsingItem()) b.p.startUsingItem(InteractionHand.OFF_HAND);
        }
        if (strike) { double was = b.dealt; if (System.getenv("SIMDMG") != null) out(f("按\t%d\t怪無敵%d", server.getTickCount(), m.invulnerableTime)); b.p.attack(m); if (b.dealt > was) b.struck = b.arena.time; }
    }

    static void archer(Bot b) {
        LivingEntity m = target(b);
        if (m == null) return;
        double far = b.p.distanceTo(m);
        Vec3 aim = m.getBoundingBox().getCenter().add(m.getDeltaMovement().multiply(1, 0, 1).scale(far / 3.0)).add(0, far * far * 0.0028, 0);
        look(b.p, aim);
        double speed = b.p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
        if (gap(b, m) < (b.style == 2 ? 12 : 7)) walk(b, b.p.position().scale(2).subtract(m.position()), speed * (b.p.isUsingItem() ? 0.5 : 2.2)); // 邊拉弓邊退
        else if (far > 18) walk(b, m.position(), speed * 0.5);
        if (!b.p.isUsingItem()) b.p.gameMode.useItem(b.p, level, b.p.getMainHandItem(), InteractionHand.MAIN_HAND);
        else if (b.p.getTicksUsingItem() >= 21) {
            b.p.releaseUsingItem();
            b.shots++;
        }
    }

    static boolean stunned(Bot b) { return b.p.hasEffect(MobEffects.MOVEMENT_SLOWDOWN); }
    static BlockPos at(Arena a, int x, int y, int z) { return BlockPos.containing(a.pos).offset(x, y, z); }
    static AABB box(Arena a) { return new AABB(a.pos, a.pos).inflate(40); }
}
