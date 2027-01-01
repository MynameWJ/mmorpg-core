package com.mmorpgcore.item;

import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.RpgSync;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;

/** 屬性點重製券：退還所有已配置的 STR / INT / AGI / VIT 點數。 */
public class ResetStatsItem extends Item {
    public ResetStatsItem(Properties properties) {
        super(properties);
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return true;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide() || !(player instanceof ServerPlayer sp)) {
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide());
        }

        PlayerRpgData data = RpgService.data(sp);
        int spent = data.spentPoints();
        if (spent <= 0) {
            RpgService.actionBar(sp, "§c你還沒有配置任何屬性點，不需要重製");
            return InteractionResultHolder.fail(stack);
        }

        data.setStatusPoints(data.getStatusPoints() + spent);
        data.resetStats();
        AttributeUpdater.reapply(sp);
        RpgSync.sync(sp);
        stack.consume(1, sp);
        level.playSound(null, sp.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 1.0F);
        sp.sendSystemMessage(com.mmorpgcore.util.Tr.to(sp, "§6[RPG] §f屬性點已重製！退還 §b" + spent
                + "§f 點，目前可分配 §b" + data.getStatusPoints() + "§f 點 (按 O 開啟面板)"));
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.mmorpgcore.reset_stats").withStyle(ChatFormatting.GRAY));
    }
}
