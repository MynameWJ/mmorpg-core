package com.mmorpgcore.compat;

import com.mmorpgcore.util.ModCompat;
import com.mojang.logging.LogUtils;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** 飾品欄 (Curios) 連動。用反射，沒裝也不會崩潰。 */
public final class CurioCompat {
    private CurioCompat() {}

    private static boolean tried;
    private static Method inventory, find, match, curios, stacksOf;

    /** 飾品欄裡有沒有戴著清單中任何一件。 */
    public static boolean wearsAny(LivingEntity entity, List<String> ids) {
        if (ids.isEmpty() || !ready()) return false;
        try {
            Object worn = ((Optional<?>) inventory.invoke(null, entity)).orElse(null);
            if (worn == null) return false;
            for (String id : ids) {
                ResourceLocation key = ResourceLocation.tryParse(id);
                Item item = key == null ? Items.AIR : BuiltInRegistries.ITEM.get(key);
                if (item != Items.AIR && ((Optional<?>) find.invoke(worn, item)).isPresent()) return true;
            }
        } catch (ReflectiveOperationException e) {
            LogUtils.getLogger().warn("[MMORPG Core] 讀取飾品欄失敗，之後不再嘗試", e);
            find = null;
        }
        return false;
    }

    /** 真的戴著七咒戒 (怪物設定檔 full_pain_items 的飾品)：承受詛咒的人，其他飾品的加傷才放寬到 late_boost_free_trinket 倍。放背包、拿手上都不算。 */
    public static boolean cursed(LivingEntity entity) { return wearsAny(entity, com.mmorpgcore.config.ConfigManager.mob().fullPainItems()); }

    private record Seen(long time, boolean uses) {}
    private static final java.util.Map<LivingEntity, Seen> USES = new java.util.WeakHashMap<>();

    /**
     * 這個人有沒有在用清單裡那些模組的道具：飾品欄、雙手、盔甲，或背包裡不能堆疊的 (書、圖騰)。
     * 沒裝那些模組、或裝了但沒用的人一律 false，走原本的公式。每秒看一次，同一刻的答案一定相同。
     */
    public static boolean uses(net.minecraft.world.entity.Entity entity, List<String> mods) {
        if (entity instanceof net.minecraft.world.entity.OwnableEntity pet && !(entity instanceof net.minecraft.world.entity.player.Player)) entity = pet.getOwner();
        if (mods.isEmpty() || !(entity instanceof net.minecraft.world.entity.player.Player player) || mods.stream().noneMatch(ModCompat::isLoaded)) return false;
        long now = player.level().getGameTime();
        Seen seen = USES.get(player);
        if (seen == null || now < seen.time || now - seen.time >= 20) USES.put(player, seen = new Seen(now, look(player, mods)));
        return seen.uses;
    }

    private static boolean look(net.minecraft.world.entity.player.Player player, List<String> mods) {
        java.util.function.Predicate<net.minecraft.world.item.ItemStack> ours = s -> !s.isEmpty() && mods.contains(BuiltInRegistries.ITEM.getKey(s.getItem()).getNamespace());
        for (net.minecraft.world.entity.EquipmentSlot slot : net.minecraft.world.entity.EquipmentSlot.values()) if (ours.test(player.getItemBySlot(slot))) return true;
        for (net.minecraft.world.item.ItemStack s : player.getInventory().items) if (s.getMaxStackSize() == 1 && ours.test(s)) return true;
        if (!ready()) return false;
        try {
            Object worn = ((Optional<?>) inventory.invoke(null, player)).orElse(null);
            return worn != null && ((Optional<?>) match.invoke(worn, ours)).isPresent();
        } catch (ReflectiveOperationException e) { return false; }
    }

    private static final java.util.Map<LivingEntity, Seen> OTHERS = new java.util.WeakHashMap<>();

