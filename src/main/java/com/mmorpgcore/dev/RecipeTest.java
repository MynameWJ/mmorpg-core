package com.mmorpgcore.dev;

import com.mmorpgcore.MmorpgCore;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/** 無視窗測試：已經有人合成過東西之後，才開關券的合成表 (對應 FastSuite 會快取合成表的情況)。 */
@net.neoforged.neoforge.gametest.GameTestHolder(MmorpgCore.MODID)
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class RecipeTest {
    /** 測試伺服器規定至少要登記一個測試才肯啟動；真正的檢查在 started。 */
    @net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
    @net.minecraft.gametest.framework.GameTest(templateNamespace = "minecraft", template = "igloo/top")
    public static void none(net.minecraft.gametest.framework.GameTestHelper h) { h.succeed(); }

    private static final String A = "amethyst_shard", D = "diamond", P = "paper";

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void started(ServerStartedEvent event) {
        if (!"recipe".equals(System.getProperty("mmorpgcore.scenario"))) return;
        MinecraftServer s = event.getServer();
        report("配方管理器", true, s.getRecipeManager().getClass().getName());
        cmd(s, "rpg admin default setting item.reset_class craft");
        report("原版配方可以合成", craft(s, "stick", "", "", "stick", "", "", "", "", "").isEmpty() && !craft(s, "oak_log").isEmpty(), "");
        report("開啟前不能合成", ticket(s).isEmpty(), "");
        cmd(s, "rpg admin set setting item.reset_class craft true");
        report("開啟後立刻可以合成", !ticket(s).isEmpty(), ticket(s).toString());
        cmd(s, "rpg reload");
        report("/rpg reload 後可以合成", !ticket(s).isEmpty(), "");
        var f = s.reloadResources(s.getPackRepository().getSelectedIds());
        s.managedBlock(f::isDone);
        report("/reload 後可以合成", !ticket(s).isEmpty(), "");
        cmd(s, "rpg admin default setting item.reset_class craft");
        report("關閉後立刻不能合成", ticket(s).isEmpty(), "");
        report("原版配方仍可以合成", !craft(s, "oak_log").isEmpty(), "");
        System.out.println("[配方測試] 結束");
        s.halt(false);
    }

    private static ItemStack ticket(MinecraftServer s) { return craft(s, A, D, A, D, P, D, A, D, A); }

    private static ItemStack craft(MinecraftServer s, String... ids) {
        List<ItemStack> in = new ArrayList<>(java.util.Collections.nCopies(9, ItemStack.EMPTY));
        for (int i = 0; i < ids.length; i++) if (!ids[i].isEmpty()) in.set(i, new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(ids[i]))));
        var input = CraftingInput.of(3, 3, in);
        return s.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, s.overworld())
                .map(r -> r.value().assemble(input, s.registryAccess())).orElse(ItemStack.EMPTY);
    }

    private static void cmd(MinecraftServer s, String c) { s.getCommands().performPrefixedCommand(s.createCommandSourceStack(), c); }

    private static void report(String name, boolean ok, String info) { System.out.println("[配方測試] " + (ok ? "PASS " : "FAIL ") + name + "  " + info); }
}
