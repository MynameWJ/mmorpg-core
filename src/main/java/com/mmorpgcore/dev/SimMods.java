package com.mmorpgcore.dev;

import com.mmorpgcore.compat.GunCompat;
import com.mmorpgcore.util.ModCompat;
import com.tacz.guns.api.item.builder.AmmoItemBuilder;
import com.tacz.guns.api.item.builder.GunItemBuilder;
import com.tacz.guns.api.item.gun.FireMode;
import io.redspace.ironsspellbooks.api.magic.MagicData;
import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import io.redspace.ironsspellbooks.api.spells.CastSource;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

/** 模擬玩家的法術與槍械，只有裝了模組才會用到。 */
final class SimMods {
    private SimMods() {}

    static final String[] SPELLS = {"firebolt", "magic_missile", "icicle", "guiding_bolt", "blood_slash", "lightning_lance",
            "fireball", "magic_arrow", "divine_smite", "acid_orb", "ball_lightning", "chain_lightning", "wither_skull", "fire_arrow", "volt_strike"};
    static final double[] SPELL_LEVEL = {0, 0.25, 0.5, 0.75, 1};
    private static final String[] BOOK = {"copper_spell_book", "iron_spell_book", "iron_spell_book", "diamond_spell_book", "netherite_spell_book"};
    private static final String[] STAFF = {"", "graybeard_staff", "graybeard_staff", "graybeard_staff", "pyrium_staff"};

    static AbstractSpell spell(String id) { return SpellRegistry.getSpell(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", id)); }
    static int spellLevel(int tier, int n) { return Math.max(1, (int) Math.round(spell(SPELLS[n]).getMaxLevel() * SPELL_LEVEL[tier])); }

    static double max(Sim.Bot b) {
        return b.p.getAttributeValue(BuiltInRegistries.ATTRIBUTE.getHolder(ResourceLocation.fromNamespaceAndPath("irons_spellbooks", "max_mana")).orElseThrow());
    }

    static void mage(Sim.Bot b) {
        if (!ModCompat.isLoaded(ModCompat.IRONS_SPELLBOOKS)) { Sim.sword(b); return; }
        b.p.setItemInHand(InteractionHand.MAIN_HAND, STAFF[b.tier].isEmpty() ? ItemStack.EMPTY : Sim.item("irons_spellbooks:" + STAFF[b.tier]));
        Sim.cmd(b.p, "curios replace spellbook 0 @s with irons_spellbooks:" + BOOK[b.tier]);
        MagicData m = MagicData.getPlayerMagicData(b.p);
        m.resetCastingState();
        m.getPlayerCooldowns().clearCooldowns();
        m.setMana((float) max(b));
        b.brain = SimMods::cast;
    }

    static void fill(Sim.Bot b) { MagicData.getPlayerMagicData(b.p).setMana((float) max(b)); }

    static void cast(Sim.Bot b) {
        LivingEntity t = Sim.target(b);
        if (t == null) return;
        Sim.look(b.p, t.getBoundingBox().getCenter());
        if (Sim.gap(b, t) < 7) Sim.walk(b, b.p.position().scale(2).subtract(t.position()), 0.2);
        MagicData m = MagicData.getPlayerMagicData(b.p);
        if (m.isCasting()) return;
        AbstractSpell best = null;
        int lv = 1;
        double top = 0;
        for (int n = 0; n < SPELLS.length; n++) {
            AbstractSpell s = spell(SPELLS[n]);
            int l = spellLevel(b.tier, n);
            if (m.getMana() < s.getManaCost(l) || m.getPlayerCooldowns().isOnCooldown(s)) continue;
            double v = s.getSpellPower(l, b.p) / (s.getEffectiveCastTime(l, b.p) + 6);
            if (v > top) { top = v; best = s; lv = l; }
        }
        if (best != null) best.attemptInitiateCast(b.p.getMainHandItem(), lv, b.p.level(), b.p, CastSource.SPELLBOOK, true, "mainhand");
        else if (t.isAlive() && Sim.gap(b, t) < 3 && b.p.getAttackStrengthScale(0) >= 1) b.p.attack(t);
    }

    static boolean castOn(Sim.Bot b, String id, int lv) {
        return spell(id).attemptInitiateCast(b.p.getMainHandItem(), lv, b.p.level(), b.p, CastSource.COMMAND, true, "mainhand");
    }

    static void gunner(Sim.Bot b) {
        if (!ModCompat.gunInstalled()) { Sim.sword(b); return; }
        Sim.realtime = true;
        String id = "tacz:ak47";
        GunCompat.Gun g = GunCompat.gun(ResourceLocation.parse(id));
        for (int i = 9; i < 30; i++) {
            ItemStack a = AmmoItemBuilder.create().setId(g.ammo()).setCount(1).build();
            a.setCount(a.getMaxStackSize());
            b.p.getInventory().setItem(i, a);
        }
        hold(b.p, GunItemBuilder.create().setId(g.id()).setAmmoCount(30).setAmmoInBarrel(true).setFireMode(FireMode.AUTO).build(b.p.registryAccess()));
        b.brain = x -> {
            LivingEntity t = Sim.target(x);
            if (t == null) return;
            if (Sim.gap(x, t) < 7) Sim.walk(x, x.p.position().scale(2).subtract(t.position()), 0.16);
            Vec3 c = t.getBoundingBox().getCenter();
            if (x.p.getEyePosition().distanceTo(c) < 60) fire(x.p, t);
        };
    }

    // GunTest 會載入客戶端類別，伺服器上不能用，所以這裡各寫一份
    private static void hold(LivingEntity shooter, ItemStack stack) {
        shooter.setItemInHand(InteractionHand.MAIN_HAND, stack);
        com.tacz.guns.api.entity.IGunOperator.fromLivingEntity(shooter).draw(shooter::getMainHandItem);
    }

    private static void fire(LivingEntity shooter, LivingEntity at) {
        Vec3 d = at.getBoundingBox().getCenter().subtract(shooter.getEyePosition());
        float yaw = (float) -Math.toDegrees(Math.atan2(d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance()));
        shooter.setYRot(yaw);
        shooter.setXRot(pitch);
        var op = com.tacz.guns.api.entity.IGunOperator.fromLivingEntity(shooter);
        var r = op.shoot(() -> pitch, () -> yaw);
        if (r == com.tacz.guns.api.entity.ShootResult.NEED_BOLT) op.bolt();
        if (r == com.tacz.guns.api.entity.ShootResult.NO_AMMO) op.reload();
    }

    static int magazine(Sim.Bot b) { return com.tacz.guns.api.item.IGun.getIGunOrNull(b.p.getMainHandItem()).getCurrentAmmoCount(b.p.getMainHandItem()); }
    static void magazine(Sim.Bot b, int n) { com.tacz.guns.api.item.IGun.getIGunOrNull(b.p.getMainHandItem()).setCurrentAmmoCount(b.p.getMainHandItem(), n); }
    static double mana(Sim.Bot b) { return MagicData.getPlayerMagicData(b.p).getMana(); }
    static void mana(Sim.Bot b, double v) { MagicData.getPlayerMagicData(b.p).setMana((float) v); }
}
