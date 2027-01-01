package com.mmorpgcore.data;

import com.mojang.serialization.Codec;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.stream.LongStream;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;

/** 一個區塊裡「被放置過」的礦石位置。再挖不給經驗，避免遠古遺骸這種會掉自己的方塊放了又挖。隨區塊存檔。 */
public final class PlacedOres {
    public static final Codec<PlacedOres> CODEC = Codec.LONG_STREAM.xmap(PlacedOres::new, o -> LongStream.of(o.at.toLongArray()));

    private final LongOpenHashSet at = new LongOpenHashSet();

    public PlacedOres() {}
    private PlacedOres(LongStream in) { in.forEach(at::add); }

    public static void mark(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = level.getChunkAt(pos);
        if (chunk.getData(ModAttachments.PLACED_ORES).at.add(pos.asLong())) chunk.setUnsaved(true);
    }

    public static boolean isPlaced(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = level.getChunkAt(pos);
        return chunk.hasData(ModAttachments.PLACED_ORES) && chunk.getData(ModAttachments.PLACED_ORES).at.contains(pos.asLong());
    }

    /** 方塊離開這個位置時清掉記錄。回傳原本是不是放置的。 */
    public static boolean remove(ServerLevel level, BlockPos pos) {
        LevelChunk chunk = level.getChunkAt(pos);
        if (!chunk.hasData(ModAttachments.PLACED_ORES) || !chunk.getData(ModAttachments.PLACED_ORES).at.remove(pos.asLong())) return false;
        chunk.setUnsaved(true);
        return true;
    }
}
