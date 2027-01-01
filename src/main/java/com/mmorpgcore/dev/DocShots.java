package com.mmorpgcore.dev;

import static com.mmorpgcore.dev.AutoTest.*;

import com.mmorpgcore.client.HandbookScreen;
import com.mmorpgcore.client.RpgStatusScreen;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.RpgSync;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** 拍說明頁用的截圖 (沒有成就通知)。 */
final class DocShots {
    private DocShots() {}
    private static void take(String n) { step(6, () -> { mc().getToasts().clear(); mc().gui.getChat().clearMessages(true); }); step(3, () -> shot(n)); }
    private static void tap(String id) { step(3, () -> check("按 " + id, mc().screen instanceof RpgStatusScreen r ? r.press(id) : mc().screen instanceof HandbookScreen h && h.press(id), "")); }

    static void steps() {
        step(5, () -> { com.mmorpgcore.client.RpgStatusScreen.pointer = new int[] {-50, -50}; mc().setScreen(new RpgStatusScreen()); });
        take("doc_race");
        tap("step_1"); take("doc_class");
        step(5, () -> srv(p -> {
            PlayerRpgData d = RpgService.data(p);
            d.setRace("ELF"); d.setPlayerClass("ASSASSIN"); d.setFocus("CHEF"); d.setLevel(32); d.setStatusPoints(6); d.addStat("STR", 40); d.addStat("AGI", 45); d.addStat("VIT", 10);
            p.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD)); p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.DIAMOND_CHESTPLATE));
            AttributeUpdater.reapply(p); RpgSync.sync(p);
        }));
        step(20, () -> mc().setScreen(new RpgStatusScreen()));
        take("doc_stats");
        for (String t : new String[] {"OVERVIEW", "CLASS", "JOB"}) { tap("tab_" + t); take("doc_" + t.toLowerCase(java.util.Locale.ROOT)); }
        step(3, () -> mc().setScreen(new RpgStatusScreen())); tap("handbook"); tap("book_GOALS"); take("doc_book");
    }
}
