package com.mmorpgcore.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/** 掛載在敵對生物身上的等級資料。initialized 防止重新載入區塊時重骰等級、疊加血量。 */
public class MobLevelData {

    public static final Codec<MobLevelData> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.INT.optionalFieldOf("level", 1).forGetter(MobLevelData::getLevel),
            Codec.BOOL.optionalFieldOf("initialized", false).forGetter(MobLevelData::isInitialized)
    ).apply(inst, MobLevelData::new));

    private int level = 1;
    private boolean initialized = false;

    public MobLevelData() {}

    public MobLevelData(int level, boolean initialized) {
        this.level = level;
        this.initialized = initialized;
    }

    public int getLevel() { return level; }
    public void setLevel(int level) { this.level = level; }
    public boolean isInitialized() { return initialized; }
    public void setInitialized(boolean initialized) { this.initialized = initialized; }
}
