package com.mmorpgcore.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

/** 掛載在有等級的生物身上的資料。initialized 防止重新載入區塊時重骰等級、疊加血量。 */
public class MobLevelData {
    /** 數值算法版本：舊版存檔裡的怪物版本較低，載入時會依新規則重新計算。 */
    public static final int REVISION = 2;

    public static final Codec<MobLevelData> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.INT.optionalFieldOf("level", 1).forGetter(MobLevelData::getLevel),
            Codec.BOOL.optionalFieldOf("initialized", false).forGetter(MobLevelData::isInitialized),
            Codec.INT.optionalFieldOf("revision", 0).forGetter(d -> d.revision),
            Codec.DOUBLE.optionalFieldOf("damage", 1.0).forGetter(MobLevelData::getDamage),
            Codec.DOUBLE.optionalFieldOf("guard", 1.0).forGetter(MobLevelData::getGuard),
            Codec.DOUBLE.optionalFieldOf("body", 0.0).forGetter(MobLevelData::getBody)
    ).apply(inst, MobLevelData::new));

    private int level = 1;
    private boolean initialized = false;
    private int revision = 0;
    private double damage = 1.0;
    private double guard = 1.0;
    private double body = 0.0;

    public MobLevelData() {}

    private MobLevelData(int level, boolean initialized, int revision, double damage, double guard, double body) {
        this.level = level;
        this.initialized = initialized;
        this.revision = revision;
        this.damage = damage;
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

    /** 這隻怪造成的所有傷害 (近戰、箭、爆炸、法術) 的倍率。 */
    public double getDamage() { return damage; }
    public void setDamage(double damage) { this.damage = damage; }

    /** 血量超過遊戲上限 (1024) 的部分改用減傷補足：受到的傷害 ÷ 這個值。 */
    public double getGuard() { return guard; }
    public void setGuard(double guard) { this.guard = guard; }

    /** 體質 -1 ~ 1：正數 = 血多但傷害低，負數 = 血少但傷害高。出生時骰好就固定。 */
    public double getBody() { return body; }
    public void setBody(double body) { this.body = body; }
}