    /** 飾品欄裡有沒有「清單以外的模組」的飾品。原版與本模組的不算。戴著的話每秒才重看一次。 */
    public static boolean wearsOther(net.minecraft.world.entity.player.Player player, List<String> known) {
        boolean curio = ready();
        if (!curio && !ModCompat.isLoaded("accessories")) return false;
        long now = player.level().getGameTime();
        Seen seen = OTHERS.get(player);
        if (seen == null || !seen.uses || now < seen.time || now - seen.time >= 20) { // 沒戴的不記住，剛戴上的那一下就要算到
            boolean other = !accessories(player, known).isEmpty();
            if (!other && curio) try {
                Object worn = ((Optional<?>) inventory.invoke(null, player)).orElse(null);
                java.util.function.Predicate<net.minecraft.world.item.ItemStack> test = s -> {
                    String mod = s.isEmpty() ? "minecraft" : BuiltInRegistries.ITEM.getKey(s.getItem()).getNamespace();
                    return !mod.equals("minecraft") && !mod.equals("mmorpgcore") && !known.contains(mod);
                };
                other = worn != null && ((Optional<?>) match.invoke(worn, test)).isPresent();
            } catch (ReflectiveOperationException e) { /* 讀不到就當作沒戴 */ }
            OTHERS.put(player, seen = new Seen(now, other));
        }
        return seen.uses;
    }

    private static boolean accessoriesTried;
    private static Method accessoriesGet, accessoriesAll, accessoryStack;
    /** 另一套飾品欄 (Accessories，以太用的)：戴著的飾品屬於哪些模組，清單以內的不算。沒裝就是空的。 */
    private static java.util.Set<String> accessories(LivingEntity entity, List<String> known) {
        if (!accessoriesTried) {
            accessoriesTried = true;
            if (ModCompat.isLoaded("accessories")) try {
                Class<?> cap = Class.forName("io.wispforest.accessories.api.AccessoriesCapability");
                accessoriesAll = cap.getMethod("getAllEquipped");
                accessoryStack = Class.forName("io.wispforest.accessories.api.slot.SlotEntryReference").getMethod("stack");
                accessoriesGet = cap.getMethod("get", LivingEntity.class);
            } catch (ReflectiveOperationException e) { LogUtils.getLogger().warn("[MMORPG Core] 這個版本的 Accessories 不支援", e); }
        }
        if (accessoriesGet == null) return java.util.Set.of();
        java.util.Set<String> out = new java.util.HashSet<>();
        try {
            Object worn = accessoriesGet.invoke(null, entity);
            if (worn != null) for (Object e : (List<?>) accessoriesAll.invoke(worn)) {
                net.minecraft.world.item.ItemStack s = (net.minecraft.world.item.ItemStack) accessoryStack.invoke(e);
                String mod = s.isEmpty() ? "minecraft" : BuiltInRegistries.ITEM.getKey(s.getItem()).getNamespace();
                if (!mod.equals("minecraft") && !mod.equals("mmorpgcore") && !known.contains(mod)) out.add(mod);
            }
        } catch (ReflectiveOperationException e) { return java.util.Set.of(); }
        return out;
    }

    private static boolean givesTried;
    private static Method slotId, gives;
    private static java.lang.reflect.Constructor<?> slotContext;

