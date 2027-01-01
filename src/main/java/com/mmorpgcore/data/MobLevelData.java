package com.mmorpgcore.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/** 掛載在有等級的生物身上的資料。initialized 防止重新載入區塊時重骰等級、疊加血量。 */
public class MobLevelData {
    /** 數值算法版本：舊版存檔裡的怪物版本較低，載入時會依新規則重新計算。 */
    public static final int REVISION = 4;

    public static final Codec<MobLevelData> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.INT.optionalFieldOf("level", 1).forGetter(MobLevelData::getLevel),
            Codec.BOOL.optionalFieldOf("initialized", false).forGetter(MobLevelData::isInitialized),
            Codec.INT.optionalFieldOf("revision", 0).forGetter(d -> d.revision),
            Codec.DOUBLE.optionalFieldOf("damage", 1.0).forGetter(MobLevelData::getDamage),
            Codec.DOUBLE.optionalFieldOf("growth", 1.0).forGetter(MobLevelData::getGrowth),
            Codec.DOUBLE.optionalFieldOf("guard", 1.0).forGetter(MobLevelData::getGuard),
            Codec.DOUBLE.optionalFieldOf("body", 0.0).forGetter(MobLevelData::getBody)
    ).apply(inst, MobLevelData::new));

    private int level = 1;
    private boolean initialized = false;
    private int revision = 0;
    private double damage = 1.0;
    private double growth = 1.0;
    private double lastHit = 1.0;
    private double guard = 1.0;
    private double body = 0.0;

    public MobLevelData() {}

    private MobLevelData(int level, boolean initialized, int revision, double damage, double growth, double guard, double body) {
        this.level = level;
        this.initialized = initialized;
        this.revision = revision;
        this.damage = damage;
        this.growth = growth;
        this.guard = guard;
        this.body = body;
    }

    public int getLevel() { return level; }
    public void setLevel(int level) { this.level = level; }
    public boolean isInitialized() { return initialized; }
    public boolean isCurrent() { return initialized && revision == REVISION; }

    public void markInitialized() {
        initialized = true;
        revision = REVISION;
    }

    /** 等級帶來的傷害成長 (不含難度倍率)。原始傷害越高的攻擊，實際吃到的成長越少，見 MobScaling.hitFactor。 */
    public double getGrowth() { return growth; }
    public void setGrowth(double growth) { this.growth = growth; }

    /** 最近一次攻擊實際用的倍率，計算護甲耐久時使用，不存檔。 */
    public double getLastHit() { return lastHit; }
    public void setLastHit(double lastHit) { this.lastHit = lastHit; }

    /** 這隻怪造成的傷害倍率上限 (原始傷害不高的攻擊會完整套用)。 */
    public double getDamage() { return damage; }
    public void setDamage(double damage) { this.damage = damage; }

    /** 血量超過遊戲上限 (1024) 的部分改用減傷補足：受到的傷害 ÷ 這個值。 */
    public double getGuard() { return guard; }
    public void setGuard(double guard) { this.guard = guard; }

    /** 體質 -1 ~ 1：正數 = 血多但傷害低，負數 = 血少但傷害高。出生時骰好就固定。 */
    public double getBody() { return body; }
    public void setBody(double body) { this.body = body; }
}
