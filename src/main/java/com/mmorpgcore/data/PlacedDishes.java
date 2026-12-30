package com.mmorpgcore.data;

import com.mmorpgcore.item.ChefMark;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/** 放在地上一口一口吃的料理：記住哪一格是哪位廚師做的。每個維度各一份。 */
public final class PlacedDishes extends SavedData {
    private final Map<Long, ChefMark> marks = new HashMap<>();

    public static PlacedDishes of(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(PlacedDishes::new, PlacedDishes::load, null), "mmorpgcore_dishes");
    }

    public ChefMark get(BlockPos pos) { return marks.get(pos.asLong()); }

    /** mark = null 表示清掉。 */
    public void set(BlockPos pos, ChefMark mark) {
        if (mark == null ? marks.remove(pos.asLong()) != null : !mark.equals(marks.put(pos.asLong(), mark))) setDirty();
    }

    private static PlacedDishes load(CompoundTag tag, HolderLookup.Provider lookup) {
        PlacedDishes d = new PlacedDishes();
        for (Tag t : tag.getList("dishes", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            d.marks.put(c.getLong("pos"), new ChefMark(c.getString("name"), c.getInt("level")));
        }
        return d;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider lookup) {
        ListTag list = new ListTag();
        marks.forEach((pos, m) -> {
            CompoundTag c = new CompoundTag();
            c.putLong("pos", pos);
            c.putString("name", m.name());
            c.putInt("level", m.level());
            list.add(c);
        });
        tag.put("dishes", list);
        return tag;
    }
}
