package com.mmorpgcore.data;

import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.util.RpgRules;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 掛載在每個 Player 身上的 RPG 資料 (Data Attachment，Codec 序列化)。 */
public class PlayerRpgData {

    /** 經驗加倍券的倍率，由高到低 (只有「最高倍率」的計時會倒數)。 */
    public static final List<Integer> BOOST_TIERS = List.of(5, 3, 2);
    /** 單一倍率最多可累積 100 小時。 */
    public static final int MAX_BOOST_TICKS = 20 * 3600 * 100;

    public static final Codec<PlayerRpgData> CODEC = RecordCodecBuilder.create(inst -> inst.group(
            Codec.INT.optionalFieldOf("level", 1).forGetter(PlayerRpgData::getLevel),
            Codec.DOUBLE.optionalFieldOf("xp", 0.0D).forGetter(PlayerRpgData::getXp),
            Codec.INT.optionalFieldOf("points", 0).forGetter(PlayerRpgData::getStatusPoints),
            Codec.STRING.optionalFieldOf("race", RpgRules.NONE).forGetter(PlayerRpgData::getRace),
            Codec.STRING.optionalFieldOf("class", RpgRules.NONE).forGetter(PlayerRpgData::getPlayerClass),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("stats", Map.of()).forGetter(d -> d.stats),
            // 舊版只存「吃過哪些食物」；新版改存次數 (eat_counts)，這裡保留舊欄位以相容舊存檔
            Codec.STRING.listOf().optionalFieldOf("eaten", List.of()).forGetter(d -> List.copyOf(d.eatCounts.keySet())),
            Codec.unboundedMap(Codec.STRING, Codec.DOUBLE).optionalFieldOf("prof", Map.of()).forGetter(d -> d.proficiencies),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("boosts", Map.of()).forGetter(d -> d.boosts),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("eat_counts", Map.of()).forGetter(d -> d.eatCounts),
            // 2.0：資料版本 (沒有這一欄 = 1.x 存檔)、副職專精、各副職累計經驗、當天吃過的料理
            Codec.INT.optionalFieldOf("version", 1).forGetter(PlayerRpgData::getVersion),
            Codec.STRING.optionalFieldOf("focus", RpgRules.NONE).forGetter(PlayerRpgData::getFocus),
            Codec.unboundedMap(Codec.STRING, Codec.DOUBLE).optionalFieldOf("life", Map.of()).forGetter(d -> d.lifeXp),
            Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("dishes_today", Map.of()).forGetter(d -> d.dishesToday),
            Codec.LONG.optionalFieldOf("dish_day", 0L).forGetter(d -> d.dishDay)
    ).apply(inst, PlayerRpgData::new));

    /** 目前的資料版本。 */
    public static final int VERSION = 2;

    private int version = VERSION;
    private String focus = RpgRules.NONE;
    private final Map<String, Double> lifeXp = new HashMap<>();
    private final Map<String, Integer> dishesToday = new HashMap<>();
    private long dishDay;
    private int level = 1;
    private double xp = 0.0D;
    private int statusPoints = 0;
    private String race = RpgRules.NONE;
    private String playerClass = RpgRules.NONE;
    private final Map<String, Integer> stats = new HashMap<>();
    /** key = 食物 ID，value = 已經吃了幾次。 */
    private final Map<String, Integer> eatCounts = new HashMap<>();
    private final Map<String, Double> proficiencies = new HashMap<>();
    /** key = 倍率 ("2"/"3"/"5")，value = 剩餘 tick。 */
    private final Map<String, Integer> boosts = new HashMap<>();

    /** 物件建立時間 (毫秒)。客戶端收到同步封包時才建立新物件，用來在面板內即時推算倒數。不序列化。 */
    private final long createdMs = System.currentTimeMillis();

    public PlayerRpgData() {}

    public PlayerRpgData(int level, double xp, int statusPoints, String race, String playerClass,
                         Map<String, Integer> stats, List<String> eaten, Map<String, Double> prof,
                         Map<String, Integer> boosts, Map<String, Integer> eatCounts,
                         int version, String focus, Map<String, Double> lifeXp, Map<String, Integer> dishesToday, long dishDay) {
        this.version = version;
        this.focus = focus;
        this.lifeXp.putAll(lifeXp);
        this.dishesToday.putAll(dishesToday);
        this.dishDay = dishDay;
        this.level = Math.max(1, level); // 上限由 RpgService 依設定檔控制，這裡不夾制 (客戶端解碼時設定可能尚未同步)
        this.xp = Math.max(0.0D, xp);
        this.statusPoints = Math.max(0, statusPoints);
        this.race = race;
        this.playerClass = playerClass;
        this.stats.putAll(stats);
        this.proficiencies.putAll(prof);
        this.boosts.putAll(boosts);
        this.eatCounts.putAll(eatCounts);
        for (String id : eaten) this.eatCounts.putIfAbsent(id, 1); // 舊存檔
    }

    // ---------------- 基本欄位 ----------------
    public int getLevel() { return level; }
    public void setLevel(int level) { this.level = Math.max(1, level); }

    public double getXp() { return xp; }
    public void setXp(double xp) { this.xp = Math.max(0.0D, xp); }

    public int getStatusPoints() { return statusPoints; }
    public void setStatusPoints(int points) { this.statusPoints = Math.max(0, points); }

