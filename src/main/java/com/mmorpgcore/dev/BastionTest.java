package com.mmorpgcore.dev;

import com.mmorpgcore.compat.GunCompat;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgMobSetting;
import com.mmorpgcore.data.MobLevelData;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.logic.MobScaling;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.hoglin.Hoglin;
import net.minecraft.world.entity.monster.piglin.AbstractPiglin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/** 豬布林遺跡 (runClientUser -Pscenario=bastion)：60 級、鑽石全套保護 IV，量被打幾下會死、打死要幾發。 */
final class BastionTest {
    private BastionTest() {}

    private static final String[] BUILD = {"鐵裝", "鑽裝", "鑽裝保護IV", "精靈全靈巧鑽裝保護IV"};
    private static final String[] MOBS = {"豬布獸", "蠻兵", "豬布林(劍)", "豬布林(弩)", "殭屍", "殭屍全鑽IV+鑽劍V", "殭屍獄髓IV+獄髓劍V", "骷髏弓", "骷髏全鑽IV+力量V", "監守者", "凋零骷髏"};
    private static final String[][] GUNS = {{"tacz:m249", "100"}, {"tacz:ak47", "30"}, {"bluearchive:hina", "200"}};

    private static final List<double[]> HITS = new ArrayList<>(); // tick, 上限前, 實際
    private static final List<Mob> LIVE = new ArrayList<>();
    private static final String PART = System.getProperty("mmorpgcore.part", "");
    private static boolean on;
    private static double before;
    private static int start, shots;
    private static Vec3 home;

