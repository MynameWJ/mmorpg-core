package com.mmorpgcore.config;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import org.slf4j.Logger;

/**
 * 一條「屬性效果」：屬性ID、每點數值、運算方式、(選填)最大總量。
 * 屬性ID 以 "mmorpgcore:" 開頭者為「特殊效果」(傷害加成、生命偷取、經驗加成...)，不是真正的屬性。
 */
public record Effect(String attributeId, double amount, AttributeModifier.Operation op, double max) {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String VIRTUAL_PREFIX = "mmorpgcore:";

    /** 格式："屬性ID, 每點數值[, 運算方式[, 最大總量]]" */
    public static Effect parse(String text) {
        String[] p = text.split(",");
        if (p.length < 2) throw new IllegalArgumentException("格式應為 \"屬性ID, 數值, 運算方式, 最大總量(可省略)\"");
        String id = p[0].trim().toLowerCase(Locale.ROOT);
        double amount = Double.parseDouble(p[1].trim());
        AttributeModifier.Operation op = AttributeModifier.Operation.ADD_VALUE;
        if (p.length >= 3 && !p[2].trim().isEmpty()) {
            op = AttributeModifier.Operation.valueOf(p[2].trim().toUpperCase(Locale.ROOT));
        }
        double max = Double.NaN;
        if (p.length >= 4 && !p[3].trim().isEmpty()) max = Double.parseDouble(p[3].trim());
        if (Double.isNaN(amount) || Double.isInfinite(amount)) throw new IllegalArgumentException("數值無效");
        return new Effect(id, amount, op, max);
    }

    public static List<Effect> parseList(List<String> raw, String where) {
        List<Effect> list = new ArrayList<>();
        for (String r : raw) {
            if (r.isBlank()) continue;
            try {
                list.add(parse(r));
            } catch (RuntimeException e) {
                LOGGER.warn("[MMORPG Core] {} 的效果格式錯誤，已略過: \"{}\" ({})", where, r, e.getMessage());
            }
        }
        return list;
    }

    public boolean isVirtual() {
        return attributeId.startsWith(VIRTUAL_PREFIX);
    }

    public String virtualName() {
        return isVirtual() ? attributeId.substring(VIRTUAL_PREFIX.length()) : "";
    }

    /** 投入 points 點後的總量 (套用最大總量上限)。 */
    public double totalFor(double points) {
        double a = amount * points;
        if (!Double.isNaN(max)) a = Math.signum(a) * Math.min(Math.abs(a), Math.abs(max));
        return a;
    }

    public Optional<Holder<Attribute>> attribute() {
        ResourceLocation rl = ResourceLocation.tryParse(attributeId);
        if (rl == null) return Optional.empty();
        return BuiltInRegistries.ATTRIBUTE.getHolder(rl).<Holder<Attribute>>map(h -> h);
    }
}
