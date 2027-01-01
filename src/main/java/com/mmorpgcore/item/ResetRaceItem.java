package com.mmorpgcore.item;

import com.mmorpgcore.config.RpgSetting;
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

/** 種族重製券：把種族改回「未選擇」(職業不變)，之後按 O 重新選擇種族。 */
public class ResetRaceItem extends Item {
    public ResetRaceItem(Properties properties) {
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
        if (RpgRules.NONE.equals(data.getRace())) {
            RpgService.actionBar(sp, "§c你目前沒有種族，不需要重製");
            return InteractionResultHolder.fail(stack);
        }

        String old = RpgSetting.get().raceName(data.getRace());
        data.setRace(RpgRules.NONE);
        AttributeUpdater.reapply(sp);
        RpgSync.sync(sp);
        stack.consume(1, sp);
        level.playSound(null, sp.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 1.0F);
        sp.sendSystemMessage(com.mmorpgcore.util.Tr.to(sp, "§6[RPG] §f種族已重製 (原本：" + old
                + ")！請按 §aO§f 重新選擇種族 (職業不變)"));
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.mmorpgcore.reset_race").withStyle(ChatFormatting.GRAY));
    }
}