    /** 每件戴著的飾品，和它給的屬性 (照 Curios 自己問的方式問)。面板顯示用。 */
    public static void eachWorn(net.minecraft.world.entity.player.Player player,
            java.util.function.BiConsumer<net.minecraft.world.item.ItemStack, com.google.common.collect.Multimap<net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute>, net.minecraft.world.entity.ai.attributes.AttributeModifier>> each) {
        eachAccessory(player, each);
        if (!ready()) return;
        if (!givesTried) {
            givesTried = true;
            try {
                Class<?> api = Class.forName("top.theillusivec4.curios.api.CuriosApi"), ctx = Class.forName("top.theillusivec4.curios.api.SlotContext");
                slotContext = ctx.getConstructor(String.class, LivingEntity.class, int.class, boolean.class, boolean.class);
                slotId = api.getMethod("getSlotId", ctx);
                gives = api.getMethod("getAttributeModifiers", ctx, ResourceLocation.class, net.minecraft.world.item.ItemStack.class);
            } catch (ReflectiveOperationException e) { gives = null; }
        }
        try {
            Object worn = ((Optional<?>) inventory.invoke(null, player)).orElse(null);
            if (worn == null) return;
            for (var e : ((java.util.Map<?, ?>) curios.invoke(worn)).entrySet()) {
                var stacks = (net.neoforged.neoforge.items.IItemHandler) stacksOf.invoke(e.getValue());
                for (int i = 0; i < stacks.getSlots(); i++) {
                    net.minecraft.world.item.ItemStack s = stacks.getStackInSlot(i);
                    if (s.isEmpty()) continue;
                    com.google.common.collect.Multimap<net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute>, net.minecraft.world.entity.ai.attributes.AttributeModifier> map = com.google.common.collect.ImmutableMultimap.of();
                    if (gives != null) try {
                        Object ctx = slotContext.newInstance(e.getKey().toString(), player, i, false, true);
                        @SuppressWarnings("unchecked") var got = (com.google.common.collect.Multimap<net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute>, net.minecraft.world.entity.ai.attributes.AttributeModifier>) gives.invoke(null, ctx, slotId.invoke(null, ctx), s);
                        if (got != null) map = got;
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError x) { /* 這件問不到就當作沒寫 */ }
                    each.accept(s, map);
                }
            }
        } catch (ReflectiveOperationException | ClassCastException e) { /* 讀不到就不列 */ }
    }

    private static boolean accessoryGivesTried;
    private static Method accessoryRef, accessoryGives, accessoryMap;
    /** 同上，另一套飾品欄 (Accessories)。 */
    private static void eachAccessory(net.minecraft.world.entity.player.Player player,
            java.util.function.BiConsumer<net.minecraft.world.item.ItemStack, com.google.common.collect.Multimap<net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute>, net.minecraft.world.entity.ai.attributes.AttributeModifier>> each) {
        accessories(player, List.of()); // 順便準備好反射
        if (accessoriesGet == null) return;
        if (!accessoryGivesTried) {
            accessoryGivesTried = true;
            try {
                Class<?> ref = Class.forName("io.wispforest.accessories.api.slot.SlotReference");
                accessoryRef = Class.forName("io.wispforest.accessories.api.slot.SlotEntryReference").getMethod("reference");
                accessoryGives = Class.forName("io.wispforest.accessories.api.AccessoriesAPI").getMethod("getAttributeModifiers", net.minecraft.world.item.ItemStack.class, ref);
                accessoryMap = accessoryGives.getReturnType().getMethod("getAttributeModifiers", boolean.class);
            } catch (ReflectiveOperationException e) { accessoryMap = null; }
        }
        try {
            Object worn = accessoriesGet.invoke(null, player);
            if (worn != null) for (Object e : (List<?>) accessoriesAll.invoke(worn)) {
                net.minecraft.world.item.ItemStack s = (net.minecraft.world.item.ItemStack) accessoryStack.invoke(e);
                if (s.isEmpty()) continue;
                com.google.common.collect.Multimap<net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute>, net.minecraft.world.entity.ai.attributes.AttributeModifier> map = com.google.common.collect.ImmutableMultimap.of();
                if (accessoryMap != null) try {
                    @SuppressWarnings("unchecked") var got = (com.google.common.collect.Multimap<net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute>, net.minecraft.world.entity.ai.attributes.AttributeModifier>) accessoryMap.invoke(accessoryGives.invoke(null, s, accessoryRef.invoke(e)), false);
                    if (got != null) map = got;
                } catch (ReflectiveOperationException | RuntimeException | LinkageError x) { /* 這件問不到就當作沒寫 */ }
                each.accept(s, map);
            }
        } catch (ReflectiveOperationException | ClassCastException e) { /* 讀不到就不列 */ }
    }

