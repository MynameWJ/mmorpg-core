package com.mmorpgcore.util;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.Effect;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;

/**
 * 依設定檔 (setting.toml) 的「種族效果 + 屬性點效果」重新計算並套用 AttributeModifier。
 * 策略：先清除本模組以 "race/" 或 "stat/" 開頭的所有 modifier，再依最新資料全部重算 (冪等、不會疊加)。
 * 呼叫時機：登入、重生、切換維度、配點、選擇種族、重製道具、/mmorpg 指令。
 */
public final class AttributeUpdater {
    private AttributeUpdater() {}

    public static void reapply(Player player) {
        PlayerRpgData data = player.getData(ModAttachments.PLAYER_DATA);
        RpgSetting setting = RpgSetting.get();
        float hpBefore = player.getHealth();

        clearOwnModifiers(player);

        // 種族：效果數值直接套用 (不乘點數)
        RpgSetting.RaceDef race = setting.race(data.getRace());
        if (race != null) {
            List<Effect> effects = race.effects();
            for (int i = 0; i < effects.size(); i++) {
                apply(player, effects.get(i), 1.0, "race/" + i);
            }
        }

        // 職業特色：同樣直接套用
        List<Effect> classEffects = setting.classEffects(data);
        for (int i = 0; i < classEffects.size(); i++) {
            apply(player, classEffects.get(i), 1.0, "class/" + i);
        }

        // 副職：四個都能練，各自依等級生效
        for (String job : RpgRules.JOBS) {
            List<Effect> jobEffects = setting.jobEffects(data, job);
            for (int i = 0; i < jobEffects.size(); i++) {
                apply(player, jobEffects.get(i), 1.0, "job/" + sanitize(job) + "/" + i);
            }
        }

        // 等級：每升一級自動獲得
        List<Effect> levelEffects = setting.levelEffects();
        for (int i = 0; i < levelEffects.size(); i++) {
            apply(player, levelEffects.get(i), Math.max(0, data.getLevel() - 1), "stat/_level/" + i);
        }

        // 屬性點：效果數值 x 投入的點數
        for (RpgSetting.StatDef stat : setting.stats()) {
            int points = setting.statPoints(data, stat.id());
            if (points <= 0) continue;
            String statPath = sanitize(stat.id());
            List<Effect> effects = stat.effects();
            for (int i = 0; i < effects.size(); i++) {
                apply(player, effects.get(i), setting.grown(data, stat.id(), points), "stat/" + statPath + "/" + i);
            }
        }

        // 移除/新增最大生命 modifier 會觸發原版的血量夾制，這裡還原玩家原本血量 (不超過新上限)
        player.setHealth(Math.min(hpBefore, player.getMaxHealth()));
    }

    /** 特殊效果 (mmorpgcore: 開頭) 不是屬性，由傷害 / 經驗事件讀取，這裡略過。 */
    private static void apply(LivingEntity entity, Effect effect, double points, String path) {
        if (effect.isVirtual()) return;
        double amount = effect.totalFor(points);
        if (amount == 0.0D) return;
        Optional<Holder<Attribute>> holder = effect.attribute();
        if (holder.isEmpty()) return; // 沒安裝對應模組 → 自動略過
        AttributeInstance instance = entity.getAttribute(holder.get());
        if (instance == null) return;
        instance.addOrReplacePermanentModifier(new AttributeModifier(RpgRules.id(path), amount, effect.op()));
    }

    static String sanitize(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
    }

    /** 清除本模組 race/、class/ 與 stat/ 開頭的所有 modifier (含第三方模組屬性)。 */
    private static void clearOwnModifiers(LivingEntity entity) {
        for (Holder.Reference<Attribute> holder : BuiltInRegistries.ATTRIBUTE.holders().toList()) {
            AttributeInstance instance = entity.getAttribute(holder);
            if (instance == null) continue;
            for (AttributeModifier modifier : List.copyOf(instance.getModifiers())) {
                if (modifier.id().getNamespace().equals(MmorpgCore.MODID)) {
                    String path = modifier.id().getPath();
                    if (path.startsWith("race/") || path.startsWith("class/") || path.startsWith("job/") || path.startsWith("stat/")) {
                        instance.removeModifier(modifier.id());
                    }
                }
            }
        }
    }
}
