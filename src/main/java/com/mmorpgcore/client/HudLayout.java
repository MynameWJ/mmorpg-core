package com.mmorpgcore.client;

import com.mmorpgcore.config.ConfigManager;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import net.minecraft.util.Mth;

/** 畫面上個人與組隊顯示的位置和大小。存在 config/mmorpg/client_hud.txt，第一行是顯示開關 (舊版只有這一行)。 */
final class HudLayout {
    private HudLayout() {}

    /**
     * 一塊顯示的位置：x、y = 剩餘空間的比例 (0 = 貼左 / 上，1 = 貼右 / 下)，換視窗大小或介面尺寸時不會跑出畫面。
     * x < 0 = 沒有調整過，用原本的位置。
     */
    record Place(double x, double y, float scale) {
        static final Place AUTO = new Place(-1, -1, 1F);

        Place {
            scale = Float.isFinite(scale) ? Mth.clamp(scale, MIN, MAX) : 1F;
            if (!(x >= 0 && y >= 0)) { x = -1; y = -1; }
            x = Math.min(1, x);
            y = Math.min(1, y);
        }

        boolean auto() { return x < 0; }
    }

    static final float MIN = 0.5F, MAX = 2.5F;
    static boolean enabled = true;
    static Place self = Place.AUTO, party = Place.AUTO;
    private static boolean loaded;

    private static Path file() { return ConfigManager.dir().resolve("client_hud.txt"); }

    static void load() {
        if (loaded) return;
        loaded = true;
        try {
            if (!Files.exists(file())) return;
            List<String> lines = Files.readAllLines(file());
            enabled = lines.isEmpty() || !lines.get(0).trim().equals("off");
            for (String line : lines) {
                String[] w = line.trim().split("\\s+");
                if (w.length != 4) continue;
                Place p = new Place(Double.parseDouble(w[1]), Double.parseDouble(w[2]), Float.parseFloat(w[3]));
                if (w[0].equals("self")) self = p;
                else if (w[0].equals("party")) party = p;
            }
        } catch (IOException | NumberFormatException e) {
            LogUtils.getLogger().warn("[MMORPG Core] 無法讀取 HUD 設定", e);
        }
    }

    static void save() {
        try {
            Files.createDirectories(ConfigManager.dir());
            Files.writeString(file(), (enabled ? "on" : "off") + "\n" + line("self", self) + line("party", party));
        } catch (IOException e) {
            LogUtils.getLogger().warn("[MMORPG Core] 無法儲存 HUD 設定", e);
        }
    }

    private static String line(String name, Place p) { return String.format(Locale.ROOT, "%s %.5f %.5f %.3f%n", name, p.x(), p.y(), p.scale()); }

    /** 自動測試用：模擬重開遊戲。 */
    static void reload() {
        loaded = false;
        self = party = Place.AUTO;
        load();
    }
}
