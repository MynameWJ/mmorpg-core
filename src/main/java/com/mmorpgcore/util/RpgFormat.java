package com.mmorpgcore.util;

import java.util.Locale;

public final class RpgFormat {
    private RpgFormat() {}

    /** 最多一位小數，整數不顯示 .0。 */
    public static String num(double v) {
        double r = Math.round(v * 10.0) / 10.0;
        return r == Math.rint(r) ? String.valueOf((long) r) : String.valueOf(r);
    }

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
