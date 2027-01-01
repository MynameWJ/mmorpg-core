package com.mmorpgcore.item;

import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.RpgService;
import com.mmorpgcore.util.RpgFormat;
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

/** 經驗加倍券：右鍵使用，增加 30 分鐘；同倍率可疊加時間。 */
public class XpBoostTicketItem extends Item {
    public static final int DURATION_TICKS = 20 * 60 * 30; // 30 分鐘

    private final int multiplier;

    public XpBoostTicketItem(Properties properties, int multiplier) {
        super(properties);
        this.multiplier = multiplier;
    }

    public int getMultiplier() {
        return multiplier;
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
        data.addBoostTicks(multiplier, DURATION_TICKS);
        stack.consume(1, sp); // 創造模式不會消耗
        level.playSound(null, sp.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 1.0F, 1.0F);

        int active = data.activeBoostMultiplier();
        sp.sendSystemMessage(com.mmorpgcore.util.Tr.to(sp, "§6[RPG] §f已使用 §ax" + multiplier + " 經驗加倍券§f，+30 分鐘 (x"
                + multiplier + " 累積 §e" + RpgFormat.formatTicks(data.getBoostTicks(multiplier)) + "§f"
                + (active != multiplier ? "，目前生效倍率 x" + active + "，此倍率排隊等待" : "") + ")"));
        RpgSync.sync(sp);
        return InteractionResultHolder.sidedSuccess(stack, false);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.mmorpgcore.xp_boost.1", multiplier).withStyle(ChatFormatting.GREEN));
        tooltip.add(Component.translatable("tooltip.mmorpgcore.xp_boost.2").withStyle(ChatFormatting.GRAY));
    }
}
