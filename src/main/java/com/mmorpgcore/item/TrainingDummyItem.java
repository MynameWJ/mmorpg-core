package com.mmorpgcore.item;

import com.mmorpgcore.entity.ModEntities;
import com.mmorpgcore.entity.TrainingDummy;
import com.mmorpgcore.logic.RpgService;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.phys.AABB;

/** 對地面右鍵放出訓練假人，等級預設和放的人相同。 */
public final class TrainingDummyItem extends Item {
    public TrainingDummyItem(Properties props) { super(props); }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (ctx.getClickedFace() == Direction.DOWN || ctx.getPlayer() == null) return InteractionResult.FAIL;
        BlockPos pos = new BlockPlaceContext(ctx).getClickedPos();
        double x = pos.getX() + 0.5, z = pos.getZ() + 0.5;
        if (!ctx.getLevel().noCollision(new AABB(x - 0.3, pos.getY(), z - 0.3, x + 0.3, pos.getY() + 1.95, z + 0.3))) return InteractionResult.FAIL;
        if (ctx.getLevel() instanceof ServerLevel level) {
            TrainingDummy dummy = ModEntities.TRAINING_DUMMY.get().create(level);
            if (dummy == null) return InteractionResult.FAIL;
            float yaw = Math.round((ctx.getPlayer().getYRot() + 180) / 45) * 45F;
            dummy.moveTo(x, pos.getY(), z, yaw, 0);
            dummy.setYBodyRot(yaw);
            dummy.setYHeadRot(yaw);
            dummy.setDummyLevel(RpgService.data(ctx.getPlayer()).getLevel());
            level.addFreshEntity(dummy);
            level.playSound(null, pos, SoundEvents.ARMOR_STAND_PLACE, SoundSource.BLOCKS, 0.75F, 0.8F);
            ctx.getItemInHand().consume(1, ctx.getPlayer());
        }
        return InteractionResult.sidedSuccess(ctx.getLevel().isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> lines, TooltipFlag flag) {
        for (int i = 1; i <= 3; i++) lines.add(Component.translatable("tooltip.mmorpgcore.training_dummy." + i).withStyle(ChatFormatting.GRAY));
    }
}
