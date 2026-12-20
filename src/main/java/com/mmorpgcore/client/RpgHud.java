package com.mmorpgcore.client;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.ConfigManager;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.MaidRpgData;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.MaidService;
import com.mmorpgcore.util.RpgFormat;
import com.mmorpgcore.util.RpgRules;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;

/** 左上角常駐的等級與經驗條。可在狀態面板關閉，設定存在 config/mmorpg/client_hud.txt。 */
@EventBusSubscriber(modid = MmorpgCore.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class RpgHud {
    private RpgHud() {}

    private static final int W = 112;
    private static Boolean enabled;
    private static double shownProgress;

    @SubscribeEvent
    public static void onRegisterLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(RpgRules.id("hud"), RpgHud::render);
        event.registerAboveAll(RpgRules.id("maid"), RpgHud::renderMaid);
    }

    private static Path file() {
        return ConfigManager.dir().resolve("client_hud.txt");
    }

    static boolean enabled() {
        if (enabled == null) {
            enabled = true;
            try {
                if (Files.exists(file())) enabled = !Files.readString(file()).trim().equals("off");
            } catch (IOException e) {
                LogUtils.getLogger().warn("[MMORPG Core] 無法讀取 HUD 設定", e);
            }
        }
        return enabled;
    }

    static void toggle() {
        enabled = !enabled();
        try {
            Files.createDirectories(ConfigManager.dir());
            Files.writeString(file(), enabled ? "on" : "off");
        } catch (IOException e) {
            LogUtils.getLogger().warn("[MMORPG Core] 無法儲存 HUD 設定", e);
        }
    }

    /** 看著女僕時，在準心下方顯示等級、經驗與資質。 */
    private static void renderMaid(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled() || mc.player == null || mc.screen != null || mc.options.hideGui
                || !(mc.crosshairPickEntity instanceof LivingEntity maid)) return;
        MaidRpgData d = MaidService.data(maid);
        if (d == null || !d.hasRolls()) return;
        RpgSetting s = RpgSetting.get();
        boolean max = d.getLevel() >= s.maxLevel();
        double need = s.requiredXp(RpgRules.NONE, d.getLevel());
        int w = 150;
        int x = (g.guiWidth() - w) / 2;
        int y = g.guiHeight() / 2 + 14;
        Theme.panel(g, x, y, w, 48, 0xC0131722, Theme.BORDER);
        String lv = "Lv." + d.getLevel();
        Theme.text(g, Theme.fit(maid.getDisplayName().getString(), w - 20 - Theme.font().width(lv)), x + 6, y + 4, Theme.TEXT);
        Theme.right(g, lv, x + w - 6, y + 4, Theme.GOLD);
        Theme.bar(g, x + 6, y + 15, w - 12, 5, max ? 1.0 : d.getXp() / need, max ? Theme.GOLD : Theme.GREEN);
        String[] names = {"戰鬥", "飲食", "挖礦", "農業"}; // 順序同 XpSource
        for (RpgRules.XpSource src : RpgRules.XpSource.values()) {
            int i = src.ordinal();
            Theme.text(g, String.format(Locale.ROOT, "%s經驗 x%.2f", names[i], d.multiplier(src)),
                    x + 6 + i % 2 * 72, y + 24 + i / 2 * 11, Theme.SUB);
        }
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled() || mc.player == null || mc.options.hideGui || mc.player.isSpectator()
                || mc.getDebugOverlay().showDebugScreen() || mc.screen instanceof RpgStatusScreen) return;

        PlayerRpgData d = mc.player.getData(ModAttachments.PLAYER_DATA);
        RpgSetting s = RpgSetting.get();
        String key = KeybindHandler.OPEN_STATUS.getTranslatedKeyMessage().getString();
        int x = 4;
        int y = 4;

        if (!d.hasIdentity()) {
            String tip = "按 " + key + " 選擇種族與職業";
            Theme.panel(g, x, y, Theme.font().width(tip) + 12, 16, 0xC0131722, Theme.GOLD);
            Theme.text(g, tip, x + 6, y + 4, Theme.GOLD);
            return;
        }

        String cls = d.getPlayerClass();
        boolean max = d.getLevel() >= s.maxLevelFor(cls);
        double target = max ? 1.0 : d.getXp() / s.requiredXp(cls, d.getLevel());
        // 經驗條平滑移動；升級歸零時直接跳過去
        shownProgress = target < shownProgress ? target : shownProgress + (target - shownProgress) * 0.08;

        Theme.panel(g, x, y, W, 24, 0xB0131722, Theme.BORDER);
        Theme.icon(g, cls, x + 3, y + 3, 18);
        Theme.text(g, "Lv." + d.getLevel(), x + 24, y + 4, Theme.GOLD);
        Theme.right(g, max ? "滿級" : (int) (target * 100) + "%", x + W - 5, y + 4, Theme.TEXT);
        Theme.bar(g, x + 24, y + 15, W - 29, 5, shownProgress, max ? Theme.GOLD : Theme.GREEN);

        int ly = y + 27;
        if (d.getStatusPoints() > 0) {
            g.drawString(Theme.font(), "▲ " + d.getStatusPoints() + " 點可分配 [" + key + "]", x + 2, ly, Theme.GOLD);
            ly += 11;
        }
        int boost = d.activeBoostMultiplier();
        if (boost > 1) {
            int left = Math.max(0, d.getBoostTicks(boost) - d.ticksSinceCreated());
            g.drawString(Theme.font(), "經驗 x" + boost + "  " + RpgFormat.formatTicks(left), x + 2, ly, Theme.GREEN);
        }
    }
}
