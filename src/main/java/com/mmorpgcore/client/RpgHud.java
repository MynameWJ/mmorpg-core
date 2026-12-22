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
import java.util.UUID;
import com.mmorpgcore.network.PartyPayload;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.world.entity.player.Player;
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

    /** 玩家的 skin 頭像 (含帽子層)。 */
    static void face(GuiGraphics g, UUID id, int x, int y, int size) {
        var connection = Minecraft.getInstance().getConnection();
        PlayerInfo info = connection == null ? null : connection.getPlayerInfo(id);
        PlayerFaceRenderer.draw(g, info != null ? info.getSkin() : DefaultPlayerSkin.get(id), x, y, size);
    }

    /** 隊友：頭像、等級、名字、血量。看得到的隊友用即時血量，太遠的用伺服器每秒送來的。 */
    private static void renderParty(GuiGraphics g, Minecraft mc, int x, int y) {
        for (PartyPayload.Member m : PartyPayload.current.members()) {
            if (m.id().equals(mc.player.getUUID())) continue;
            if (y + 24 > g.guiHeight() - 40) return; // 不要蓋到快捷欄
            boolean online = m.state() != PartyPayload.OFFLINE;
            Player seen = mc.level.getPlayerByUUID(m.id());
            float max = seen != null ? seen.getMaxHealth() : m.maxHealth();
            float now = !online ? 0F : seen != null ? seen.getHealth() : m.health() * m.maxHealth();
            float share = max <= 0F ? 0F : now / max;
            Theme.panel(g, x, y, W, 22, 0xB0131722, online && share <= 0.3F ? Theme.RED : Theme.BORDER);
            face(g, m.id(), x + 3, y + 3, 16);
            if (!online || now <= 0F) g.fill(x + 3, y + 3, x + 19, y + 19, 0xA0101010);
            String lv = online ? "Lv." + m.level() : "離線";
            Theme.text(g, lv, x + 22, y + 3, online ? Theme.GOLD : Theme.DIM);
            int nx = x + 25 + Theme.font().width(lv);
            Theme.text(g, Theme.fit(m.name(), x + W - 3 - nx), nx, y + 3, online ? Theme.TEXT : Theme.DIM);
            if (online) {
                String hp = now <= 0F ? "倒地" : (int) Math.ceil(now) + "/" + (int) Math.ceil(max);
                int bw = W - 29 - Theme.font().width(hp);
                Theme.bar(g, x + 22, y + 13, bw, 6, share, share <= 0.3F ? Theme.RED : share <= 0.6F ? Theme.GOLD : Theme.GREEN);
                Theme.right(g, hp, x + W - 4, y + 12, Theme.TEXT);
            }
            y += 24;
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
            String tip = "按 " + key + " 選擇" + (d.getRace().equals(RpgRules.NONE) ? "種族" : d.getPlayerClass().equals(RpgRules.NONE) ? "主職" : "副職專精");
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
        face(g, mc.player.getUUID(), x + 4, y + 4, 16);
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
            ly += 11;
        }
        renderParty(g, mc, x, ly + 2);
    }
}