    public String getRace() { return race; }
    public void setRace(String race) { this.race = race; }

    public String getPlayerClass() { return playerClass; }
    public void setPlayerClass(String playerClass) { this.playerClass = playerClass; }

    public boolean hasIdentity() {
        return !RpgRules.NONE.equals(race) && !RpgRules.NONE.equals(playerClass) && !RpgRules.NONE.equals(focus);
    }

    // ---------------- 版本與副職 ----------------
    public int getVersion() { return version; }
    public void setVersion(int version) { this.version = version; }

    public String getFocus() { return focus; }
    public void setFocus(String focus) { this.focus = focus; }

    public double getLifeXp(String job) { return lifeXp.getOrDefault(job, 0.0D); }
    public void setLifeXp(String job, double xp) { lifeXp.put(job, Math.max(0.0D, xp)); }

    /** 今天第幾次吃這道料理 (從 0 開始)，並記錄一次。換日就重算。 */
    public int countDish(String foodId, long day) {
        if (day != dishDay) {
            dishesToday.clear();
            dishDay = day;
        }
        return dishesToday.merge(foodId, 1, Integer::sum) - 1;
    }

    /** 今天已經吃過這道料理幾次。 */
    public int dishesToday(String foodId, long day) { return day == dishDay ? dishesToday.getOrDefault(foodId, 0) : 0; }

    // ---------------- 配點 ----------------
    public int getStat(String key) { return stats.getOrDefault(key, 0); }
    public void setStat(String key, int value) { stats.put(key, Math.max(0, value)); }
    public void addStat(String key, int delta) { setStat(key, getStat(key) + delta); }

    /** 已花費的點數 (包含已從設定檔移除的屬性，重製時一併退還)。 */
    public int spentPoints() {
        int sum = 0;
        for (int v : stats.values()) sum += v;
        return sum;
    }

    public void resetStats() { stats.clear(); }

    // ---------------- 美食圖鑑 ----------------
    public boolean hasEaten(String foodId) { return eatCounts.getOrDefault(foodId, 0) > 0; }
    public int getEatCount(String foodId) { return eatCounts.getOrDefault(foodId, 0); }
    /** 吃一次，回傳吃完後的總次數。 */
    public int markEaten(String foodId) { return eatCounts.merge(foodId, 1, Integer::sum); }
    public Set<String> getEatenFoods() { return Collections.unmodifiableSet(eatCounts.keySet()); }
    public void clearEatenFoods() { eatCounts.clear(); }

    // ---------------- 熟練度 (儲存累計總經驗) ----------------
    public double getProficiencyExp(String key) { return proficiencies.getOrDefault(key, 0.0D); }
    public void addProficiencyExp(String key, double amount) {
        proficiencies.merge(key, amount, Double::sum);
    }
    public int getProficiencyLevel(String key) {
        return RpgSetting.get().profLevel(getProficiencyExp(key));
    }

    // ---------------- 經驗加倍券 ----------------
    public int getBoostTicks(int multiplier) {
        return boosts.getOrDefault(String.valueOf(multiplier), 0);
    }

    public void addBoostTicks(int multiplier, int ticks) {
        boosts.merge(String.valueOf(multiplier), ticks,
                (a, b) -> (int) Math.min((long) a + b, MAX_BOOST_TICKS));
    }

    /** 目前生效的倍率：有剩餘時間的最高倍率；沒有則為 1。 */
    public int activeBoostMultiplier() {
        for (int tier : BOOST_TIERS) {
            if (getBoostTicks(tier) > 0) return tier;
        }
        return 1;
    }

    public int totalBoostTicks() {
        int sum = 0;
        for (int tier : BOOST_TIERS) sum += getBoostTicks(tier);
        return sum;
    }

    /** 每 tick 呼叫一次：只讓「最高倍率」的計時倒數，其他倍率暫停等待。回傳剛好歸零的倍率，否則 0。 */
    public int tickBoost() {
        int active = activeBoostMultiplier();
        if (active <= 1) return 0;
        String key = String.valueOf(active);
        int left = boosts.getOrDefault(key, 0) - 1;
        if (left <= 0) {
            boosts.remove(key);
            return active;
        }
        boosts.put(key, left);
        return 0;
    }

    /** 自物件建立以來經過的 tick 數 (客戶端面板用來推算倒數)。 */
    public int ticksSinceCreated() {
        long ms = Math.max(0L, System.currentTimeMillis() - createdMs);
        return (int) Math.min(Integer.MAX_VALUE, ms / 50L);
    }

    // ---------------- 其他 ----------------
    /** 發送網路封包前的快照，避免網路執行緒編碼時與主執行緒修改衝突。 */
    public PlayerRpgData copy() {
        return new PlayerRpgData(level, xp, statusPoints, race, playerClass,
                stats, List.of(), proficiencies, boosts, eatCounts, version, focus, lifeXp, dishesToday, dishDay);
    }

    /** /mmorpg reset：重置種族、主職、副職專精、配點(退還點數)與美食圖鑑；保留等級、經驗、熟練度、副職經驗與加倍券。 */
    public void resetIdentity() {
        race = RpgRules.NONE;
        playerClass = RpgRules.NONE;
        focus = RpgRules.NONE;
        resetStats();
        statusPoints = RpgSetting.get().totalPointsForLevel(level);
        eatCounts.clear();
    }
}
