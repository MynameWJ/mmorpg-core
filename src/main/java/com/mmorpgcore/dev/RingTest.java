package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;

/** 測試用：七咒之戒 (Enigmatic Legacy+) 的每一條效果，有戴和沒戴的兩個人做同樣的事，比結果。sim part = ring。 */
final class RingTest {
    private RingTest() {}

    private static final String EL = "enigmaticlegacyplus:";
    private static final Map<UUID, Integer> ORBS = new java.util.HashMap<>();

    static void register() {
        BATCHES.add(() -> { var r = level.getGameRules(); r.getRule(net.minecraft.world.level.GameRules.RULE_DOMOBLOOT).set(true, server); r.getRule(net.minecraft.world.level.GameRules.RULE_KEEPINVENTORY).set(false, server); });
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST, true, LivingExperienceDropEvent.class, e -> {
            if (e.getAttackingPlayer() != null) ORBS.merge(e.getAttackingPlayer().getUUID(), e.getDroppedExperience(), Integer::sum);
        });
        BATCHES.add(() -> { for (int lv : new int[] {1, 20, 40, 60, 100}) { for (String c : new String[] {"WARRIOR", "ARCHER", "GUARDIAN"}) taken(lv, c); dealt(lv); } });
        BATCHES.add(() -> { for (int lv : new int[] {60}) for (String c : new String[] {"ARCHER", "MAGE", "GUNNER"}) { fire(lv, c, false); fire(lv, c, true); } });
        BATCHES.add(() -> { for (String id : new String[] {"wolf", "iron_golem", "zombified_piglin", "enderman"}) { angry(id, false); angry(id, true); } burn(); sleep(); death(); });
        BATCHES.add(RingTest::loot);
        BATCHES.add(() -> { for (String g : new String[] {"", "berserk_emblem", "cursed_scroll"}) curio(g); tools(); });
    }

    private static Bot who(Arena a, String cls, int lv, boolean ring) {
        Bot b = bot(a, cls, lv);
        cmd(b.p, "curios clear @s");
        PlayerRpgData d = RpgService.data(b.p);
        d.setStat("AGI", 0); // 不要閃避
        AttributeUpdater.reapply(b.p);
        b.brain = null;
        if (ring) cmd(b.p, "curios replace ring 0 @s with " + EL + "cursed_ring");
        b.p.setHealth(b.p.getMaxHealth());
        return b;
    }

    private static double hurt(ServerP v, DamageSource s, float amount) {
        var p = v.p();
        p.invulnerableTime = 0;
        p.setHealth(p.getMaxHealth());
        p.setAbsorptionAmount(0);
        p.hurt(s, amount);
        double lost = p.getMaxHealth() - p.getHealth();
        p.setHealth(p.getMaxHealth());
        return lost;
    }
    private record ServerP(net.minecraft.server.level.ServerPlayer p) {}

    /** 詛咒 1 (受傷加倍) 與 3 (護甲 -30%)：同一隻怪用同樣的力道打兩個人。每一下隔 5 秒，不受連續命中遞減影響。 */
    private static void taken(int lv, String cls) {
        Arena a = arena("受傷");
        a.endless = true;
        float[] raw = {1, 2, 3, 5, 8, 12, 20};
        a.limit = 110 * (raw.length + 3);
        a.setup = x -> { who(x, cls, lv, true); who(x, cls, lv, false); mob(x, "minecraft:zombie", lv, 0, 9).setNoAi(true); };
        StringBuilder out = new StringBuilder();
        a.tick = x -> {
            Bot r = x.bots.get(0), n = x.bots.get(1);
            Mob m = x.mobs.get(0);
            if (x.time == 20) out(f("戒指 護甲 Lv.%d 有 %.1f 沒有 %.1f = %.2f 倍", lv, r.p.getAttributeValue(Attributes.ARMOR), n.p.getAttributeValue(Attributes.ARMOR), r.p.getAttributeValue(Attributes.ARMOR) / n.p.getAttributeValue(Attributes.ARMOR)));
            if (x.time % 110 != 30) return;
            int i = x.time / 110;
            DamageSource s = i < raw.length ? m.damageSources().mobAttack(m) : i == raw.length ? m.damageSources().fall() : i == raw.length + 1 ? m.damageSources().onFire() : m.damageSources().explosion(m, m);
            float v = i < raw.length ? raw[i] : i == raw.length + 2 ? 10 : 3;
            double with = hurt(new ServerP(r.p), s, v), without = hurt(new ServerP(n.p), s, v);
            out.append(f("\n戒指 受傷 " + cls + " Lv.%d %s 原始 %.0f：沒戴 %.2f (血量 %.0f%%) 有戴 %.2f = %.2f 倍", lv, s.getMsgId(), v, without, 100 * without / n.p.getMaxHealth(), with, with / without));
        };
        a.end = x -> { for (String s : out.toString().split("\n")) if (!s.isEmpty()) out(s); };
    }

    /** 詛咒 4：對怪物傷害 -40%。 */
    private static void dealt(int lv) {
        Arena a = arena("打怪");
        a.endless = true;
        a.limit = 260;
        a.setup = x -> {
            for (boolean ring : new boolean[] {true, false}) { Bot b = who(x, "WARRIOR", lv, ring); sword(b); b.brain = null; }
            mob(x, "minecraft:zombie", lv, 0, 9).setNoAi(true);
            mob(x, "minecraft:iron_golem", lv, 4, 9).setNoAi(true);
        };
        a.tick = x -> {
            if (x.time != 60 && x.time != 200) return;
            Mob m = x.mobs.get(x.time == 60 ? 0 : 1);
            double[] got = new double[2];
            for (int i = 0; i < 2; i++) {
                m.setHealth(m.getMaxHealth());
                m.invulnerableTime = 0;
                m.invulnerableTime = 0;
                x.bots.get(i).dealt = 0;
                m.hurt(x.bots.get(i).p.damageSources().playerAttack(x.bots.get(i).p), 10);
                got[i] = x.bots.get(i).dealt;
            }
            out(f("戒指 近戰 Lv.%d %s：沒戴 %.2f 有戴 %.2f = %.2f 倍", lv, m.getType().toShortString(), got[1], got[0], got[0] / got[1]));
        };
    }

    /** 弓、法術、槍：對不會動的怪連打 12 秒。 */
    private static final Map<String, Double> BASE = new java.util.HashMap<>();
    private static void fire(int lv, String cls, boolean ring) {
        Arena a = arena("遠程");
        a.endless = true;
        a.limit = 240;
        a.setup = x -> {
            Bot b = who(x, cls, lv, ring);

            gear(b, b.tier);
            if (ring) cmd(b.p, "curios replace ring 0 @s with " + EL + "cursed_ring");
            Mob m = mob(x, "minecraft:zombie", lv, 0, 9);
            m.setNoAi(true);
            m.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        };
        a.tick = x -> x.mobs.get(0).setHealth(x.mobs.get(0).getMaxHealth());
        a.end = x -> out(f("戒指 遠程 Lv.%d %s %s 每秒 %.2f", lv, cls, ring ? "有戴" : "沒戴", x.bots.get(0).dealt / 12));
    }

    /** 詛咒 2：中立生物主動攻擊。 */
    private static void angry(String id, boolean ring) {
        Arena a = arena("中立");
        a.endless = true;
        a.limit = 100;
        a.setup = x -> { Bot b = who(x, "WARRIOR", 30, ring); Mob m = mob(x, "minecraft:" + id, 30, 0, 0); m.setTarget(null); if (m instanceof net.minecraft.world.entity.NeutralMob n) n.stopBeingAngry(); };
        boolean[] seen = {false};
        a.tick = x -> { if (x.time > 5) seen[0] |= x.mobs.get(0).getTarget() == x.bots.get(0).p; };
        a.end = x -> out(f("戒指 中立 %s %s：%s", id, ring ? "有戴" : "沒戴", seen[0] ? "主動攻擊" : "沒理人"));
    }

    /** 詛咒 5：著火不會熄。 */
    private static void burn() {
        Arena a = arena("著火");
        a.endless = true;
        a.limit = 200;
        a.setup = x -> { who(x, "WARRIOR", 60, true); who(x, "WARRIOR", 60, false); };
        a.tick = x -> { for (Bot b : x.bots) { b.p.setHealth(b.p.getMaxHealth()); if (x.time == 20) b.p.setRemainingFireTicks(40); } };
        a.end = x -> out(f("戒指 著火 2 秒的火，9 秒後：有戴 還燒 %s，沒戴 還燒 %s", x.bots.get(0).p.isOnFire(), x.bots.get(1).p.isOnFire()));
    }

    /** 詛咒 7：睡不著。 */
    private static void sleep() {
        Arena a = arena("睡覺");
        a.endless = true;
        a.limit = 160;
        level.setDayTime(18000);
        a.setup = x -> {
            for (int i = 0; i < 2; i++) {
                Bot b = who(x, "WARRIOR", 30, i == 0);
                BlockPos at = at(x, i * 6, 0, 3);
                level.setBlock(at, Blocks.RED_BED.defaultBlockState(), 2);
                level.setBlock(at.north(), Blocks.RED_BED.defaultBlockState().setValue(net.minecraft.world.level.block.BedBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.HEAD), 2);
            }
        };
        int[] top = {0, 0};
        a.tick = x -> {
            for (int i = 0; i < 2; i++) {
                if (x.time == 10) x.bots.get(i).p.startSleeping(at(x, i * 6, 0, 3).north());
                top[i] = Math.max(top[i], x.bots.get(i).p.getSleepTimer());
            }
        };
        a.end = x -> out(f("戒指 睡覺 計時最多到：有戴 %d，沒戴 %d (要 100 才算睡著)", top[0], top[1]));
    }

    /** 詛咒 6：死亡碎魂，最大血量 -10%。 */
    private static void death() {
        for (boolean ring : new boolean[] {true, false}) {
            Arena a = arena("死亡");
            a.endless = true;
            a.limit = 60;
            double[] hp = {0};
            a.setup = x -> who(x, "WARRIOR", 60, ring);
            a.tick = x -> { if (x.time == 30) { hp[0] = x.bots.get(0).p.getMaxHealth(); x.bots.get(0).p.hurt(x.bots.get(0).p.damageSources().genericKill(), 1e6f); } };
            a.end = x -> {
                List<String> drop = level.getEntitiesOfClass(ItemEntity.class, box(x)).stream().map(e -> BuiltInRegistries.ITEM.getKey(e.getItem().getItem()).toString()).filter(s -> s.startsWith(EL)).toList();
                List<String> any = level.getEntities((net.minecraft.world.entity.Entity) null, box(x), e -> !(e instanceof LivingEntity)).stream().map(e -> e.getType().toShortString()).distinct().toList();
                Bot b = x.bots.get(0);
                net.minecraft.server.level.ServerPlayer p = server.getPlayerList().respawn(b.p, false, net.minecraft.world.entity.Entity.RemovalReason.KILLED);
                p.connection.player = p;
                AttributeUpdater.reapply(p);
                out(f("戒指 死亡 %s：最大血量 %.1f → 重生後 %.1f (%.2f 倍)，掉落 %s 實體 %s，戒指還在 %s", ring ? "有戴" : "沒戴", hp[0], p.getMaxHealth(), p.getMaxHealth() / hp[0], drop, any, worn(p)));
                b.p = p;
            };
        }
    }

    private static boolean has(LivingEntity p, String id) { return com.mmorpgcore.compat.CurioCompat.wearsAny(p, List.of(EL + id)); }

    private static boolean worn(net.minecraft.server.level.ServerPlayer p) {
        return has(p, "cursed_ring");
    }

    /** 祝福 1～5：掠奪、幸運、經驗、附魔、特殊掉落。也看本模組自己的經驗。 */
    private static void loot() {
        for (boolean ring : new boolean[] {true, false}) {
            Arena a = arena("祝福");
            a.endless = true;
            a.limit = 80;
            a.setup = x -> who(x, "WARRIOR", 30, ring);
            a.tick = x -> {
                if (x.time != 40) return;
                Bot b = x.bots.get(0);
                String w = ring ? "有戴" : "沒戴";
                double ore = 0, flesh = 0;
                b.p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_PICKAXE));
                for (int i = 0; i < 3000; i++) for (ItemStack s : Block.getDrops(Blocks.DIAMOND_ORE.defaultBlockState(), level, at(x, 0, 0, 0), null, b.p, b.p.getMainHandItem())) ore += s.getCount();
                b.p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_SWORD));
                List<String> special = new ArrayList<>();
                for (String id : new String[] {"zombie", "skeleton", "creeper", "enderman", "blaze", "witch", "wither_skeleton", "vindicator", "ghast", "guardian", "elder_guardian", "ender_dragon", "evoker"}) {
                    LivingEntity z = (LivingEntity) BuiltInRegistries.ENTITY_TYPE.get(net.minecraft.resources.ResourceLocation.withDefaultNamespace(id)).create(level);
                    z.moveTo(x.pos);
                    DamageSource s = b.p.damageSources().playerAttack(b.p);
                    var table = server.reloadableRegistries().getLootTable(z.getLootTable());
                    var params = new LootParams.Builder(level).withParameter(LootContextParams.THIS_ENTITY, z).withParameter(LootContextParams.ORIGIN, z.position()).withParameter(LootContextParams.DAMAGE_SOURCE, s)
                            .withOptionalParameter(LootContextParams.ATTACKING_ENTITY, b.p).withOptionalParameter(LootContextParams.DIRECT_ATTACKING_ENTITY, b.p).withParameter(LootContextParams.LAST_DAMAGE_PLAYER, b.p).create(LootContextParamSets.ENTITY);
                    java.util.Set<String> extra = new java.util.TreeSet<>();
                    for (int i = 0; i < 1500; i++) for (ItemStack t : table.getRandomItems(params)) {
                        if (id.equals("zombie") && t.is(Items.ROTTEN_FLESH)) flesh += t.getCount();
                        String k = BuiltInRegistries.ITEM.getKey(t.getItem()).toString();
                        if (k.startsWith(EL)) extra.add(k.substring(EL.length()));
                    }
                    if (!extra.isEmpty()) special.add(id + extra);
                }
                out(f("戒指 掉落 %s：鑽石礦每顆 %.2f 個、殭屍腐肉每隻 %.2f 個、特殊掉落 %s", w, ore / 3000, flesh / 1500, special));
                out(f("戒指 附魔台 %s：10 級的格子變 %d 級", w, net.neoforged.neoforge.event.EventHooks.onEnchantmentLevelSet(level, b.p.blockPosition(), 2, 15, new ItemStack(Items.DIAMOND_SWORD), 10)));
                PlayerRpgData d = RpgService.data(b.p);
                d.setXp(0);
                ORBS.remove(b.p.getUUID());
                for (int i = 0; i < 20; i++) {
                    Mob z = mob(x, "minecraft:zombie", 30, 3, 9);
                    z.hurt(b.p.damageSources().playerAttack(b.p), 1e6f);
                }
                RESULT.put(w, new double[] {20, d.getXp() + (d.getLevel() - 30) * RpgSettingXp(d)});
            };
            a.end = x -> {
                Bot b = x.bots.get(0);
                out(f("戒指 經驗 %s：20 隻殭屍 原版經驗 %d、本模組經驗 %.1f", ring ? "有戴" : "沒戴", ORBS.getOrDefault(b.p.getUUID(), 0), RESULT.get(ring ? "有戴" : "沒戴")[1]));
            };
        }
    }
    private static final Map<String, double[]> RESULT = new java.util.HashMap<>();
    private static double RpgSettingXp(PlayerRpgData d) { return com.mmorpgcore.config.RpgSetting.get().requiredXp(d.getPlayerClass(), 30); }

    /** 祝福 7：詛咒飾品的加傷。半血時打同級殭屍。 */
    private static void curio(String gear) {
        Arena a = arena("飾品");
        a.endless = true;
        a.limit = 100;
        a.setup = x -> {
            Bot b = who(x, "WARRIOR", 60, true);
            sword(b);
            b.brain = null;
            mob(x, "minecraft:zombie", 60, 0, 9).setNoAi(true);
        };
        a.tick = x -> {
            Bot b = x.bots.get(0);
            if (x.time == 8 && gear.equals("cursed_scroll")) cmd(b.p, "curios add scroll @s 1");
            if (x.time == 10 && !gear.isEmpty()) cmd(b.p, "curios replace " + (gear.equals("cursed_scroll") ? "scroll" : "charm") + " 0 @s with " + EL + gear);
            if (x.time != 80) return;
            Mob m = x.mobs.get(0);
            StringBuilder s = new StringBuilder();
            for (float hp : new float[] {1, 0.5f, 0.2f}) {
                b.p.setHealth(b.p.getMaxHealth() * hp);
                m.setHealth(m.getMaxHealth());
                m.invulnerableTime = 0;
                b.dealt = 0;
                m.hurt(b.p.damageSources().playerAttack(b.p), 10);
                s.append(f("  血 %.0f%% → %.2f", hp * 100, b.dealt));
            }
            boolean on = gear.isEmpty() || has(b.p, gear);
            out("戒指 飾品 戴戒指＋" + (gear.isEmpty() ? "無" : gear) + (on ? "" : " (沒裝上)") + "：原始 10" + s);
        };
    }

    /** 祝福 7：詛咒武器只有戴戒指的人能用，以及它們的傷害。 */
    private static void tools() {
        for (boolean ring : new boolean[] {true, false}) {
            Arena a = arena("武器");
            a.endless = true;
            a.limit = 200;
            a.setup = x -> { who(x, "WARRIOR", 60, ring); mob(x, "minecraft:zombie", 60, 0, 9).setNoAi(true); mob(x, "minecraft:warden", 60, 4, 9).setNoAi(true); };
            String[] items = {EL + "the_twist", EL + "the_infinitum", "minecraft:diamond_sword"};
            a.tick = x -> {
                Bot b = x.bots.get(0);
                if (x.time % 60 == 10 && x.time / 60 < 3) b.p.setItemInHand(InteractionHand.MAIN_HAND, item(items[x.time / 60]));
                if (x.time % 60 != 55 || x.time / 60 >= 3) return;
                StringBuilder s = new StringBuilder();
                for (Mob m : x.mobs) {
                    m.setHealth(m.getMaxHealth());
                    m.invulnerableTime = 0;
                    b.dealt = 0;
                    b.p.attack(m);
                    s.append("  ").append(m.getType().toShortString()).append(f(" %.2f", b.dealt));
                }
                out("戒指 武器 " + (ring ? "有戴" : "沒戴") + " " + b.p.getMainHandItem().getItem() + s);
            };
        }
    }
}
