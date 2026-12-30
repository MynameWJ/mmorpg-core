package com.mmorpgcore.dev;

import com.hollingsworth.arsnouveau.api.spell.AbstractSpellPart;
import com.hollingsworth.arsnouveau.api.spell.Spell;
import com.hollingsworth.arsnouveau.api.spell.SpellContext;
import com.hollingsworth.arsnouveau.api.spell.SpellResolver;
import com.hollingsworth.arsnouveau.common.spell.augment.AugmentAmplify;
import com.hollingsworth.arsnouveau.common.spell.effect.*;
import com.hollingsworth.arsnouveau.common.spell.method.MethodProjectile;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;

/** 模擬玩家放新生魔藝的法術：直接讓法術命中，傷害流程與真的打中相同。 */
final class SimArs {
    private SimArs() {}

    static final String[] SPELLS = {"傷害", "傷害+增幅2", "傷害+增幅5", "點燃+烈焰+增幅2", "凍結+冰裂+增幅2", "閃電+增幅2", "爆炸+增幅2"};

    private static List<AbstractSpellPart> parts(int n) {
        AbstractSpellPart up = AugmentAmplify.INSTANCE;
        List<AbstractSpellPart> l = new ArrayList<>(List.of(MethodProjectile.INSTANCE));
        switch (n) {
            case 0 -> l.add(EffectHarm.INSTANCE);
            case 1 -> l.addAll(List.of(EffectHarm.INSTANCE, up, up));
            case 2 -> l.addAll(List.of(EffectHarm.INSTANCE, up, up, up, up, up));
            case 3 -> l.addAll(List.of(EffectIgnite.INSTANCE, EffectFlare.INSTANCE, up, up));
            case 4 -> l.addAll(List.of(EffectFreeze.INSTANCE, EffectColdSnap.INSTANCE, up, up));
            case 5 -> l.addAll(List.of(EffectLightning.INSTANCE, up, up));
            default -> l.addAll(List.of(EffectExplosion.INSTANCE, up, up));
        }
        return l;
    }

    static void cast(Sim.Bot b, LivingEntity at, int n) {
        SpellContext c = SpellContext.fromEntity(new Spell(parts(n)), b.p, b.p.getMainHandItem());
        new SpellResolver(c).onResolveEffect(b.p.level(), new EntityHitResult(at));
    }

    static void fill(Sim.Bot b) {
        var m = com.hollingsworth.arsnouveau.setup.registry.CapabilityRegistry.getMana(b.p);
        if (m != null) m.setMana(m.getMaxMana());
    }

    /** 射出「符文+符文#增幅數」，每個符文後面都接同樣數量的增幅。 */
    static void shoot(Sim.Bot b, String text) {
        String[] w = text.split("#");
        List<AbstractSpellPart> l = new ArrayList<>(List.of(MethodProjectile.INSTANCE));
        for (String g : w[0].split("\\+")) {
            AbstractSpellPart part = com.hollingsworth.arsnouveau.api.registry.GlyphRegistry.getSpellpartMap().get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("ars_nouveau", "glyph_" + g));
            if (part == null) throw new IllegalArgumentException("沒有符文 " + g);
            l.add(part);
            for (int i = 0; i < Integer.parseInt(w[1]); i++) if (part.compatibleAugments.contains(AugmentAmplify.INSTANCE)) l.add(AugmentAmplify.INSTANCE);
        }
        SpellResolver r = new SpellResolver(SpellContext.fromEntity(new Spell(l), b.p, b.p.getMainHandItem()));
        boolean ok = r.onCast(b.p.getMainHandItem(), b.p.level());
        if (System.getenv("ARSLOG") != null && b.arena.time % 100 == 0) {
            var m = com.hollingsworth.arsnouveau.setup.registry.CapabilityRegistry.getMana(b.p);
            Sim.out(Sim.f("魔藝\t%s\t%d\t%d\t%s\t花費 %d\t魔力 %.0f/%d", text, b.level, b.arena.time, ok, r.getResolveCost(), m.getCurrentMana(), m.getMaxMana()));
        }
    }
}
