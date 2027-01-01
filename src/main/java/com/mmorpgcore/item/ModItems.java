package com.mmorpgcore.item;

import com.mmorpgcore.MmorpgCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {
    private ModItems() {}

    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MmorpgCore.MODID);
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS =
            DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MmorpgCore.MODID);

    // 預設只能從創造模式分頁取得；合成表與寶箱出現機率由設定檔決定，見 TicketSources
    public static final DeferredItem<ResetRaceItem> RESET_RACE =
            ITEMS.registerItem("reset_race", props -> new ResetRaceItem(props.stacksTo(16)));
    public static final DeferredItem<ResetClassItem> RESET_CLASS =
            ITEMS.registerItem("reset_class", props -> new ResetClassItem(props.stacksTo(16)));
    public static final DeferredItem<ResetStatsItem> RESET_STATS =
            ITEMS.registerItem("reset_stats", props -> new ResetStatsItem(props.stacksTo(16)));

    public static final DeferredItem<XpBoostTicketItem> XP_BOOST_2 =
            ITEMS.registerItem("xp_boost_2", props -> new XpBoostTicketItem(props.stacksTo(16), 2));
    public static final DeferredItem<XpBoostTicketItem> XP_BOOST_3 =
            ITEMS.registerItem("xp_boost_3", props -> new XpBoostTicketItem(props.stacksTo(16), 3));
    public static final DeferredItem<XpBoostTicketItem> XP_BOOST_5 =
            ITEMS.registerItem("xp_boost_5", props -> new XpBoostTicketItem(props.stacksTo(16), 5));

    public static final DeferredItem<TrainingDummyItem> TRAINING_DUMMY =
            ITEMS.registerItem("training_dummy", props -> new TrainingDummyItem(props.stacksTo(16)));

    public static final DeferredItem<HandbookItem> HANDBOOK =
            ITEMS.registerItem("handbook", props -> new HandbookItem(props.stacksTo(1)));

    /** 創造模式專屬分頁。 */
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> MAIN_TAB = CREATIVE_TABS.register("main",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.mmorpgcore"))
                    .icon(() -> new ItemStack(XP_BOOST_5.get()))
                    .displayItems((parameters, output) -> {
                        output.accept(HANDBOOK.get());
                        output.accept(RESET_RACE.get());
                        output.accept(RESET_CLASS.get());
                        output.accept(RESET_STATS.get());
                        output.accept(XP_BOOST_2.get());
                        output.accept(XP_BOOST_3.get());
                        output.accept(XP_BOOST_5.get());
                        output.accept(TRAINING_DUMMY.get());
                    })
                    .build());
}