    private record Worn(long time, java.util.Set<String> sources) {}
    private static final java.util.Map<LivingEntity, Worn> SOURCES = new java.util.WeakHashMap<>();

    /** 身上「清單以外的模組」的飾品：每件的模組代號，加上它那格的屬性代號 (curios:欄位+第幾格)。每秒看一次。 */
    public static java.util.Set<String> otherSources(net.minecraft.world.entity.player.Player player, List<String> known) {
        boolean curio = ready();
        if (!curio && !ModCompat.isLoaded("accessories")) return java.util.Set.of();
        long now = player.level().getGameTime();
        Worn seen = SOURCES.get(player);
        if (seen != null && now >= seen.time && now - seen.time < 10) return seen.sources;
        java.util.Set<String> out = new java.util.HashSet<>(accessories(player, known));
        if (curio && wearsOther(player, known)) try {
            Object worn = ((Optional<?>) inventory.invoke(null, player)).orElse(null);
            for (var e : ((java.util.Map<?, ?>) curios.invoke(worn)).entrySet()) {
                var stacks = (net.neoforged.neoforge.items.IItemHandler) stacksOf.invoke(e.getValue());
                for (int i = 0; i < stacks.getSlots(); i++) {
                    net.minecraft.world.item.ItemStack s = stacks.getStackInSlot(i);
                    String mod = s.isEmpty() ? "minecraft" : BuiltInRegistries.ITEM.getKey(s.getItem()).getNamespace();
                    if (mod.equals("minecraft") || mod.equals("mmorpgcore") || known.contains(mod)) continue;
                    out.add(mod);
                    out.add("curios:" + e.getKey() + i);
                }
            }
        } catch (ReflectiveOperationException | ClassCastException e) { out.clear(); }
        SOURCES.put(player, new Worn(now, out));
        return out;
    }

    private static final java.util.Map<LivingEntity, Worn> ITEMS = new java.util.WeakHashMap<>();
    /** 身上每件飾品的物品代號 (原版與本模組的不算)。每半秒看一次。面板用來知道換了飾品。 */
    public static java.util.Set<String> wornItems(net.minecraft.world.entity.player.Player player) {
        if (!ready() && !ModCompat.isLoaded("accessories")) return java.util.Set.of();
        long now = player.level().getGameTime();
        Worn seen = ITEMS.get(player);
        if (seen != null && now >= seen.time && now - seen.time < 10) return seen.sources;
        java.util.Set<String> out = new java.util.HashSet<>();
        eachWorn(player, (s, g) -> {
            ResourceLocation id = BuiltInRegistries.ITEM.getKey(s.getItem());
            if (!id.getNamespace().equals("minecraft") && !id.getNamespace().equals("mmorpgcore")) out.add(id.toString());
        });
        ITEMS.put(player, new Worn(now, out));
        return out;
    }

    /** 自動測試用：換裝後馬上重看。 */
    public static void forget() { ITEMS.clear(); USES.clear(); OTHERS.clear(); SOURCES.clear(); }

    private static boolean ready() {
        if (!tried) {
            tried = true;
            if (ModCompat.isLoaded("curios")) try {
                inventory = Class.forName("top.theillusivec4.curios.api.CuriosApi").getMethod("getCuriosInventory", LivingEntity.class);
                Class<?> handler = Class.forName("top.theillusivec4.curios.api.type.capability.ICuriosItemHandler");
                find = handler.getMethod("findFirstCurio", Item.class);
                match = handler.getMethod("findFirstCurio", java.util.function.Predicate.class);
                curios = handler.getMethod("getCurios");
                stacksOf = Class.forName("top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler").getMethod("getStacks");
            } catch (ReflectiveOperationException e) {
                LogUtils.getLogger().warn("[MMORPG Core] 這個版本的 Curios 不支援", e);
            }
        }
        return find != null;
    }
}
