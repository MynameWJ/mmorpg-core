package com.mmorpgcore.event;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.data.PlacedOres;
import com.mmorpgcore.util.RpgTags;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.PistonEvent;

/** 記錄玩家 (或機器) 放置的礦石，活塞推動時跟著移動。 */
@EventBusSubscriber(modid = MmorpgCore.MODID)
public final class PlacedOreEvents {
    private PlacedOreEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel() instanceof ServerLevel level && RpgTags.isOre(event.getPlacedBlock())) PlacedOres.mark(level, event.getPos());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPiston(PistonEvent.Pre event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        PistonStructureResolver moved = event.getStructureHelper();
        if (moved == null || !moved.resolve()) return;
        Direction way = moved.getPushDirection();
        List<BlockPos> to = new ArrayList<>();
        for (BlockPos pos : moved.getToPush()) if (PlacedOres.remove(level, pos)) to.add(pos.relative(way));
        to.forEach(pos -> PlacedOres.mark(level, pos)); // 全部移走後再記新位置，相鄰的才不會互相蓋掉
    }
}
