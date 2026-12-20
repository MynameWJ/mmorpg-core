package com.mmorpgcore.util;

import java.util.Locale;

public final class RpgFormat {
    private RpgFormat() {}

    /** tick → "mm:ss" 或 "h:mm:ss"。 */
    public static String formatTicks(int ticks) {
        int total = Math.max(0, ticks) / 20;
        int h = total / 3600;
        int m = (total % 3600) / 60;
        int s = total % 60;
        return h > 0
                ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
                : String.format(Locale.ROOT, "%02d:%02d", m, s);
    }
}