    static void steps() {
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (LivingDamageEvent.Pre e) -> {
            if (on && e.getEntity() instanceof ServerPlayer) before = e.getNewDamage();
        });
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post e) -> {
            if (WATCH != null && e.getEntity() instanceof ServerPlayer && e.getNewDamage() > 0) WATCH.hit(e.getNewDamage(), e.getSource().getEntity() != null);
            if (on && e.getEntity() instanceof ServerPlayer p && e.getSource().getEntity() instanceof Mob) {
                HITS.add(new double[] {p.tickCount, before, e.getNewDamage()});
                p.setHealth(p.getMaxHealth()); // 不死，另外累計
            }
        });
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            for (String c : List.of("gamerule doMobSpawning false", "gamerule doDaylightCycle false", "gamerule mobGriefing false",
                    "gamerule naturalRegeneration false", "time set 18000")) AutoTest.cmd(p, c);
            home = new Vec3(p.getBlockX() + 0.5, p.getBlockY(), p.getBlockZ() + 0.5);
        }));
        if (PART.isEmpty() || PART.contains("arena")) {
            for (int b = 0; b <= 2; b += 2) {
                for (int m = 0; m < MOBS.length; m++) taken(b, 60, m);
                taken(b, 60, 0, 1, 2, 3);
                if (b == 0 || b == 3) for (int m : new int[] {4, 5, 8, 9}) taken(b, 17, m);
                if (b == 2) for (String[] g : GUNS) for (int m : new int[] {0, 1, 2, 4, 5, 6, 8}) kill(b, g, m);
            }
        }
        if (PART.equals("gear")) gearTable();
        if (PART.equals("wither")) for (String rate : new String[] {"0", "1.5"}) for (int[] c : new int[][] {{40, 0}, {40, 15}, {60, 15}, {60, 40}}) for (int m : new int[] {-1, 9}) wither(rate, c[0], c[1], m);
        if (PART.equals("boss")) for (String[] g : GUNS) kill(2, g, 9);
        if (PART.isEmpty() || PART.contains("mods")) modded();
        if (PART.isEmpty() || PART.contains("ruin")) ruin();
        AutoTest.step(5, AutoTest::finish);
    }

    private static void ready(ServerPlayer p, int b) {
        on = false;
        for (Entity e : p.serverLevel().getEntities(p, p.getBoundingBox().inflate(80))) e.discard();
        LIVE.clear();
        HITS.clear();
        p.teleportTo(home.x, home.y, home.z);
        p.setDeltaMovement(Vec3.ZERO);
        AutoTest.flatten(p);
        gear(p, b);
    }

    private static void gear(ServerPlayer p, int b) {
        AutoTest.equip(p, 2); // 鑽石
        for (EquipmentSlot s : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
            ItemStack a = new ItemStack(p.getItemBySlot(s).getItem());
            if (b == 0) a = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(BuiltInRegistries.ITEM.getKey(a.getItem()).getPath().replace("diamond", "iron"))));
            if (b >= 2) a.enchant(AutoTest.ench(p, Enchantments.PROTECTION), 4);
            a.set(DataComponents.UNBREAKABLE, new Unbreakable(false));
            p.setItemSlot(s, a);
        }
        p.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        PlayerRpgData d = RpgService.data(p);
        d.setRace(b == 3 ? "ELF" : "NONE");
        d.setPlayerClass("GUNNER");
        d.resetStats();
        d.setLevel(60);
        d.setStat("DEX", b == 3 ? 177 : 120);
        if (b != 3) {
            d.setStat("AGI", 30);
            d.setStat("VIT", 27);
        }
        d.addProficiencyExp("RANGED", RpgSetting.get().profThreshold(b == 3 ? 3 : AutoTest.PROF[3]) - d.getProficiencyExp("RANGED"));
        AttributeUpdater.reapply(p);
        start = p.tickCount;
    }

    private static Mob mob(ServerPlayer p, int m, int level, double dx, double dz) {
        EntityType<? extends Mob> type = m == 0 ? EntityType.HOGLIN : m == 1 ? EntityType.PIGLIN_BRUTE : m >= 4 && m <= 6 ? EntityType.ZOMBIE
                : m == 7 || m == 8 ? EntityType.SKELETON : m == 9 ? EntityType.WARDEN : m == 10 ? EntityType.WITHER_SKELETON : EntityType.PIGLIN;
        Mob x = AutoTest.spawn(p, type, level);
        if (x instanceof Hoglin h) h.setImmuneToZombification(true);
        if (x instanceof AbstractPiglin h) h.setImmuneToZombification(true);
        if (m == 5 || m == 6 || m == 8) {
            String mat = m == 6 ? "netherite" : "diamond";
            String[] part = {"helmet", "chestplate", "leggings", "boots"};
            EquipmentSlot[] slot = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
            for (int i = 0; i < 4; i++) {
                ItemStack a = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(mat + "_" + part[i])));
                a.enchant(AutoTest.ench(p, Enchantments.PROTECTION), 4);
                x.setItemSlot(slot[i], a);
            }
        }
        ItemStack held = m == 5 ? enchanted(p, Items.DIAMOND_SWORD, Enchantments.SHARPNESS) : m == 6 ? enchanted(p, Items.NETHERITE_SWORD, Enchantments.SHARPNESS)
                : m == 7 ? new ItemStack(Items.BOW) : m == 8 ? enchanted(p, Items.BOW, Enchantments.POWER) : m == 10 ? new ItemStack(Items.STONE_SWORD) : m == 1 ? new ItemStack(Items.GOLDEN_AXE) : m == 2 ? new ItemStack(Items.GOLDEN_SWORD) : m == 3 ? new ItemStack(Items.CROSSBOW) : ItemStack.EMPTY;
        x.setItemSlot(EquipmentSlot.MAINHAND, held);
        if (x instanceof AbstractSkeleton s) s.reassessWeaponGoal();
        if (x instanceof Warden w) {
            w.increaseAngerAt(p, 150, false);
            w.getBrain().setMemoryWithExpiry(net.minecraft.world.entity.ai.memory.MemoryModuleType.DIG_COOLDOWN, net.minecraft.util.Unit.INSTANCE, 1200L);
            w.setAttackTarget(p);
        }
        x.moveTo(p.getX() + dx, p.getY(), p.getZ() + dz);
        LIVE.add(x);
        return x;
    }

    private static ItemStack enchanted(ServerPlayer p, net.minecraft.world.item.Item item, ResourceKey<Enchantment> key) {
        ItemStack s = new ItemStack(item);
        s.enchant(AutoTest.ench(p, key), 5);
        return s;
    }

    private static boolean waited(int ticks) {
        boolean[] ok = new boolean[1];
        AutoTest.srv(p -> ok[0] = p.tickCount - start >= ticks);
        return ok[0];
    }

    /** 站著不動、不補血 15 秒，看第幾下、幾秒會死。 */
    private static void taken(int b, int level, int... mobs) {
        AutoTest.step(5, () -> AutoTest.srv(p -> ready(p, b)));
        AutoTest.await(() -> waited(40), 400, () -> AutoTest.srv(p -> {
            p.setHealth(p.getMaxHealth());
            for (int i = 0; i < mobs.length; i++) mob(p, mobs[i], level, (i - (mobs.length - 1) / 2.0) * 2, 5).setNoAi(false);
            start = p.tickCount;
            on = true;
            AutoTest.cmd(p, "tick rate 100");
        }));
        AutoTest.await(() -> waited(mobs[0] == 9 ? 600 : 300), 1200, () -> AutoTest.srv(p -> {
            on = false;
            AutoTest.cmd(p, "tick rate 20");
            double max = p.getMaxHealth(), sum = 0, raw = 0, top = 0, topRaw = 0, rawSum = 0;
            int die = 0, dieRaw = 0;
            double sec = 0;
            for (int i = 0; i < HITS.size(); i++) {
                double[] h = HITS.get(i);
                sum += h[2];
                rawSum += h[1];
                top = Math.max(top, h[2]);
                topRaw = Math.max(topRaw, h[1]);
                if (die == 0 && sum >= max - 0.01) {
                    die = i + 1;
                    sec = (h[0] - HITS.get(0)[0]) / 20;
                }
                if (dieRaw == 0 && rawSum >= max - 0.01) dieRaw = i + 1;
            }
            StringBuilder name = new StringBuilder();
            for (int m : mobs) name.append(MOBS[m]).append(' ');
            AutoTest.check("挨打 Lv." + level + " " + BUILD[b] + " " + name, !HITS.isEmpty(), String.format(Locale.ROOT,
                    "玩家血 %.0f　命中 %d　每下平均 %.1f 最高 %.1f　沒上限時平均 %.1f 最高 %.1f　第 %d 下死 (%.1f 秒，沒上限第 %d 下)",
                    max, HITS.size(), sum / Math.max(1, HITS.size()), top, rawSum / Math.max(1, HITS.size()), topRaw, die, sec, dieRaw));
        }));
    }

    /** 站著不動被 Boss 打 (m = -1 是凋零)：紀錄每一下的間隔、傷害與倒下的秒數。凋零效果也算。 */
    private static void wither(String rate, int lv, int vit, int m) {
        List<String> log = new ArrayList<>();
        double[] sum = new double[3]; // 累計、死亡秒數、最後一下
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            ready(p, 0);
            PlayerRpgData d = RpgService.data(p);
            int pts = 3 * (lv - 1);
            d.setLevel(lv);
            d.setStat("AGI", 0);
            d.setStat("VIT", pts * vit / 100);
            d.setStat("DEX", pts - pts * vit / 100);
            AttributeUpdater.reapply(p);
            AutoTest.cmd(p, "rpg admin set mob difficulty burst_relief " + rate);
            p.removeAllEffects();
            start = p.tickCount;
        }));
        AutoTest.await(() -> waited(30), 400, () -> AutoTest.srv(p -> {
            p.setHealth(p.getMaxHealth());
            Mob w = m < 0 ? AutoTest.spawn(p, EntityType.WITHER, lv) : mob(p, m, lv, 0, 5);
            if (m < 0) { w.moveTo(p.getX(), p.getY() + 3, p.getZ() + 12); w.setTarget(p); LIVE.add(w); }
            w.setNoAi(false);
            start = p.tickCount;
            sum[1] = -1;
            AutoTest.cmd(p, "tick rate 80");
            WATCH = (e, by) -> {
                float t = (p.tickCount - start) / 20F;
                sum[0] += e;
                if (sum[1] < 0 && sum[0] >= p.getMaxHealth()) sum[1] = t;
                if (by) log.add(String.format(Locale.ROOT, "%.1f秒:%.1f", t, e));
                p.setHealth(p.getMaxHealth());
            };
        }));
        AutoTest.await(() -> waited(m < 0 ? 300 : 600), 1200, () -> AutoTest.srv(p -> {
            WATCH = null;
            AutoTest.cmd(p, "tick rate 20");
            AutoTest.check("Boss 遞減" + rate + " Lv." + lv + " 體質" + vit + "% " + (m < 0 ? "凋零" : MOBS[m]), !log.isEmpty(), String.format(Locale.ROOT, "血 %.0f　%.1f 秒倒　15 秒共 %.0f 傷　%s",
                    p.getMaxHealth(), sum[1], sum[0], log.subList(0, Math.min(12, log.size()))));
            AutoTest.cmd(p, "rpg admin default mob difficulty burst_relief");
        }));
    }

    private interface Watch { void hit(double amount, boolean byMob); }
    private static Watch WATCH;

    private static void gun(ServerPlayer p, String[] gun) {
        ResourceLocation id = ResourceLocation.parse(gun[0]);
        for (int s = 10; s < 34; s++) {
            ItemStack a = AmmoItemBuilder.create().setId(GunCompat.gun(id).ammo()).setCount(1).build();
            a.setCount(a.getMaxStackSize());
            p.getInventory().setItem(s, a);
        }
        GunTest.hold(p, GunItemBuilder.create().setId(id).setAmmoCount(Integer.parseInt(gun[1])).setAmmoInBarrel(true)
                .setFireMode(FireMode.AUTO).build(p.registryAccess()));
    }

    private static void kill(int b, String[] gun, int m) {
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            ready(p, b);
            gun(p, gun);
            shots = 0;
        }));
        float[] hp = new float[1];
        AutoTest.await(() -> waited(50), 400, () -> AutoTest.srv(p -> {
            Mob target = mob(p, m, 60, 0, 7);
            if (m == 9) target.setNoAi(true); // 只量打死要多久，避免貼身重疊時子彈穿過
            hp[0] = target.getMaxHealth();
            start = p.tickCount;
        }));
        AutoTest.await(() -> {
            AutoTest.srv(p -> { if (LIVE.get(0).isAlive() && GunTest.fire(p, LIVE.get(0))) shots++; });
            return !LIVE.get(0).isAlive();
        }, 1800, () -> AutoTest.srv(p -> AutoTest.check("開槍 " + BUILD[b] + " " + gun[0] + " 打 " + MOBS[m], !LIVE.get(0).isAlive(),
                String.format(Locale.ROOT, "怪血 %.0f 剩 %.0f　%.1f 秒　扣板機 %d 次　每秒 %.1f", hp[0], LIVE.get(0).getHealth(), (p.tickCount - start) / 20.0, shots,
                        (hp[0] - LIVE.get(0).getHealth()) / Math.max(0.05, (p.tickCount - start) / 20.0)))));
    }

    // ------------------------------------------------------------------ 各種裝備被打幾下會死
    private static void gearTable() {
        String[][] sets = {{"皮革", "leather", "0"}, {"鐵裝", "iron", "0"}, {"鐵裝保護II", "iron", "2"}, {"鑽裝", "diamond", "0"}, {"鑽裝保護II", "diamond", "2"}, {"鑽裝保護IV", "diamond", "4"}, {"獄髓保護IV", "netherite", "4"}};
        for (int[] c : new int[][] {{60, 15}, {30, 15}, {60, 0}, {60, 33}, {60, 60}}) for (String[] set : sets) {
            int lv = c[0], vit = c[1];
            if (vit != 15 && !set[0].equals("鐵裝") && !set[0].equals("鑽裝保護IV")) continue;
            AutoTest.step(2, () -> AutoTest.srv(p -> {
                ready(p, 1);
                PlayerRpgData d = RpgService.data(p);
                AutoTest.cmd(p, "rpg admin set mob difficulty crowd_relief 0"); // 各種怪接連出手，不算圍毆
                int pts = 3 * (lv - 1);
                d.setLevel(lv);
                d.setStat("VIT", pts * vit / 100);
                d.setStat("DEX", pts - pts * vit / 100);
                AttributeUpdater.reapply(p);
                String[] part = {"helmet", "chestplate", "leggings", "boots"};
                EquipmentSlot[] slot = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
                for (int i = 0; i < 4; i++) {
                    ItemStack a = new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(set[1] + "_" + part[i])));
                    if (!set[2].equals("0")) a.enchant(AutoTest.ench(p, Enchantments.PROTECTION), Integer.parseInt(set[2]));
                    a.set(DataComponents.UNBREAKABLE, new Unbreakable(false));
                    p.setItemSlot(slot[i], a);
                }
                start = p.tickCount;
            }));
            AutoTest.await(() -> waited(15), 200, () -> AutoTest.srv(p -> {
                Object[][] hit = {{"殭屍", EntityType.ZOMBIE, 3F}, {"豬布獸", EntityType.HOGLIN, 6F}, {"豬布林劍", EntityType.PIGLIN, 9F}, {"殭屍鑽劍V", EntityType.ZOMBIE, 13F},
                        {"蠻兵", EntityType.PIGLIN_BRUTE, 13F}, {"監守者近戰", EntityType.WARDEN, 30F}, {"監守者音波", EntityType.WARDEN, 10F}, {"苦力怕", EntityType.CREEPER, 43F}};
                StringBuilder sb = new StringBuilder();
                for (Object[] h : hit) {
                    @SuppressWarnings("unchecked") Mob x = AutoTest.spawn(p, (EntityType<? extends Mob>) h[1], lv);
                    double sum = 0;
                    for (int i = 0; i < 20; i++) {
                        p.setHealth(p.getMaxHealth());
                        p.invulnerableTime = 0;
                        p.hurt(h[0].equals("監守者音波") ? p.damageSources().sonicBoom(x) : h[1] == EntityType.CREEPER ? p.damageSources().explosion(x, x) : p.damageSources().mobAttack(x), (Float) h[2]);
                        sum = Math.max(sum, p.getMaxHealth() - p.getHealth());
                    }
                    sb.append(h[0]).append(String.format(Locale.ROOT, " %.0f下　", Math.ceil(p.getMaxHealth() / Math.max(0.01, sum) - 0.01)));
                    x.discard();
                }
                p.setHealth(p.getMaxHealth());
                AutoTest.check("裝備 Lv." + lv + " 體質" + vit + "% " + set[0], true, "血 " + Math.round(p.getMaxHealth()) + "　" + sb);
            }));
        }
    }

    // ------------------------------------------------------------------ 模組怪
    private static void modded() {
        AutoTest.step(5, () -> AutoTest.srv(p -> ready(p, 1)));
        AutoTest.await(() -> waited(40), 400, () -> AutoTest.srv(p -> {
            RpgMobSetting ms = ConfigManager.mob();
            for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                String id = EntityType.getKey(type).toString();
                if (id.startsWith("minecraft:") || !ms.isMobEnabled(type)) continue;
                try {
                    if (!(type.create(p.serverLevel()) instanceof Mob)) continue;
                    @SuppressWarnings("unchecked") Mob x = AutoTest.spawn(p, (EntityType<? extends Mob>) type, 60);
                    MobLevelData d = x.getData(ModAttachments.MOB_DATA);
                    double base = x.getAttributeBaseValue(Attributes.MAX_HEALTH);
                    double raw = x.getAttribute(Attributes.ATTACK_DAMAGE) == null ? 0 : x.getAttributeValue(Attributes.ATTACK_DAMAGE);
                    on = true;
                    HITS.clear();
                    p.invulnerableTime = 0;
                    if (raw > 0) p.hurt(p.damageSources().mobAttack(x), (float) raw);
                    on = false;
                    double hit = HITS.isEmpty() ? 0 : HITS.get(0)[2], nocap = HITS.isEmpty() ? 0 : HITS.get(0)[1];
                    AutoTest.check("模組怪 " + id, true, String.format(Locale.ROOT, "%s 原血 %.0f → %.0f 血　原傷 %.0f → 打你 %.1f (沒上限 %.1f)　%.0f 下死",
                            ms.tier(type), base, x.getMaxHealth() * d.getGuard(), raw, hit, nocap, hit <= 0 ? 0 : Math.ceil(p.getMaxHealth() / hit - 0.01)));
                    x.discard();
                } catch (Throwable t) {
                    AutoTest.check("模組怪 " + id, true, "無法生成 " + t);
                }
                on = false;
            }
        }));
    }

    // ------------------------------------------------------------------ 真的堡壘遺跡
    private static final Set<Integer> SEEN = new HashSet<>();
    private static final BlockPos RUIN = new BlockPos(0, 40, 0);
    private static int kills, deaths, quiet, before0, fights;
    private static float lost;
    private static boolean live;

    private static void ruin() {
        NeoForge.EVENT_BUS.addListener((LivingDeathEvent e) -> {
            if (!live) return;
            if (e.getEntity() instanceof ServerPlayer p) {
                AutoTest.check("遺跡死亡紀錄", true, "被 " + e.getSource().getEntity() + " 打死，已戰鬥 " + (p.tickCount - start) / 20 + " 秒");
                e.setCanceled(true);
                p.setHealth(p.getMaxHealth());
                deaths++;
            } else if (e.getSource().getEntity() instanceof ServerPlayer) kills++;
        });
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post e) -> {
            if (live && e.getEntity() instanceof ServerPlayer) lost += e.getNewDamage();
        });
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            ready(p, 1);
            AutoTest.cmd(p, "gamerule naturalRegeneration true");
            p.setInvulnerable(true);
            p.setNoGravity(true);
            ServerLevel n = p.server.getLevel(Level.NETHER);
            p.teleportTo(n, 0.5, 100, 0.5, 0, 0);
            AutoTest.cmd(p, "execute in minecraft:the_nether run forceload add -112 -112 112 112");
        }));
        AutoTest.step(400, () -> AutoTest.srv(p -> {
            AutoTest.cmd(p, "execute in minecraft:the_nether run place structure minecraft:bastion_remnant 0 40 0");
        }));
        AutoTest.step(200, () -> AutoTest.srv(p -> AutoTest.check("堡壘遺跡生成", !natives(p).isEmpty(), natives(p).size() + " 隻豬布林類")));
        for (int b = 0; b < 2; b++) for (int k = 0; k < 4; k++) encounter(b);
    }

    private static List<Mob> natives(ServerPlayer p) {
        List<Mob> out = new ArrayList<>();
        for (Entity e : p.serverLevel().getAllEntities()) {
            if (e.isAlive() && (e instanceof AbstractPiglin || e instanceof Hoglin) && Math.abs(e.getX()) < 110 && Math.abs(e.getZ()) < 110) out.add((Mob) e);
        }
        return out;
    }

    private static void encounter(int b) {
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            live = false;
            Vec3 stay = p.position();
            List<Mob> all = natives(p);
            all.removeIf(m -> SEEN.contains(m.getId()));
            all.sort((x, y) -> Boolean.compare(y instanceof Hoglin || !(y instanceof net.minecraft.world.entity.monster.piglin.Piglin), x instanceof Hoglin || !(x instanceof net.minecraft.world.entity.monster.piglin.Piglin)));
            home = stay;
            fights = Math.max(0, fights);
            Mob goal = null;
            Vec3 spot = null;
            for (Mob m : all) {
                for (int r = 0; r < 200 && spot == null; r++) {
                    double a = p.getRandom().nextDouble() * Math.PI * 2, d = 5 + p.getRandom().nextDouble() * 5;
                    BlockPos at = BlockPos.containing(m.getX() + Math.cos(a) * d, m.getY(), m.getZ() + Math.sin(a) * d);
                    ServerLevel l = p.serverLevel();
                    Vec3 v = Vec3.atBottomCenterOf(at);
                    if (l.getBlockState(at.below()).isSolid() && l.getBlockState(at).isAir() && l.getBlockState(at.above()).isAir()
                            && l.clip(new net.minecraft.world.level.ClipContext(v.add(0, 1.6, 0), m.getEyePosition(), net.minecraft.world.level.ClipContext.Block.COLLIDER,
                            net.minecraft.world.level.ClipContext.Fluid.NONE, m)).getType() == net.minecraft.world.phys.HitResult.Type.MISS) spot = v;
                }
                if (spot != null) { goal = m; break; }
            }
            if (goal == null) { AutoTest.check("遺跡遭遇", false, "找不到位置"); fights = -1; return; }
            // 配點與裝備，但不清除附近的怪也不整地
            gear(p, b);
            fights++;
            for (Mob m : natives(p)) {
                if (m.distanceTo(goal) > 32) continue;
                if (m.distanceTo(goal) < 12) SEEN.add(m.getId());
                m.getData(ModAttachments.MOB_DATA).setLevel(60);
                m.getData(ModAttachments.MOB_DATA).markInitialized();
                MobScaling.apply(m, 60, ConfigManager.mob());
            }
            gun(p, new String[] {"tacz:m249", "100"});
            p.setNoGravity(false);
            p.teleportTo(spot.x, spot.y, spot.z);
            start = p.tickCount;
        }));
        AutoTest.await(() -> waited(40), 200, () -> AutoTest.srv(p -> {
            if (fights < 0) return;
            p.setInvulnerable(false);
            p.setHealth(p.getMaxHealth());
            p.getFoodData().setFoodLevel(20);
            p.getFoodData().setSaturation(5);
            kills = deaths = quiet = 0;
            lost = 0;
            start = p.tickCount;
            live = true;
        }));
        boolean[] shot = new boolean[1];
        AutoTest.await(() -> {
            boolean[] end = new boolean[1];
            AutoTest.srv(p -> {
                if (fights < 0) { end[0] = true; return; }
                Mob best = null;
                for (Mob m : p.serverLevel().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(20))) {
                    if (!m.isAlive() || !(m instanceof AbstractPiglin || m instanceof Hoglin) || !p.hasLineOfSight(m)) continue;
                    if (best == null || m.distanceTo(p) < best.distanceTo(p)) best = m;
                }
                if (best == null) quiet++;
                else { quiet = 0; GunTest.fire(p, best); }
                end[0] = quiet > 80 || p.tickCount - start > 1200;
            });
            if (!shot[0]) { shot[0] = true; AutoTest.shot("ruin_" + fights); }
            return end[0];
        }, 1600, () -> AutoTest.srv(p -> {
            if (fights < 0) return;
            live = false;
            AutoTest.check("遺跡遭遇 " + BUILD[b] + " M249", true, String.format(Locale.ROOT, "%.0f 秒　擊殺 %d　死亡 %d　共損血 %.0f (%.1f 條命)",
                    (p.tickCount - start) / 20.0 - 4, kills, deaths, lost, lost / p.getMaxHealth()));
            p.setInvulnerable(true);
        }));
    }
}
