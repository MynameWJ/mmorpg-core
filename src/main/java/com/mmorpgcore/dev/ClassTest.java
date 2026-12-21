package com.mmorpgcore.dev;

import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import io.redspace.ironsspellbooks.api.spells.CastSource;
import java.util.List;
import java.util.Locale;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

/** 三個戰鬥職業實戰比較 (runClientBoth -Pscenario=classes)：真的揮劍、施法、開槍，直到怪物死亡。 */
final class ClassTest {
    private ClassTest() {}

    private static final String[] WHO = {"戰士", "法師", "槍手AK47", "槍手AWM", "槍手M134", "槍手FOX-82", "槍手毀滅者"};
    private static final String[] GUN = {null, null, "tacz:ak47", "tacz:ai_awp", "tacz:minigun", "bluearchive:otogi", "bluearchive:hina"};
    private static final int[] MAG = {0, 0, 30, 5, 200, 10, 200};
    /** 裝備等級對應的法杖、法術書、法師套裝。 */
    private static final String[] STAFF = {"", "graybeard_staff", "graybeard_staff", "pyrium_staff"};
    private static final String[] BOOK = {"copper_spell_book", "iron_spell_book", "diamond_spell_book", "netherite_spell_book"};
    private static final String[] ROBE = {"", "wandering_magician", "pyromancer", "netherite_mage"};
    /** 單體攻擊法術；先各放一次量傷害，再依「每秒傷害」挑最好的放。 */
    private static final String[] SPELLS = {"firebolt", "magic_missile", "icicle", "guiding_bolt", "blood_slash", "lightning_lance",
            "fireball", "magic_arrow", "sonic_boom", "divine_smite", "acid_orb", "ball_lightning", "chain_lightning", "wither_skull", "fire_arrow", "volt_strike"};
    private static final double[][] POWER = new double[4][SPELLS.length];
    private static final double[] SPELL_LEVEL = {0, 0.35, 0.65, 1};

    private static Mob mob;
    private static int start, hits;
    private static long startMs;
    private static double takenShare, health, dealtSum;
    private static boolean fighting;

