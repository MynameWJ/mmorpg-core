package com.mmorpgcore.event;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlacedDishes;
import com.mmorpgcore.item.ChefMark;
import com.mmorpgcore.logic.LifeService;
import com.mmorpgcore.logic.RpgService;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.StatAwardEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * 判定料理是不是廚師做的，並蓋上標記。料理模組都沒有記錄「誰做的」，所以分兩種情況抓：
 * 1. 工作台與有介面的鍋子：取出成品時遊戲會記一筆「製作了幾個」；
 * 2. 右鍵直接拿到料理的鍋具：點下去那一刻身上多出來的料理。
 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class ChefEventHandlers {
    private ChefEventHandlers() {}

    /** 剛做好、還沒蓋標記的數量。 */
    private static final Map<UUID, Map<Item, Integer>> CRAFTED = new HashMap<>();

    /** 廚師開著介面時，上一刻身上還沒標記的料理。 */
    private static final Map<UUID, Map<Item, Integer>> OPEN = new HashMap<>();

    private record Cook(ServerPlayer player, ServerLevel level, BlockPos pos, Map<Item, Integer> before, Set<Integer> onGround) {}
    private static final List<Cook> COOKING = new ArrayList<>();

    /** 右鍵點放在地上的料理：可能是吃一口、拿回來、盛一份、切片、再疊一個，或拿茶壺倒茶。 */
    private record Touch(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState before, ChefMark mark, ItemStack held,
                         Map<Item, Integer> had, Set<Integer> onGround, int food, float saturation) {}
    private static final List<Touch> TOUCHES = new ArrayList<>();

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onCrafted(StatAwardEvent event) {
        if (event.getStat().getType() != Stats.ITEM_CRAFTED || !(event.getEntity() instanceof ServerPlayer p)) return;
        Item item = (Item) event.getStat().getValue();
        // Shift 整疊拿走時，有些鍋子 (農夫樂事) 通知的是已經拿空的物品，先記下來再看身上多了什麼
        if (LifeService.chefMark(p) != null && (item == net.minecraft.world.item.Items.AIR || LifeService.chefDishes(p.level()).contains(item))) {
            CRAFTED.computeIfAbsent(p.getUUID(), k -> new HashMap<>()).merge(item, Math.max(0, event.getValue()), Integer::sum);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onUseBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer p) || !(event.getLevel() instanceof ServerLevel level) || !RpgService.isRealPlayer(p)) return;
        BlockPos pos = event.getPos().immutable();
        BlockState state = level.getBlockState(pos);
        ChefMark mark = PlacedDishes.of(level).get(pos);
        boolean chef = LifeService.chefMark(p) != null;
        Set<Integer> ground = new HashSet<>();
        for (ItemEntity e : near(level, pos)) ground.add(e.getId());
        ItemStack held = event.getItemStack();
        if ((mark != null || chef && isCookware(BuiltInRegistries.ITEM.getKey(held.getItem()))) && TOUCHES.stream().noneMatch(c -> c.player() == p && c.pos().equals(pos))) {
            TOUCHES.add(new Touch(p, level, pos, state, mark, held.copy(), servings(p), ground, p.getFoodData().getFoodLevel(), p.getFoodData().getSaturationLevel()));
        }
        if (!chef || !isCookware(state) || COOKING.stream().anyMatch(c -> c.player() == p && c.pos().equals(pos))) return;
        COOKING.add(new Cook(p, level, pos, plain(p), ground));
    }

    private static boolean isCookware(BlockState state) { return isCookware(BuiltInRegistries.BLOCK.getKey(state.getBlock())); }

    /** 農夫樂事的鍋子有介面，但也能拿碗直接舀，所以一律算。 */
    private static boolean isCookware(ResourceLocation id) {
        return LifeService.chefMod(id) && (id.getPath().equals("cooking_pot") || RpgSetting.get().chefCookware().contains(id.getPath()));
    }

    private static List<ItemEntity> near(ServerLevel level, BlockPos pos) { return level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(1.5)); }

    /** 身上還沒有標記的料理，各有幾個。 */
    private static Map<Item, Integer> plain(ServerPlayer p) { return plain(p, LifeService.chefDishes(p.level())::contains); }

    /** 同上，但從料理分出來的一份、一片也算 (它們自己沒有烹飪配方)。 */
    private static Map<Item, Integer> servings(ServerPlayer p) { return plain(p, i -> isServing(p.serverLevel(), i)); }

    private static boolean isServing(ServerLevel level, Item i) {
        return LifeService.chefDishes(level).contains(i) || LifeService.chefMod(BuiltInRegistries.ITEM.getKey(i)) && i.components().has(net.minecraft.core.component.DataComponents.FOOD);
    }

    private static Map<Item, Integer> plain(ServerPlayer p, java.util.function.Predicate<Item> dishes) {
        Map<Item, Integer> out = new HashMap<>();
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) count(out, dishes, p.getInventory().getItem(i));
        count(out, dishes, p.containerMenu.getCarried());
        return out;
    }

    private static void count(Map<Item, Integer> out, java.util.function.Predicate<Item> dishes, ItemStack s) {
        if (!s.isEmpty() && dishes.test(s.getItem()) && !s.has(ChefMark.TYPE)) out.merge(s.getItem(), s.getCount(), Integer::sum);
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        for (Cook c : COOKING) {
            ChefMark mark = LifeService.chefMark(c.player());
            if (mark == null || c.player().hasDisconnected()) continue;
            plain(c.player()).forEach((item, now) -> stamp(c.player(), item, now - c.before().getOrDefault(item, 0), mark));
            stampGround(c.level(), c.pos(), c.onGround(), LifeService.chefDishes(c.level())::contains, mark);
        }
        COOKING.clear();
        CRAFTED.forEach((id, items) -> {
            ServerPlayer p = event.getServer().getPlayerList().getPlayer(id);
            ChefMark mark = p == null ? null : LifeService.chefMark(p);
            if (mark == null) return;
            Map<Item, Integer> now = plain(p), before = OPEN.getOrDefault(id, Map.of());
            boolean unknown = items.remove(net.minecraft.world.item.Items.AIR) != null && OPEN.containsKey(id);
            items.forEach((item, n) -> stamp(p, item, unknown ? Math.max(n, now.getOrDefault(item, 0) - before.getOrDefault(item, 0)) : n, mark));
            if (unknown) now.forEach((item, n) -> { if (!items.containsKey(item)) stamp(p, item, n - before.getOrDefault(item, 0), mark); });
        });
        CRAFTED.clear();
        OPEN.clear();
        for (ServerPlayer p : event.getServer().getPlayerList().getPlayers()) {
            if (p.containerMenu != p.inventoryMenu && LifeService.chefMark(p) != null) OPEN.put(p.getUUID(), plain(p));
        }
        TOUCHES.forEach(ChefEventHandlers::touched);
        TOUCHES.clear();
    }

    /** 背包滿了、或本來就會掉在地上的料理。 */
    private static boolean stampGround(ServerLevel level, BlockPos pos, Set<Integer> before, java.util.function.Predicate<Item> dishes, ChefMark mark) {
        boolean any = false;
        for (ItemEntity e : near(level, pos)) {
            if (before.contains(e.getId()) || e.tickCount > 2 || !dishes.test(e.getItem().getItem()) || e.getItem().has(ChefMark.TYPE)) continue;
            ItemStack s = e.getItem().copy();
            s.set(ChefMark.TYPE, mark);
            e.setItem(s);
            any = true;
        }
        return any;
    }

    private static void touched(Touch t) {
        ServerPlayer p = t.player();
        BlockState after = t.level().getBlockState(t.pos());
        PlacedDishes placed = PlacedDishes.of(t.level());
        if (p.hasDisconnected() || after == t.before()) return;
        Item on = after.getBlock().asItem();
        if (t.mark() == null) { // 廚師拿茶壺倒進桌上的杯子
            if (LifeService.chefDishes(t.level()).contains(on)) placed.set(t.pos(), LifeService.chefMark(p));
            return;
        }
        boolean took = stampGround(t.level(), t.pos(), t.onGround(), i -> isServing(t.level(), i), t.mark());
        for (var e : servings(p).entrySet()) {
            int n = e.getValue() - t.had().getOrDefault(e.getKey(), 0);
            if (n <= 0) continue;
            stamp(p, e.getKey(), n, t.mark());
            took = true;
        }
        var food = p.getFoodData();
        boolean ate = bites(after) > bites(t.before()) || food.getFoodLevel() > t.food() || food.getSaturationLevel() > t.saturation();
        if (!took && ate) LifeService.applyDish(p, 1.0, t.mark());
        // 疊上去的不是同一位廚師的料理：整疊不再算，避免一份帶動整疊
        if (!took && !ate && t.held().is(on) && !t.mark().equals(t.held().get(ChefMark.TYPE))) placed.set(t.pos(), null);
        if (!after.is(t.before().getBlock())) for (BlockPos q : BlockPos.betweenClosed(t.pos().offset(-2, 0, -2), t.pos().offset(2, 0, 2))) {
            if (!t.level().getBlockState(q).is(t.before().getBlock())) placed.set(q.immutable(), null);
        }
    }

    private static int bites(BlockState state) {
        for (Property<?> p : state.getProperties()) if (p instanceof IntegerProperty i && i.getName().equals("bites")) return state.getValue(i);
        return 0;
    }

    /** 替身上 n 個沒有標記的料理蓋標記，盡量併到已有的同一疊。 */
    private static void stamp(ServerPlayer p, Item item, int n, ChefMark mark) {
        ItemStack carried = p.containerMenu.getCarried();
        if (n > 0 && carried.is(item) && !carried.has(ChefMark.TYPE) && carried.getCount() <= n) {
            carried.set(ChefMark.TYPE, mark);
            n -= carried.getCount();
        }
        var inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize() && n > 0; i++) {
            ItemStack s = inv.getItem(i);
            if (!s.is(item) || s.has(ChefMark.TYPE)) continue;
            int take = Math.min(n, s.getCount());
            n -= take;
            ItemStack made = s.copyWithCount(take);
            made.set(ChefMark.TYPE, mark);
            boolean room = false;
            for (int k = 0; k < inv.items.size(); k++) if (ItemStack.isSameItemSameComponents(inv.items.get(k), made) && inv.items.get(k).getCount() + take <= made.getMaxStackSize()) room = true;
            if (take == s.getCount() && !room) {
                s.set(ChefMark.TYPE, mark);
                continue;
            }
            s.shrink(take);
            if (!inv.add(made) && !made.isEmpty()) p.drop(made, false);
        }
        p.containerMenu.broadcastChanges();
    }

    // ------------------------------------------------------------------ 放在地上吃的料理
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        ChefMark mark = null;
        if (event.getEntity() instanceof ServerPlayer p) {
            for (InteractionHand hand : InteractionHand.values()) {
                ItemStack s = p.getItemInHand(hand);
                if (mark == null && s.has(ChefMark.TYPE) && s.is(event.getPlacedBlock().getBlock().asItem())) mark = s.get(ChefMark.TYPE);
            }
        }
        PlacedDishes placed = PlacedDishes.of(level);
        placed.set(event.getPos(), mark);
        // 佔好幾格的料理，點哪一格都要認得
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multi) for (var part : multi.getReplacedBlockSnapshots()) placed.set(part.getPos(), mark);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDrops(BlockDropsEvent event) {
        PlacedDishes placed = PlacedDishes.of(event.getLevel());
        ChefMark mark = placed.get(event.getPos());
        if (mark == null) return;
        placed.set(event.getPos(), null);
        for (ItemEntity e : event.getDrops()) {
            if (!e.getItem().is(event.getState().getBlock().asItem())) continue;
            ItemStack s = e.getItem().copy();
            s.set(ChefMark.TYPE, mark);
            e.setItem(s);
        }
    }
}
