package com.mmorpgcore.data;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.RpgRules;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.neoforged.neoforge.common.PercentageAttribute;
import net.neoforged.neoforge.event.entity.EntityAttributeModificationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * 只給 Apothic Attributes 之類的屬性面板看的數值。傷害公式不讀這些屬性，別的模組或指令去改它也沒有作用，下一次更新會蓋回來。
 * 顯示的是平常狀態：潛行、低血量、怪物等級差這種看情況的效果不算在內。
 */
public final class ShownStats {
    private ShownStats() {}

    public static final DeferredRegister<Attribute> ATTRIBUTES = DeferredRegister.create(Registries.ATTRIBUTE, MmorpgCore.MODID);
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath(MmorpgCore.MODID, "shown");
    public static final DeferredHolder<Attribute, Attribute> MELEE = add("shown_melee"), RANGED = add("shown_ranged"), MAGIC = add("shown_magic"), GUN = add("shown_gun"), REDUCTION = add("shown_reduction");

    private static DeferredHolder<Attribute, Attribute> add(String name) {
        return ATTRIBUTES.register(name, () -> new PercentageAttribute("attribute.name." + MmorpgCore.MODID + "." + name, 0.0D, -1.0D, 1000.0D).setSyncable(true));
    }

    public static void attach(EntityAttributeModificationEvent event) {
        for (var a : ATTRIBUTES.getEntries()) event.add(EntityType.PLAYER, a);
    }

    /** 每秒更新一次，數字有變才寫入。 */
    public static void update(ServerPlayer player) {
        RpgSetting s = RpgSetting.get();
        PlayerRpgData d = RpgService.data(player);
        double dealt = Math.max(0.0D, 1.0D + s.virtualBonus(d, "damage_dealt"));
        set(player, MELEE, (1.0D + s.virtualBonus(d, "melee_damage") + prof(s, d, RpgRules.MELEE)) * (1.0D + s.virtualBonus(d, "class_melee")) * dealt - 1.0D);
        set(player, RANGED, (1.0D + s.virtualBonus(d, "ranged_damage") + prof(s, d, RpgRules.RANGED)) * (1.0D + s.virtualBonus(d, "class_ranged")) * dealt - 1.0D);
        set(player, MAGIC, (1.0D + (s.virtualBonus(d, "magic_damage") + prof(s, d, RpgRules.MAGIC)) * s.mageGrowth(d.getPlayerClass(), d.getLevel())) * (1.0D + s.virtualBonus(d, "class_magic")) * dealt - 1.0D);
        set(player, GUN, Math.max(0.0D, 1.0D + s.virtualBonus(d, "ranged_damage") + s.virtualBonus(d, "gun_damage") + prof(s, d, RpgRules.RANGED)) * (1.0D + s.virtualBonus(d, "class_gun")) * dealt - 1.0D);
        set(player, REDUCTION, Math.max(0.0D, Math.min(0.9D, s.virtualBonus(d, "final_reduction"))));
    }

    private static double prof(RpgSetting s, PlayerRpgData d, String kind) { return d.getProficiencyLevel(kind) * s.profBonusPerLevel(kind); }

    private static void set(ServerPlayer player, DeferredHolder<Attribute, Attribute> attribute, double value) {
        AttributeInstance a = player.getAttribute(attribute);
        if (a == null) return;
        double v = Math.round(value * 1000.0D) / 1000.0D;
        for (AttributeModifier m : java.util.List.copyOf(a.getModifiers())) if (!m.id().equals(ID)) a.removeModifier(m.id());
        AttributeModifier old = a.getModifier(ID);
        if (v == 0.0D) { if (old != null) a.removeModifier(ID); return; }
        if (old == null || Math.abs(old.amount() - v) > 1.0E-6) a.addOrUpdateTransientModifier(new AttributeModifier(ID, v, AttributeModifier.Operation.ADD_VALUE));
    }
}