    static void steps() {
        NeoForge.EVENT_BUS.addListener((LivingDamageEvent.Post e) -> {
            if (!fighting) return;
            if (e.getEntity() instanceof ServerPlayer p) takenShare += e.getNewDamage() / p.getMaxHealth();
            else if (e.getEntity() == mob) { dealtSum += e.getNewDamage(); hits++; }
        });
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            for (String c : List.of("gamerule doMobSpawning false", "gamerule doDaylightCycle false", "gamerule mobGriefing false",
                    "gamerule naturalRegeneration false", "time set 6000", "gamerule keepInventory true")) AutoTest.cmd(p, c);
            for (Mob m : p.serverLevel().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(100))) m.discard();
        }));
        AutoTest.step(5, () -> AutoTest.srv(AutoTest::wearChecks));
        for (int i = 0; i < 4; i++) {
            int k = i;
            AutoTest.step(5, () -> AutoTest.srv(p -> ready(p, 0, k)));
            AutoTest.step(40, () -> AutoTest.srv(p -> AutoTest.mobStrength(p, k)));
            for (int n = 0; n < SPELLS.length; n++) spell(i, n);
            for (int w = 0; w < WHO.length; w++) {
                for (int n = 0; n < 2; n++) fight(w, i, EntityType.ZOMBIE, 0);
                fight(w, i, EntityType.WARDEN, 30);
                if (i > 0) fight(w, i, EntityType.WITHER, 0);
            }
        }
        AutoTest.step(5, AutoTest::finish);
    }

    private static ItemStack iron(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", id)));
    }

    /** 同樣的護甲與配點：50% 主屬性、17% 敏捷、33% 體質，熟練度也一樣。 */
    private static void ready(ServerPlayer p, int w, int i) {
        p.removeAllEffects();
        p.setInvulnerable(false);
        AutoTest.equip(p, i);
        int level = AutoTest.LEVELS[i], pts = 3 * (level - 1);
        PlayerRpgData d = RpgService.data(p);
        d.setRace("NONE");
        d.setPlayerClass(w == 0 ? "WARRIOR" : w == 1 ? "MAGE" : "GUNNER");
        d.resetStats();
        d.setLevel(level);
        d.setStat(w == 0 ? "STR" : w == 1 ? "INT" : "DEX", pts / 2);
        d.setStat("AGI", pts * 17 / 100);
        d.setStat("VIT", pts / 3);
        for (String prof : List.of("MELEE", "MAGIC", "RANGED")) {
            d.addProficiencyExp(prof, RpgSetting.get().profThreshold(AutoTest.PROF[i]) - d.getProficiencyExp(prof));
        }
        AutoTest.cmd(p, "curios clear @s");
        if (w == 1) {
            p.getInventory().setItem(p.getInventory().selected, STAFF[i].isEmpty() ? ItemStack.EMPTY : iron(STAFF[i]));
            AutoTest.cmd(p, "curios replace spellbook 0 @s with irons_spellbooks:" + BOOK[i]);
            String[] part = {"boots", "leggings", "chestplate", "helmet"};
            net.minecraft.world.entity.EquipmentSlot[] slot = {net.minecraft.world.entity.EquipmentSlot.FEET, net.minecraft.world.entity.EquipmentSlot.LEGS,
                    net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.HEAD};
            for (int s = 0; i > 0 && s < 4; s++) {
                ItemStack a = iron(ROBE[i] + "_" + part[s]);
                if (AutoTest.PROTECTION[i] > 0) a.enchant(AutoTest.ench(p, net.minecraft.world.item.enchantment.Enchantments.PROTECTION), AutoTest.PROTECTION[i]);
                p.setItemSlot(slot[s], a);
            }
        } else if (w > 1) {
            FireMode mode = w == 3 || w == 5 ? FireMode.SEMI : FireMode.AUTO;
            ItemStack gun = GunItemBuilder.create().setId(ResourceLocation.parse(GUN[w])).setAmmoCount(MAG[w])
                    .setAmmoInBarrel(true).setFireMode(mode).build(p.registryAccess());
            for (int s = 10; s < 34; s++) {
                ItemStack a = com.tacz.guns.api.item.builder.AmmoItemBuilder.create().setId(com.mmorpgcore.compat.GunCompat.gun(ResourceLocation.parse(GUN[w])).ammo()).setCount(1).build();
                a.setCount(a.getMaxStackSize());
                p.getInventory().setItem(s, a);
            }
            GunTest.hold(p, gun);
        }
        AttributeUpdater.reapply(p);
    }

    private static AbstractSpell spell(int n) { return SpellRegistry.getSpell(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", SPELLS[n])); }

    private static int spellLevel(int i, int n) { return Math.max(1, (int) Math.round(spell(n).getMaxLevel() * SPELL_LEVEL[i])); }

    private static void fill(ServerPlayer p) {
        MagicData m = MagicData.getPlayerMagicData(p);
        m.getPlayerCooldowns().clearCooldowns();
        m.setMana((float) mana(p, "max_mana"));
    }

    private static double mana(ServerPlayer p, String attr) {
        return p.getAttributeValue(BuiltInRegistries.ATTRIBUTE.getHolder(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", attr)).orElseThrow());
    }

    /** 對不會動的監守者放一次，量總傷害。 */
    private static void spell(int i, int n) {
        AutoTest.step(2, () -> AutoTest.srv(p -> {
            fighting = false;
            for (Entity e : p.serverLevel().getEntities(p, p.getBoundingBox().inflate(80))) e.discard();
            if (n == 0) {
                AutoTest.flatten(p);
                ready(p, 1, i);
            }
        }));
        AutoTest.step(n == 0 ? 60 : 2, () -> AutoTest.srv(p -> {
            mob = AutoTest.spawn(p, EntityType.WARDEN, AutoTest.LEVELS[i]);
            mob.moveTo(p.getX(), p.getY(), p.getZ() + 8);
            fill(p);
            if (n == 0) AutoTest.check("法師 Lv." + AutoTest.LEVELS[i] + " 裝備", true, String.format("魔力 %.0f 回魔 %.2f 法強 %.2f 護甲 %.0f",
                    mana(p, "max_mana"), mana(p, "mana_regen"), mana(p, "spell_power"), p.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.ARMOR)));
            dealtSum = 0;
            fighting = true;
            aim(p, mob);
        }));
        AutoTest.step(2, () -> AutoTest.srv(p -> {
            aim(p, mob);
            spell(n).attemptInitiateCast(p.getMainHandItem(), spellLevel(i, n), p.level(), p, CastSource.SPELLBOOK, true, "mainhand");
        }));
        AutoTest.step(90, () -> AutoTest.srv(p -> {
            fighting = false;
            int cast = spell(n).getCastTime(spellLevel(i, n));
            POWER[i][n] = dealtSum;
            AutoTest.check("法術 Lv." + AutoTest.LEVELS[i] + " " + SPELLS[n] + " " + spellLevel(i, n) + "級", true,
                    String.format("傷害 %.1f　詠唱 %.1f 秒　冷卻 %.1f 秒　魔力 %d", dealtSum, cast / 20.0, spell(n).getSpellCooldown() / 20.0, spell(n).getManaCost(spellLevel(i, n))));
            mob.discard();
        }));
    }

    /** seconds > 0：只打固定秒數，算持續輸出。 */
    private static void fight(int w, int i, EntityType<? extends Mob> type, int seconds) {
        AutoTest.step(5, () -> AutoTest.srv(p -> {
            fighting = false;
            for (Entity e : p.serverLevel().getEntities(p, p.getBoundingBox().inflate(80))) e.discard();
            AutoTest.flatten(p);
            p.teleportTo(p.getBlockX() + 0.5, p.getBlockY(), p.getBlockZ() + 0.5);
            ready(p, w, i);
            start = p.tickCount;
        }));
        AutoTest.await(() -> { // 等伺服器更新裝備屬性與拔槍
            boolean[] ok = new boolean[1];
            AutoTest.srv(p -> ok[0] = p.tickCount - start >= 40);
            return ok[0];
        }, 400, () -> AutoTest.srv(p -> {
            p.setHealth(p.getMaxHealth());
            mob = AutoTest.spawn(p, type, AutoTest.LEVELS[i]);
            mob.moveTo(p.getX(), p.getY(), p.getZ() + (w == 0 ? 2.5 : 8));
            if (mob instanceof WitherBoss b) {
                b.setNoAi(false);
                b.setInvulnerableTicks(0);
            }
            if (w == 1) {
                fill(p);
            }
            health = mob.getHealth();
            hits = 0;
            takenShare = dealtSum = 0;
            start = p.tickCount;
            startMs = System.currentTimeMillis();
            fighting = true;
        }));
        boolean[] done = new boolean[1];
        AutoTest.await(() -> {
            AutoTest.srv(p -> {
                if (!mob.isAlive()) return;
                if (p.getHealth() < p.getMaxHealth()) p.setHealth(p.getMaxHealth()); // 不讓玩家死，承受的傷害另外累計
                if (seconds > 0) mob.setHealth(mob.getMaxHealth());
                done[0] = seconds > 0 && p.tickCount - start >= seconds * 20;
                act(p, w, i);
            });
            return done[0] || !mob.isAlive();
        }, 20 * 180, () -> AutoTest.srv(p -> {
            fighting = false;
            double sec = (p.tickCount - start) / 20.0, real = (System.currentTimeMillis() - startMs) / 1000.0;
            boolean dead = done[0] || !mob.isAlive();
            AutoTest.check("職業 Lv." + AutoTest.LEVELS[i] + " " + WHO[w] + " 打 " + EntityType.getKey(type).getPath(), dead,
                    String.format(Locale.ROOT, "%.1f 秒 (真實 %.1f)　怪血 %.0f　輸出 %.1f/秒　%d 次　承受 %.2f 條命/分　魔力 %.0f　玩家血 %.0f",
                            sec, real, health, dealtSum / Math.max(0.05, real), hits, takenShare / Math.max(0.05, sec) * 60,
                            MagicData.getPlayerMagicData(p).getMana(), p.getMaxHealth()));
            mob.discard();
        }));
    }

    private static void act(ServerPlayer p, int w, int i) {
        aim(p, mob);
        if (w == 0) {
            if (p.getAttackStrengthScale(0) >= 1) p.attack(mob);
        } else if (w == 1) {
            MagicData m = MagicData.getPlayerMagicData(p);
            if (m.isCasting()) return;
            AbstractSpell best = null;
            int bestLevel = 1;
            double top = 0;
            for (int n = 0; n < SPELLS.length; n++) {
                AbstractSpell spell = spell(n);
                int lv = spellLevel(i, n), cast = spell.getEffectiveCastTime(lv, p);
                if (POWER[i][n] <= 0 || m.getMana() < spell.getManaCost(lv) || m.getPlayerCooldowns().isOnCooldown(spell)) continue;
                if (mob instanceof WitherBoss && cast > 0) continue; // 受傷會打斷詠唱
                double value = POWER[i][n] / (cast + 5);
                if (value > top) {
                    top = value;
                    best = spell;
                    bestLevel = lv;
                }
            }
            if (best != null) best.attemptInitiateCast(p.getMainHandItem(), bestLevel, p.level(), p, CastSource.SPELLBOOK, true, "mainhand");
        } else {
            GunTest.fire(p, mob);
        }
    }

    private static void aim(ServerPlayer p, LivingEntity at) {
        Vec3 d = at.getBoundingBox().getCenter().subtract(p.getEyePosition());
        p.setYRot((float) -Math.toDegrees(Math.atan2(d.x, d.z)));
        p.setYHeadRot(p.getYRot());
        p.setXRot((float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
    }
}
