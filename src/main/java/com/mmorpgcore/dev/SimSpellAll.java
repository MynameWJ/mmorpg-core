package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.Sim.*;

import io.redspace.ironsspellbooks.api.registry.SpellRegistry;
import io.redspace.ironsspellbooks.api.spells.AbstractSpell;
import java.util.List;
import net.minecraft.world.entity.Mob;

/** 鐵魔法每一種啟用的法術，加上新生魔藝組合，對同級殭屍放 10 秒。dealt = 算在玩家身上的傷害，lost = 殭屍實際少掉的血。 */
final class SimSpellAll {
    private SimSpellAll() {}

    private static boolean near;
    private static final java.util.Map<java.util.UUID, Double> ORIGINAL = new java.util.HashMap<>();
    private static final double POWER = Double.parseDouble(java.util.Objects.requireNonNullElse(System.getenv("SIMPOWER"), "0"));

    static void register() {
        if (PART.equals("spellover")) { over(); return; }
        List<AbstractSpell> all = SpellRegistry.getEnabledSpells();
        near = PART.equals("spellnear");
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, (net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Pre e) -> {
            if (e.getSource().getEntity() != null) ORIGINAL.merge(e.getSource().getEntity().getUUID(), (double) e.getOriginalDamage(), Math::max);
        });
        if (near) all = all.stream().filter(x -> List.of("divine_smite", "flaming_strike", "sonic_boom", "eldritch_blast", "sculk_tentacles", "frostwave", "black_hole", "wall_of_fire", "gravity_fissure", "summon_swords", "summon_polar_bear", "raise_dead", "echoing_strikes", "acid_orb").contains(x.getSpellResource().getPath())).toList();
        List<AbstractSpell> use = all;
        for (int lv : new int[] {1, 20, 60}) {
            for (int from = 0; from < all.size(); from += 40) { int f0 = from; BATCHES.add(() -> { for (int i = f0; i < Math.min(use.size(), f0 + 40); i++) one(use.get(i).getSpellResource().toString(), lv); }); }
            if (!near) BATCHES.add(() -> { for (int i = 0; i < SimArs.SPELLS.length; i++) one("ars#" + i, lv); });
        }
    }

    /** 原始傷害 10～1000 的法術，打同級沒穿裝的殭屍，一下沒暴擊的傷害。 */
    private static void over() {
        BATCHES.add(() -> { for (int lv : new int[] {1, 20, 40, 45, 50, 55, 60}) {
            Arena a = arena("超模"); a.endless = true; a.limit = 10;
            a.setup = x -> { bot(x, "MAGE", lv).brain = null; Mob m = mob(x, "minecraft:zombie", lv, 0, 2); m.setNoAi(true); };
            a.end = x -> {
                Mob m = x.mobs.get(0); var p = x.bots.get(0).p; double hp = m.getMaxHealth(); StringBuilder t = new StringBuilder();
                for (var s : net.minecraft.world.entity.EquipmentSlot.values()) m.setItemSlot(s, net.minecraft.world.item.ItemStack.EMPTY);
                m.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100000);
                for (float raw : new float[] {10, 30, 60, 100, 300, 1000}) {
                    double least = 1e9;
                    for (int i = 0; i < 60; i++) { m.setHealth(m.getMaxHealth()); m.invulnerableTime = 0; com.mmorpgcore.logic.BurstLimit.clear(p); m.hurt(p.damageSources().indirectMagic(p, p), raw); least = Math.min(least, m.getMaxHealth() - m.getHealth()); }
                    t.append(f("\t%.1f", least));
                }
                out(f("超模\t%d\t%.0f%s", lv, hp, t));
            };
        } });
    }

    private static void one(String id, int lv) {
        boolean ars = id.startsWith("ars#");
        Arena a = arena("法術");
        a.endless = true;
        a.limit = 200;
        double[] lost = {0}, top = {0};
        a.setup = x -> {
            Bot b = bot(x, "MAGE", lv);
            ORIGINAL.remove(b.p.getUUID());
            var power = b.p.getAttribute(net.minecraft.core.registries.BuiltInRegistries.ATTRIBUTE.getHolder(net.minecraft.resources.ResourceLocation.parse("irons_spellbooks:spell_power")).orElseThrow());
            var id2 = net.minecraft.resources.ResourceLocation.parse("test:power");
            power.removeModifier(id2);
            if (POWER > 0) power.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(id2, POWER, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
            Mob m = mob(x, "minecraft:zombie", lv, 0, near ? -4 : 2);
            m.setNoAi(true);
            for (var s : net.minecraft.world.entity.EquipmentSlot.values()) m.setItemSlot(s, net.minecraft.world.item.ItemStack.EMPTY);
            m.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(100000);
            m.setHealth(m.getMaxHealth());
            b.brain = ars ? null : y -> {
                look(y.p, m.getBoundingBox().getCenter());
                AbstractSpell s = SpellRegistry.getSpell(net.minecraft.resources.ResourceLocation.parse(id));
                try { if (near) { if (y.p.tickCount % 60 == 0) SimMods.castOn(y, s.getSpellResource().getPath(), s.getMaxLevel()); } else SimMods.castAll(y, s, s.getMaxLevel()); } catch (RuntimeException e) { if (top[0] == 0) out("法術例外 " + id + " " + e); top[0] = -1; }
            };
        };
        a.tick = x -> {
            if (x.mobs.isEmpty()) return;
            Mob m = x.mobs.get(0);
            double d = m.getMaxHealth() - m.getHealth();
            if (d > 0) { lost[0] += d; top[0] = Math.max(top[0], d); m.setHealth(m.getMaxHealth()); }
            if (x.time % 20 == 0) { SimMods.fill(x.bots.get(0)); if (ars) SimArs.cast(x.bots.get(0), m, Integer.parseInt(id.substring(4))); }
        };
        a.end = x -> out(f("全法術\t%d\t%s\t%.1f\t%.1f\t%.1f\t%.1f\t%s", lv, ars ? SimArs.SPELLS[Integer.parseInt(id.substring(4))] : id, x.bots.get(0).dealt / 10, lost[0] / 10, top[0], ORIGINAL.getOrDefault(x.bots.get(0).p.getUUID(), 0.0), x.bots.get(0).p.isAlive() ? "" : "自己倒了"));
    }
}
