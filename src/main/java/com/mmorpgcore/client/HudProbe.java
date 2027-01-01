package com.mmorpgcore.client;

/** 自動測試用：讀取與重設畫面顯示的位置。 */
public final class HudProbe {
    private HudProbe() {}

    public static boolean isDefault() { return HudLayout.self.auto() && HudLayout.party.auto() && HudLayout.self.scale() == 1F && HudLayout.party.scale() == 1F; }
    public static String state() { return String.format(java.util.Locale.ROOT, "%.4f %.4f %.2f / %.4f %.4f %.2f", HudLayout.self.x(), HudLayout.self.y(), HudLayout.self.scale(), HudLayout.party.x(), HudLayout.party.y(), HudLayout.party.scale()); }
    public static void reload() { HudLayout.reload(); }
    public static void reset() { HudLayout.load(); HudLayout.self = HudLayout.party = HudLayout.Place.AUTO; HudLayout.save(); }
}
