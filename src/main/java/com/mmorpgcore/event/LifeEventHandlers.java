package com.mmorpgcore.event;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.PlacedOres;
import com.mmorpgcore.logic.LifeService;
import com.mmorpgcore.logic.PartyService;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.network.OreSensePayload;
import com.mmorpgcore.util.RpgRules;
import com.mmorpgcore.util.RpgTags;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.AgeableMob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.BabyEntitySpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;
import net.neoforged.neoforge.event.entity.player.ItemFishedEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** 副職的事件：吃東西、上菜、挖礦、收成、畜牧、釣魚。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class LifeEventHandlers {
    private LifeEventHandlers() {}

    @SubscribeEvent
    public static void onStop(ServerStoppedEvent event) {
        PENDING.clear();
        LifeService.clear();
        LifeService.clearCooldowns();
    }

    private static double bonus(ServerPlayer p, String name) { return RpgSetting.get().virtualBonus(RpgService.data(p), name); }

    private static boolean roll(ServerPlayer p, String name) {
        double chance = bonus(p, name);
        return chance > 0.0D && p.getRandom().nextDouble() < chance;
    }

    // ------------------------------------------------------------------ 廚師
    @SubscribeEvent
    public static void onFoodFinish(LivingEntityUseItemEvent.Finish event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player)) return;
        FoodProperties food = event.getItem().get(DataComponents.FOOD);
        if (food != null) LifeService.onEat(player, event.getItem(), food);
    }

    /** 上菜：拿著料理蹲下右鍵。 */
    @SubscribeEvent
    public static void onServe(PlayerInteractEvent.RightClickItem event) {
        if (!event.getEntity().isSecondaryUseActive() || !event.getItemStack().has(DataComponents.FOOD)) return;
        if (RpgSetting.get().virtualBonus(event.getEntity().getData(com.mmorpgcore.data.ModAttachments.PLAYER_DATA), "serve") <= 0.0D
                || !event.getItemStack().has(com.mmorpgcore.item.ChefMark.TYPE)) return; // 只有廚師做的料理可以上菜
        event.setCanceled(true); // 兩端都取消，才不會同時開始吃
        event.setCancellationResult(InteractionResult.CONSUME);
        if (event.getEntity() instanceof ServerPlayer p && RpgService.isRealPlayer(p)) LifeService.serve(p, event.getItemStack());
    }

    // ------------------------------------------------------------------ 礦工與農夫
    /** 剛剛挖掉的天然礦石，掉落時才知道能不能多掉一份。 */
    private static BlockPos naturalOre;
    private static UUID naturalBy;

    @SubscribeEvent(priority = EventPriority.LOWEST) // 等領地模組決定要不要取消
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        naturalOre = null;
        if (!(event.getPlayer() instanceof ServerPlayer player)
                || !RpgService.isRealPlayer(player) || player.isCreative()) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockState state = event.getState();
        if (RpgTags.isOre(state)) handleOre(player, level, state, event.getPos());
        else if (RpgEventHandlers.isCropLike(state) && RpgEventHandlers.isMature(state)) rewardHarvest(player);
    }

    private static void handleOre(ServerPlayer player, ServerLevel level, BlockState state, BlockPos pos) {
        // 放置過的礦再挖不給經驗 (遠古遺骸不用絲綢之觸也會掉自己)
        if (PlacedOres.remove(level, pos)) {
            RpgService.actionBar(player, "§7放置過的礦石不提供礦工經驗");
            return;
        }
        // 絲綢之觸且掉落「礦石方塊本身」→ 不給經驗
        if (silkTouchYieldsBlock(player, level, state, pos)) {
            RpgService.actionBar(player, "§7以絲綢之觸採集的礦石不提供礦工經驗");
            return;
        }
        if (!player.hasCorrectToolForDrops(state, level, pos)) return;
        naturalOre = pos.immutable();
        naturalBy = player.getUUID();
        if (state.is(net.minecraft.tags.BlockTags.DIAMOND_ORES) && RpgRules.MINER.equals(RpgService.data(player).getFocus())) com.mmorpgcore.logic.Achievements.award(player, "miner_diamond");
        LifeService.grant(player, RpgRules.MINER, RpgSetting.get().life(RpgTags.isRichOre(state) ? "rich_ore_xp" : "ore_xp"), "挖礦");
        sense(player, level, state, pos);
    }

    /** 礦脈感應：附近同種的礦亮幾秒，同隊也看得到。 */
    private static void sense(ServerPlayer player, ServerLevel level, BlockState state, BlockPos pos) {
        int range = (int) Math.min(16, Math.round(bonus(player, "ore_sense")));
        if (range <= 0) return;
        String kind = oreKind(state);
        List<BlockPos> found = new ArrayList<>();
        for (BlockPos at : BlockPos.betweenClosed(pos.offset(-range, -range, -range), pos.offset(range, range, range))) {
            if (at.equals(pos) || at.distSqr(pos) > range * range || !level.isLoaded(at)) continue;
            BlockState b = level.getBlockState(at);
            if (RpgTags.isOre(b) && oreKind(b).equals(kind)) found.add(at.immutable());
            if (found.size() >= OreSensePayload.MAX) break;
        }
        if (found.isEmpty()) return;
        OreSensePayload packet = new OreSensePayload(found, (int) Math.round(RpgSetting.get().ability("sense_seconds") * 20));
        for (UUID id : PartyService.members(player.server, player.getUUID())) {
            ServerPlayer p = player.server.getPlayerList().getPlayer(id);
            if (p != null && p.level() == level && p.distanceToSqr(player) <= 64 * 64) PacketDistributor.sendToPlayer(p, packet);
        }
    }

    /** 一般與深板岩的同種礦視為一樣。 */
    private static String oreKind(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().replace("deepslate_", "").replace("_deepslate", "");
    }

    private static boolean silkTouchYieldsBlock(ServerPlayer player, ServerLevel level, BlockState state, BlockPos pos) {
        ItemStack tool = player.getMainHandItem();
        Holder<Enchantment> silk = level.registryAccess()
                .lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH);
        if (EnchantmentHelper.getItemEnchantmentLevel(silk, tool) <= 0) return false;
        Item self = state.getBlock().asItem();
        for (ItemStack drop : Block.getDrops(state, level, pos, level.getBlockEntity(pos), player, tool)) {
            if (drop.is(self)) return true;
        }
        return false;
    }

    private static void rewardHarvest(ServerPlayer player) {
        LifeService.grant(player, RpgRules.FARMER, RpgSetting.get().life("crop_xp"), "收成");
    }

    /** 這次收成總共幾份：1、雙倍 2、大豐收 5。 */
    private static int harvestTimes(ServerPlayer p) {
        if (!roll(p, "bumper_harvest")) return roll(p, "double_harvest") ? 2 : 1;
        com.mmorpgcore.logic.Achievements.award(p, "farmer_bumper");
        return 5;
    }

    @SubscribeEvent
    public static void onBlockDrops(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player)) return;
        int times = 1;
        if (RpgEventHandlers.isCropLike(event.getState()) && RpgEventHandlers.isMature(event.getState())) times = harvestTimes(player);
        else if (event.getPos().equals(naturalOre) && player.getUUID().equals(naturalBy)) {
            naturalOre = null;
            if (roll(player, "ore_extra")) times = 2;
        }
        if (times <= 1) return;
        for (ItemEntity drop : List.copyOf(event.getDrops())) {
            for (int i = 1; i < times; i++) event.getDrops().add(copy(event.getLevel(), drop));
        }
    }

    private static ItemEntity copy(ServerLevel level, ItemEntity drop) {
        ItemEntity extra = new ItemEntity(level, drop.getX(), drop.getY(), drop.getZ(), drop.getItem().copy());
        extra.setDefaultPickUpDelay();
        return extra;
    }

    // ---- 右鍵收成：各模組沒有共同事件，所以記錄點擊當下的成熟狀態，下一 tick 看有沒有被收成 ----
    private record PendingHarvest(UUID playerId, ResourceKey<Level> dim, BlockPos pos, BlockState before,
                                  IntegerProperty age, Set<Integer> items, int tick) {}

    private static final List<PendingHarvest> PENDING = new ArrayList<>();

    private static AABB around(BlockPos pos) { return new AABB(pos).inflate(1.0D); }

    @SubscribeEvent
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getEntity() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player)) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos pos = event.getPos().immutable();
        BlockState state = level.getBlockState(pos);
        if (!RpgEventHandlers.isCropLike(state) || !RpgEventHandlers.isMature(state)) return;
        IntegerProperty age = RpgEventHandlers.findAgeProperty(state);
        if (age == null || PENDING.size() > 256) return;
        for (PendingHarvest p : PENDING) {
            if (p.playerId().equals(player.getUUID()) && p.pos().equals(pos)) return;
        }
        Set<Integer> items = new HashSet<>(); // 原本就掉在地上的不算
        for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, around(pos))) items.add(e.getId());
        PENDING.add(new PendingHarvest(player.getUUID(), level.dimension(), pos, state, age, items, player.server.getTickCount()));
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) return;
        MinecraftServer server = event.getServer();
        int now = server.getTickCount();
        for (Iterator<PendingHarvest> it = PENDING.iterator(); it.hasNext(); ) {
            PendingHarvest p = it.next();
            if (p.tick() >= now) continue; // 等到下一 tick 再判斷
            it.remove();
            ServerLevel level = server.getLevel(p.dim());
            ServerPlayer player = server.getPlayerList().getPlayer(p.playerId());
            if (level == null || player == null) continue;
            BlockState after = level.getBlockState(p.pos());
            if (after.is(p.before().getBlock()) && !(after.hasProperty(p.age()) && after.getValue(p.age()) < p.before().getValue(p.age()))) continue;
            rewardHarvest(player);
            int times = harvestTimes(player);
            if (times <= 1) continue;
            for (ItemEntity e : level.getEntitiesOfClass(ItemEntity.class, around(p.pos()))) {
                // 只複製這次收成掉出來的食物與種子，玩家丟的東西不算
                if (p.items().contains(e.getId()) || e.tickCount > 3 || e.getOwner() != null || !isProduce(p.before(), e.getItem())) continue;
                for (int i = 1; i < times; i++) level.addFreshEntity(copy(level, e));
            }
        }
    }

    private static boolean isProduce(BlockState crop, ItemStack stack) {
        return stack.has(DataComponents.FOOD) || stack.is(crop.getBlock().asItem())
                || stack.is(net.neoforged.neoforge.common.Tags.Items.SEEDS) || stack.is(net.neoforged.neoforge.common.Tags.Items.CROPS);
    }

    // ------------------------------------------------------------------ 畜牧
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBabySpawn(BabyEntitySpawnEvent event) {
        if (!(event.getCausedByPlayer() instanceof ServerPlayer player) || !RpgService.isRealPlayer(player) || event.getChild() == null) return;
        LifeService.grant(player, RpgRules.FARMER, RpgSetting.get().life("breed_xp"), "畜牧");
        if (!roll(player, "breed_extra") || !(event.getParentA() instanceof AgeableMob a) || !(event.getParentB() instanceof AgeableMob b)
                || !(a.level() instanceof ServerLevel level)) return;
        AgeableMob twin = a.getBreedOffspring(level, b);
        if (twin == null) return;
        twin.setBaby(true);
        twin.moveTo(a.getX(), a.getY(), a.getZ(), 0.0F, 0.0F);
        level.addFreshEntityWithPassengers(twin);
        RpgService.actionBar(player, "§a多生了一隻！");
    }

    /** 動物多掉一份。只算可以疊的一般掉落物，馬鞍、背包裡的東西不會複製。 */
    @SubscribeEvent
    public static void onAnimalDrops(LivingDropsEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer p) || !RpgService.isRealPlayer(p)) return;
        if (!(event.getEntity() instanceof Animal animal) || animal instanceof AbstractHorse || animal.isBaby()
                || animal instanceof OwnableEntity pet && pet.getOwnerUUID() != null || !roll(p, "animal_drops")) return;
        for (ItemEntity drop : List.copyOf(event.getDrops())) {
            if (drop.getItem().isStackable() && !drop.getItem().has(DataComponents.CONTAINER)) event.getDrops().add(copy((ServerLevel) animal.level(), drop));
        }
    }

    // ------------------------------------------------------------------ 漁夫
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onFished(ItemFishedEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer p) || !RpgService.isRealPlayer(p)) return;
        ServerLevel level = p.serverLevel();
        BlockPos at = event.getHookEntity().blockPosition();
        RpgSetting s = RpgSetting.get();
        List<ItemStack> extra = new ArrayList<>();
        if (roll(p, "fish_extra")) event.getDrops().forEach(i -> { if (i.isStackable()) extra.add(i.copy()); });
        // 原版寶物約 5%，加成 = 另外再抽一次寶物的機率；一樣要在開闊水域
        double treasure = 0.05D * bonus(p, "fish_treasure");
        if (treasure > 0.0D && event.getHookEntity().isOpenWaterFishing() && p.getRandom().nextDouble() < treasure) {
            LootParams params = new LootParams.Builder(level).withParameter(LootContextParams.ORIGIN, event.getHookEntity().position())
                    .withParameter(LootContextParams.TOOL, p.getMainHandItem()).withParameter(LootContextParams.THIS_ENTITY, event.getHookEntity())
                    .withLuck(p.getLuck()).create(LootContextParamSets.FISHING);
            com.mmorpgcore.logic.Achievements.award(p, "fisher_treasure");
            extra.addAll(p.server.reloadableRegistries().getLootTable(BuiltInLootTables.FISHING_TREASURE).getRandomItems(params));
        }
        for (ItemStack i : extra) if (!p.getInventory().add(i)) p.drop(i, false);
        LifeService.grant(p, RpgRules.FISHER, s.life("fish_xp") * LifeService.fishFactor(p, at), "釣魚");
    }
}
