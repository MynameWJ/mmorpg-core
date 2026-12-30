package com.mmorpgcore.item;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.util.RpgRules;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundUpdateRecipesPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingBookCategory;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapedRecipePattern;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.loot.IGlobalLootModifier;
import net.neoforged.neoforge.common.loot.LootModifier;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** 重製券與經驗加倍券的取得方式 (合成、寶箱)，內容全部來自 setting.toml 的 [items] 與 [item.*]。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class TicketSources {
    private TicketSources() {}

    public static final DeferredRegister<MapCodec<? extends IGlobalLootModifier>> LOOT =
            DeferredRegister.create(NeoForgeRegistries.GLOBAL_LOOT_MODIFIER_SERIALIZERS, MmorpgCore.MODID);

    static {
        LOOT.register("tickets", () -> ChestLoot.CODEC);
    }

    // ------------------------------------------------------------------ 寶箱
    /** 開箱當下才讀設定，所以在遊戲中改機率會立刻生效 (已經開過的寶箱不變)。 */
    public static final class ChestLoot extends LootModifier {
        static final MapCodec<ChestLoot> CODEC =
                RecordCodecBuilder.mapCodec(inst -> codecStart(inst).apply(inst, ChestLoot::new));

        ChestLoot(LootItemCondition[] conditions) {
            super(conditions);
        }

        @Override
        protected ObjectArrayList<ItemStack> doApply(ObjectArrayList<ItemStack> loot, LootContext context) {
            RpgSetting s = RpgSetting.get();
            if (!isChest(context.getQueriedLootTableId(), s)) return loot;
            for (RpgSetting.TicketDef t : s.tickets()) {
                if (t.loot() && context.getRandom().nextDouble() < t.chance()) loot.add(new ItemStack(item(t.id())));
            }
            return loot;
        }

        @Override
        public MapCodec<? extends IGlobalLootModifier> codec() {
            return CODEC;
        }
    }

    /** 原版與模組的寶箱戰利品表都放在 chests/ 底下。 */
    static boolean isChest(ResourceLocation table, RpgSetting s) {
        if (table == null) return false;
        String id = table.toString();
        if (!s.lootOnly().isEmpty()) return s.lootOnly().contains(id);
        return (table.getPath().startsWith("chests/") || table.getPath().contains("/chests/")) && !s.lootExclude().contains(id);
    }

    private static Item item(String id) {
        return BuiltInRegistries.ITEM.get(RpgRules.id(id));
    }

    // ------------------------------------------------------------------ 合成
    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) { applyRecipes(event.getServer(), false); }

    /** /reload 會清掉動態加入的配方，這裡補回去 (此時還沒送給客戶端)。 */
    @SubscribeEvent
    public static void onDatapackSync(OnDatapackSyncEvent event) { applyRecipes(event.getPlayerList().getServer(), false); }

    /** 目前生效的合成表設定。 */
    private static List<String> applied = List.of();

    /** 依設定加入或移除合成表。send = true 時，有變動就立刻通知所有玩家。 */
    public static void applyRecipes(MinecraftServer server, boolean send) {
        var manager = server.getRecipeManager();
        List<RecipeHolder<?>> all = new ArrayList<>();
        Map<ResourceLocation, RecipeHolder<?>> old = new LinkedHashMap<>();
        for (RecipeHolder<?> r : manager.getRecipes()) {
            if (r.id().getNamespace().equals(MmorpgCore.MODID) && r.id().getPath().startsWith("ticket/")) old.put(r.id(), r);
            else all.add(r);
        }
        List<RecipeHolder<?>> mine = new ArrayList<>();
        for (RpgSetting.TicketDef t : RpgSetting.get().tickets()) {
            if (t.craft()) recipe(t).ifPresent(mine::add);
        }
        if (mine.isEmpty() && old.isEmpty()) return;
        // 合成表沒變就不重送：每送一次，玩家的 JEI 都要重新載入，模組多時會卡好幾秒
        List<String> now = RpgSetting.get().tickets().stream().filter(RpgSetting.TicketDef::craft).map(t -> t.id() + t.recipe() + t.count()).toList();
        if (send && now.equals(applied) && mine.size() == old.size()) return;
        applied = now;
        all.addAll(mine);
        manager.replaceRecipes(all);
        clearFastSuiteCache(manager);
        if (!send) return;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            p.connection.send(new ClientboundUpdateRecipesPacket(manager.getOrderedRecipes()));
            p.getRecipeBook().sendInitialRecipeBook(p);
            p.awardRecipes(mine);
        }
    }

    /** FastSuite 會記住第一次查到的合成表，replaceRecipes 之後也不更新，新配方要等 /reload 才有效，所以這裡替它清掉。 */
    private static void clearFastSuiteCache(RecipeManager manager) {
        if (!manager.getClass().getName().equals("dev.shadowsoffire.fastsuite.AuxRecipeManager")) return;
        try {
            var cache = manager.getClass().getDeclaredField("cachedRecipeListMap");
            cache.setAccessible(true);
            ((Map<?, ?>) cache.get(manager)).clear();
        } catch (ReflectiveOperationException | RuntimeException e) {
            LogUtils.getLogger().warn("[MMORPG Core] 無法清除 FastSuite 的合成表快取，修改券的合成表後請執行 /reload", e);
        }
    }

    private static Optional<RecipeHolder<?>> recipe(RpgSetting.TicketDef t) {
        Map<Character, Ingredient> keys = new LinkedHashMap<>();
        List<String> rows = new ArrayList<>();
        for (int y = 0; y < 3; y++) {
            StringBuilder row = new StringBuilder();
            for (int x = 0; x < 3; x++) {
                int slot = y * 3 + x;
                Ingredient in = slot < t.recipe().size() ? ingredient(t.recipe().get(slot)) : null;
                if (in != null) keys.put((char) ('a' + slot), in);
                row.append(in == null ? ' ' : (char) ('a' + slot));
            }
            rows.add(row.toString());
        }
        if (keys.isEmpty()) return Optional.empty();
        return Optional.of(new RecipeHolder<>(RpgRules.id("ticket/" + t.id()), new ShapedRecipe("", CraftingBookCategory.MISC,
                ShapedRecipePattern.of(keys, rows), new ItemStack(item(t.id()), t.count()))));
    }

    /** "minecraft:paper" = 物品，"#minecraft:logs" = 標籤，空白 = 空格。找不到的物品 (模組已移除) 視為空格。 */
    private static Ingredient ingredient(String id) {
        if (id.isBlank()) return null;
        if (id.startsWith("#")) {
            ResourceLocation tag = ResourceLocation.tryParse(id.substring(1));
            return tag == null ? null : Ingredient.of(TagKey.create(Registries.ITEM, tag));
        }
        ResourceLocation rl = ResourceLocation.tryParse(id);
        return rl == null ? null : BuiltInRegistries.ITEM.getOptional(rl).map(Ingredient::of).orElse(null);
    }
}
