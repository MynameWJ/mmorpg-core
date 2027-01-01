package com.mmorpgcore.data;

import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.util.RpgRules.XpSource;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.util.RandomSource;

/** 掛載在每隻女僕身上的等級資料。隨女僕一起存檔，收進膠片或魂符後也會保留。 */
public class MaidRpgData {
    public static final Codec<MaidRpgData> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.INT.optionalFieldOf("level", 1).forGetter(MaidRpgData::getLevel),
            Codec.DOUBLE.optionalFieldOf("xp", 0.0D).forGetter(MaidRpgData::getXp),
            Codec.DOUBLE.listOf().optionalFieldOf("rolls", List.of()).forGetter(d -> d.rolls),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("eat_counts", Map.of()).forGetter(d -> d.eatCounts)
    ).apply(inst, MaidRpgData::new));

    private int level = 1;
    private double xp;
    /** 每種經驗來源各一個 0~1 的骰值；實際倍率依設定檔的上下限換算，所以改設定不用重骰。 */
    private final List<Double> rolls = new ArrayList<>();
    private final Map<String, Integer> eatCounts = new HashMap<>();

    public MaidRpgData() {}

    public MaidRpgData(int level, double xp, List<Double> rolls, Map<String, Integer> eatCounts) {
        this.level = Math.max(1, level);
        this.xp = Math.max(0.0D, xp);
        this.rolls.addAll(rolls);
        this.eatCounts.putAll(eatCounts);
    }

    public int getLevel() { return level; }
    public void setLevel(int level) { this.level = Math.max(1, level); }

    public double getXp() { return xp; }
    public void setXp(double xp) { this.xp = Math.max(0.0D, xp); }

    public boolean hasRolls() { return rolls.size() >= XpSource.values().length; }

    public void roll(RandomSource random) {
        rolls.clear();
        for (int i = 0; i < XpSource.values().length; i++) rolls.add(random.nextDouble());
    }

    /** 這隻女僕在該來源的經驗倍率。 */
    public double multiplier(XpSource source) {
        double t = hasRolls() ? rolls.get(source.ordinal()) : 0.5D;
        return RpgSetting.get().maidXpMultiplier(t);
    }

    public int getEatCount(String foodId) { return eatCounts.getOrDefault(foodId, 0); }
    public void markEaten(String foodId) { eatCounts.merge(foodId, 1, Integer::sum); }

    /** 給客戶端顯示用的快照 (不含吃過的食物)。 */
    public MaidRpgData snapshot() { return new MaidRpgData(level, xp, List.copyOf(rolls), Map.of()); }
}
