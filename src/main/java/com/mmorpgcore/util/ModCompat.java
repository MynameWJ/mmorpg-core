package com.mmorpgcore.util;

import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.neoforged.fml.ModList;

/** 軟前置連動：全部以 ModList + Registry 動態查找，未安裝時回傳 Optional.empty()，不會崩潰。 */
public final class ModCompat {
    private ModCompat() {}

    public static final String APOTHIC_ATTRIBUTES = "apothic_attributes";
    public static final String APOTHEOSIS = "apotheosis";
    public static final String IRONS_SPELLBOOKS = "irons_spellbooks";
    public static final String ARS_NOUVEAU = "ars_nouveau";
    public static final String MAID = "touhou_little_maid";
    public static final String TACZ = "tacz";
    public static final String FARMERS_DELIGHT = "farmersdelight";

    public static boolean isLoaded(String modId) {
        ModList list = ModList.get();
        return list != null && list.isLoaded(modId);
    }

    /** 有安裝任一魔法模組 (鐵魔法 / Ars Nouveau)。 */
    public static boolean magicInstalled() {
        return isLoaded(IRONS_SPELLBOOKS) || isLoaded(ARS_NOUVEAU);
    }

    /** 有安裝槍械模組 (TaC Zero)。 */
    public static boolean gunInstalled() {
        return isLoaded(TACZ);
    }

    /** 沒安裝 Apothic Attributes 時，由本模組自行實作的屬性 (暴擊、閃避)。 */
    public static boolean isBuiltInFallback(String attributeId) {
        return !isLoaded(APOTHIC_ATTRIBUTES)
                && (attributeId.equals(CRIT_CHANCE) || attributeId.equals(CRIT_DAMAGE) || attributeId.equals(DODGE_CHANCE));
    }

    public static final String CRIT_CHANCE = "apothic_attributes:crit_chance";
    public static final String CRIT_DAMAGE = "apothic_attributes:crit_damage";
    public static final String DODGE_CHANCE = "apothic_attributes:dodge_chance";

    /** 依 modId 與屬性路徑查找 Attribute Holder。 */
    public static Optional<Holder<Attribute>> attribute(String modId, String path) {
        if (!isLoaded(modId)) return Optional.empty();
        ResourceLocation id = RpgRules.rl(modId, path);
        return BuiltInRegistries.ATTRIBUTE.getHolder(id).<Holder<Attribute>>map(h -> h);
    }

    // ---- Apothic Attributes ----
    public static Optional<Holder<Attribute>> critChance()  { return attribute(APOTHIC_ATTRIBUTES, "crit_chance"); }
    public static Optional<Holder<Attribute>> critDamage()  { return attribute(APOTHIC_ATTRIBUTES, "crit_damage"); }
    public static Optional<Holder<Attribute>> dodgeChance() { return attribute(APOTHIC_ATTRIBUTES, "dodge_chance"); }
    public static Optional<Holder<Attribute>> lifeSteal()   { return attribute(APOTHIC_ATTRIBUTES, "life_steal"); }

    // ---- Iron's Spells 'n Spellbooks ----
    public static Optional<Holder<Attribute>> ironsMaxMana()    { return attribute(IRONS_SPELLBOOKS, "max_mana"); }
    public static Optional<Holder<Attribute>> ironsManaRegen()  { return attribute(IRONS_SPELLBOOKS, "mana_regen"); }
    public static Optional<Holder<Attribute>> ironsSpellPower() { return attribute(IRONS_SPELLBOOKS, "spell_power"); }

    // ---- Ars Nouveau ----
    public static Optional<Holder<Attribute>> arsMaxMana()   { return attribute(ARS_NOUVEAU, "ars_nouveau.perk.max_mana"); }
    public static Optional<Holder<Attribute>> arsManaRegen() { return attribute(ARS_NOUVEAU, "ars_nouveau.perk.mana_regen"); }
}
