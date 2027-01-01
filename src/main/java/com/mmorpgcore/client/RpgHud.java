package com.mmorpgcore.client;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.config.RpgSetting;
import com.mmorpgcore.data.MaidRpgData;
import com.mmorpgcore.data.ModAttachments;
import com.mmorpgcore.data.PlayerRpgData;
import com.mmorpgcore.logic.MaidService;
import com.mmorpgcore.util.RpgFormat;
import com.mmorpgcore.util.RpgRules;
import java.util.List;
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

/** 左上角常駐的等級與經驗條。可在狀態面板關閉，位置與大小用 HudEditScreen 調整。 */
@EventBusSubscriber(modid = MmorpgCore.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class RpgHud {
    private RpgHud() {}

    private static final int W = 132;
    private static double shownProgress;

    @SubscribeEvent
    public static void onRegisterLayers(RegisterGuiLayersEvent event) {
        event.registerAboveAll(RpgRules.id("hud"), RpgHud::render);
        event.registerAboveAll(RpgRules.id("maid"), RpgHud::renderMaid);
    }

    static boolean enabled() {
        HudLayout.load();
        return HudLayout.enabled;
    }

    static void toggle() {
        HudLayout.enabled = !enabled();
        HudLayout.save();
    }

    // ------------------------------------------------------------------ 位置與大小 (HudEditScreen 可以調整)
    static final int WIDTH = W, ROW = 24, SELF_H = 46, SAMPLE = 3;

    /** 調整畫面時方框的高度：個人含點數與經驗加倍兩行，組隊以三位隊友為準。 */
    static int height(int part) { return part == 0 ? SELF_H : ROW * SAMPLE - 2; }

    /** 方框的左上角與寬高。沒調整過：個人在左上角，組隊接在個人下面。 */
    static double[] box(HudLayout.Place p, int part, int sw, int sh, double[] self) {
        double bw = W * p.scale(), bh = height(part) * p.scale();
        if (p.auto()) return new double[] {4, part == 0 ? 4 : self[1] + self[3] + 5, bw, bh};
        return new double[] {Math.max(0, sw - bw) * p.x(), Math.max(0, sh - bh) * p.y(), bw, bh};
    }

    static void sampleSelf(GuiGraphics g) {
        Minecraft mc = Minecraft.getInstance();
        PlayerRpgData d = mc.player.getData(ModAttachments.PLAYER_DATA);
        drawSelf(g, mc, d, RpgSetting.get(), Math.max(1, d.getStatusPoints()), Math.max(2, d.activeBoostMultiplier()));
    }

    /** 沒有隊伍時也看得到組隊會顯示在哪裡。 */
    static void sampleParty(GuiGraphics g) {
        String[] cls = {RpgRules.WARRIOR, RpgRules.PRIEST, RpgRules.GUARDIAN};
        float[] hp = {1F, 0.55F, 0.25F};
        for (int i = 0; i < SAMPLE; i++) member(g, Minecraft.getInstance(), new PartyPayload.Member(new UUID(0, i), "隊友" + (i + 1), cls[i], 20, hp[i], 40, 0, 0, PartyPayload.NEAR), 0, i * ROW);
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
        Theme.text(g, Theme.fit(maid.getDisplayName().getString(), w - 20 - Theme.width(lv)), x + 6, y + 4, Theme.TEXT);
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

    /** 隊友：頭像、等級、名字、血量。位置偏下時往上排，隊友少也會貼著原本的底邊。 */
    private static void renderParty(GuiGraphics g, Minecraft mc, int belowSelf) {
        List<PartyPayload.Member> list = PartyPayload.current.members().stream().filter(m -> !m.id().equals(mc.player.getUUID())).toList();
        if (list.isEmpty()) return;
        HudLayout.Place p = HudLayout.party;
        double x = 4, y = belowSelf, room = g.guiHeight() - 40 - belowSelf; // 沒調整過：接在個人下面，不要蓋到快捷欄
        int shown = Math.min(list.size(), Math.max(0, (int) (room / ROW)));
        if (!p.auto()) {
            double[] b = box(p, 1, g.guiWidth(), g.guiHeight(), null);
            shown = Math.min(list.size(), Math.max(1, (int) ((g.guiHeight() / p.scale() + 2) / ROW)));
            double real = (shown * ROW - 2) * p.scale();
            x = b[0];
            y = Math.max(0, Math.min(p.y() > 0.5 ? b[1] + b[3] - real : b[1], g.guiHeight() - real));
        }
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(p.scale(), p.scale(), 1);
        for (int i = 0; i < shown; i++) member(g, mc, list.get(i), 0, i * ROW);
        g.pose().popPose();
    }

    /** 一位隊友。看得到的隊友用即時血量，太遠的用伺服器每秒送來的。 */
    private static void member(GuiGraphics g, Minecraft mc, PartyPayload.Member m, int x, int y) {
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
        int nx = x + 25 + Theme.width(lv);
        String job = online && !m.cls().equals(RpgRules.NONE) ? RpgSetting.get().className(m.cls()) : "";
        int jw = job.isEmpty() ? 0 : Theme.width(job) + 3;
        if (jw > 0) Theme.right(g, job, x + W - 4, y + 3, Theme.BLUE);
        Theme.text(g, Theme.fit(m.name(), x + W - 4 - jw - nx), nx, y + 3, online ? Theme.TEXT : Theme.DIM);
        if (online) {
            String hp = now <= 0F ? "倒地" : (int) Math.ceil(now) + "/" + (int) Math.ceil(max);
            int bw = W - 29 - Theme.width(hp);
            Theme.bar(g, x + 22, y + 13, bw, 6, share, share <= 0.3F ? Theme.RED : share <= 0.6F ? Theme.GOLD : Theme.GREEN);
            Theme.right(g, hp, x + W - 4, y + 12, Theme.TEXT);
        }
    }

    private static void render(GuiGraphics g, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (!enabled() || mc.player == null || mc.options.hideGui || mc.player.isSpectator()
                || mc.getDebugOverlay().showDebugScreen() || mc.screen instanceof RpgStatusScreen || mc.screen instanceof HudEditScreen) return;

        PlayerRpgData d = mc.player.getData(ModAttachments.PLAYER_DATA);
        RpgSetting s = RpgSetting.get();
        String key = KeybindHandler.OPEN_STATUS.getTranslatedKeyMessage().getString();
        HudLayout.Place place = HudLayout.self;
        double[] at = box(place, 0, g.guiWidth(), g.guiHeight(), null);
        g.pose().pushPose();
        g.pose().translate(at[0], at[1], 0);
        g.pose().scale(place.scale(), place.scale(), 1);
        int used = 0;
        if (!d.hasIdentity()) {
            String tip = "按 " + key + " 選擇" + (d.getRace().equals(RpgRules.NONE) ? "種族" : d.getPlayerClass().equals(RpgRules.NONE) ? "主職" : "副職專精");
            Theme.panel(g, 0, 0, Theme.width(tip) + 12, 16, 0xC0131722, Theme.GOLD);
            Theme.text(g, tip, 6, 4, Theme.GOLD);
        } else used = drawSelf(g, mc, d, s, d.getStatusPoints(), d.activeBoostMultiplier());
        g.pose().popPose();
        if (d.hasIdentity()) renderParty(g, mc, (int) Math.ceil(at[1] + used * place.scale()) + 2);
    }

    /** 自己的等級、經驗、可分配點數與經驗加倍，從 (0,0) 開始畫。回傳用掉的高度。 */
    private static int drawSelf(GuiGraphics g, Minecraft mc, PlayerRpgData d, RpgSetting s, int points, int boost) {
        String key = KeybindHandler.OPEN_STATUS.getTranslatedKeyMessage().getString();
        int x = 0, y = 0;

        String cls = d.getPlayerClass();
        boolean max = d.getLevel() >= s.maxLevelFor(cls);
        double target = max ? 1.0 : d.getXp() / s.requiredXp(cls, d.getLevel());
        // 經驗條平滑移動；升級歸零時直接跳過去
        shownProgress = target < shownProgress ? target : shownProgress + (target - shownProgress) * 0.08;

        Theme.panel(g, x, y, W, 24, 0xB0131722, Theme.BORDER);
        face(g, mc.player.getUUID(), x + 4, y + 4, 16);
        String own = "Lv." + d.getLevel();
        Theme.text(g, own, x + 24, y + 4, Theme.GOLD);
        Theme.text(g, s.className(cls), x + 28 + Theme.width(own), y + 4, Theme.BLUE);
        Theme.right(g, max ? "滿級" : (int) (target * 100) + "%", x + W - 5, y + 4, Theme.TEXT);
        Theme.bar(g, x + 24, y + 15, W - 29, 5, shownProgress, max ? Theme.GOLD : Theme.GREEN);

        int ly = y + 27;
        if (points > 0) {
            g.drawString(Theme.font(), Theme.tr("▲ " + points + " 點可分配 [" + key + "]"), x + 2, ly, Theme.GOLD);
            ly += 11;
        }
        if (boost > 1) {
            int left = Math.max(0, d.getBoostTicks(boost) - d.ticksSinceCreated());
            g.drawString(Theme.font(), Theme.tr("經驗 x" + boost + "  " + RpgFormat.formatTicks(left)), x + 2, ly, Theme.GREEN);
            ly += 11;
        }
        return ly;
    }
}
