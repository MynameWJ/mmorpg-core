package com.mmorpgcore.item;

import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.AttributeUpdater;
import com.mmorpgcore.util.RpgRules;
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

/** 職業重製券：把主職與副職專精改回「未選擇」(種族不變)，之後按 O 重新選擇。 */
public class ResetClassItem extends Item {
    public ResetClassItem(Properties properties) {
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
        if (RpgRules.NONE.equals(data.getPlayerClass()) && RpgRules.NONE.equals(data.getFocus())) {
            RpgService.actionBar(sp, "§c你還沒選主職與副職，不需要重製");
            return InteractionResultHolder.fail(stack);
        }

        data.setPlayerClass(RpgRules.NONE);
        data.setFocus(RpgRules.NONE);
        AttributeUpdater.reapply(sp);
        RpgSync.sync(sp);
        stack.consume(1, sp);
        level.playSound(null, sp.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 1.0F);
        sp.sendSystemMessage(com.mmorpgcore.util.Tr.to(sp, "§6[RPG] §f主職與副職專精已重製！請按 §aO§f 重新選擇 (種族、等級、副職經驗不變)"));
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.mmorpgcore.reset_class").withStyle(ChatFormatting.GRAY));
    }
}
