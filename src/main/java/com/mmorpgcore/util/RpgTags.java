package com.mmorpgcore.util;

import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** 所有 Tag 集中管理：同時支援 NeoForge 標準 #c:* 與舊版 #forge:*，單複數名稱皆相容。 */
public final class RpgTags {
    private RpgTags() {}

    private static TagKey<Block> blockTag(String ns, String path) {
        return TagKey.create(Registries.BLOCK, RpgRules.rl(ns, path));
    }

    private static TagKey<Item> itemTag(String ns, String path) {
        return TagKey.create(Registries.ITEM, RpgRules.rl(ns, path));
    }

    // ---- 方塊 ----
    public static final List<TagKey<Block>> ORES = List.of(
            blockTag("c", "ores"), blockTag("forge", "ores"));
    public static final TagKey<Block> DEEPSLATE_ORES = blockTag("c", "ores_in_ground/deepslate");

    // ---- 物品 ----
    public static final List<TagKey<Item>> MELEE_WEAPONS = List.of(
            ItemTags.SWORDS, ItemTags.AXES,
            itemTag("c", "tools/melee_weapons"), itemTag("c", "tools/melee_weapon"),
            itemTag("forge", "tools/melee_weapons"));

    public static final List<TagKey<Item>> RANGED_WEAPONS = List.of(
            itemTag("c", "tools/bows"), itemTag("c", "tools/bow"),
            itemTag("c", "tools/crossbows"), itemTag("c", "tools/crossbow"),
            itemTag("c", "tools/ranged_weapons"), itemTag("c", "tools/ranged_weapon"),
            itemTag("forge", "tools/ranged_weapons"));

    // ---- 傷害類型 ----
    public static final TagKey<DamageType> C_IS_MAGIC =
            TagKey.create(Registries.DAMAGE_TYPE, RpgRules.rl("c", "is_magic"));
    public static final TagKey<DamageType> NEO_IS_MAGIC =
            TagKey.create(Registries.DAMAGE_TYPE, RpgRules.rl("neoforge", "is_magic"));

    // ---- 實體 ----
    public static final TagKey<EntityType<?>> BOSSES =
            TagKey.create(Registries.ENTITY_TYPE, RpgRules.rl("c", "bosses"));

    // ---- 工具方法 ----
    public static boolean isOre(BlockState state) {
        for (TagKey<Block> tag : ORES) {
            if (state.is(tag)) return true;
        }
        return false;
    }

    /** 深板岩礦 / 下界石英 / 遠古遺骸 → 18 XP。 */
    public static boolean isRichOre(BlockState state) {
        return state.is(DEEPSLATE_ORES)
                || state.is(Blocks.NETHER_QUARTZ_ORE)
                || state.is(Blocks.ANCIENT_DEBRIS);
    }

    public static boolean isMeleeWeapon(ItemStack stack) {
        for (TagKey<Item> tag : MELEE_WEAPONS) {
            if (stack.is(tag)) return true;
        }
        return false;
    }

    /** 沒有任何近戰標籤、但拿在主手會加攻擊力的武器 (很多模組只登記自己的標籤)。 */
    public static boolean untaggedMelee(ItemStack stack) {
        Item i = stack.getItem();
        if (isMeleeWeapon(stack) || isRangedWeapon(stack) || i instanceof net.minecraft.world.item.ProjectileWeaponItem
                || stack.is(net.minecraft.tags.ItemTags.PICKAXES) || stack.is(net.minecraft.tags.ItemTags.SHOVELS) || stack.is(net.minecraft.tags.ItemTags.HOES)
                || i instanceof net.minecraft.world.item.PickaxeItem || i instanceof net.minecraft.world.item.ShovelItem || i instanceof net.minecraft.world.item.HoeItem) return false;
        double[] sum = {0};
        stack.forEachModifier(net.minecraft.world.entity.EquipmentSlot.MAINHAND, (a, m) -> {
            if (a.is(net.minecraft.world.entity.ai.attributes.Attributes.ATTACK_DAMAGE)) sum[0] += m.amount();
        });
        return sum[0] > 0;
    }

    public static boolean isRangedWeapon(ItemStack stack) {
        for (TagKey<Item> tag : RANGED_WEAPONS) {
            if (stack.is(tag)) return true;
        }
        return false;
    }
}
