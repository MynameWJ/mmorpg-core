package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.AutoTest.*;

import com.mmorpgcore.client.HandbookScreen;
import com.mmorpgcore.client.RpgStatusScreen;
import com.mmorpgcore.item.ModItems;
import com.mmorpgcore.logic.RpgService;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

/** 冒險手冊：只送一次、右鍵打開、每一頁都有內容、從 O 面板打開與返回、能合成。 */
final class HandbookTest {
    private HandbookTest() {}
    private static final String[] PAGES = {"GOALS", "START", "CLASSES", "STATS", "JOBS", "MOBS", "PARTY", "GEAR", "ITEMS", "COMMANDS"};

    static void steps() {
        step(5, () -> srv(p -> {
            int had = p.getInventory().countItem(ModItems.HANDBOOK.get());
            RpgService.giveHandbook(p);
            check("第一次進遊戲送一本手冊，不會重複送", had == 1 && p.getInventory().countItem(ModItems.HANDBOOK.get()) == 1, had + " 本");
            check("手冊能用書和青金石合成", p.server.getRecipeManager().byKey(net.minecraft.resources.ResourceLocation.parse("mmorpgcore:handbook")).isPresent(), "");
        }));
        step(5, () -> { mc().setScreen(null); ItemStack was = mc().player.getMainHandItem(); new ItemStack(ModItems.HANDBOOK.get()).use(mc().level, mc().player, InteractionHand.MAIN_HAND); });
        for (String s : PAGES) {
            step(3, () -> check("手冊 " + s, mc().screen instanceof HandbookScreen h && h.press("book_" + s), ""));
            step(4, () -> { check("手冊 " + s + " 有內容", mc().screen instanceof HandbookScreen h && h.lineCount() > 3, mc().screen instanceof HandbookScreen h ? h.lineCount() + " 行" : ""); shot("60_book_" + s); });
        }
        step(3, () -> mc().setScreen(new RpgStatusScreen()));
        step(4, () -> shot("61_panel"));
        step(5, () -> check("O 面板打開手冊", mc().screen instanceof RpgStatusScreen r && r.press("handbook") && mc().screen instanceof HandbookScreen, ""));
        step(5, () -> check("返回 O 面板", mc().screen instanceof HandbookScreen h && h.press("book_close") && mc().screen instanceof RpgStatusScreen, ""));
        step(3, () -> mc().setScreen(null));
    }
}
