package com.mmorpgcore.client;

import com.mmorpgcore.util.RpgRules;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** 面板與 HUD 共用的配色、圖示與繪圖小工具。 */
final class Theme {
    private Theme() {}

    static final int BG = 0xF0131722;
    static final int PANEL = 0xFF1B2130;
    static final int PANEL_HI = 0xFF262E42;
    static final int SLOT = 0xFF10141D;
    static final int BORDER = 0xFF39435A;
    static final int TEXT = 0xFFE8ECF4;
    static final int SUB = 0xFF95A1B8;
    static final int DIM = 0xFF66718A;
    static final int GOLD = 0xFFF0BE55;
    static final int GREEN = 0xFF74D391;
    static final int BLUE = 0xFF63AEFF;
    static final int RED = 0xFFF07A7A;

    static Font font() {
        return Minecraft.getInstance().font;
    }

    /** 圓角色塊 (四角各缺一個像素)。 */
    static void round(GuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x + 1, y, x + w - 1, y + 1, color);
        g.fill(x, y + 1, x + w, y + h - 1, color);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, color);
    }

    static void panel(GuiGraphics g, int x, int y, int w, int h, int fill, int border) {
        round(g, x, y, w, h, border);
        round(g, x + 1, y + 1, w - 2, h - 2, fill);
    }

    static void bar(GuiGraphics g, int x, int y, int w, int h, double progress, int color) {
        round(g, x, y, w, h, 0xFF2B3448);
        int fill = (int) Math.round((w - 2) * Math.max(0.0, Math.min(1.0, progress)));
        if (fill <= 0) return;
        g.fill(x + 1, y + 1, x + 1 + fill, y + h - 1, color);
        g.fill(x + 1, y + 1, x + 1 + fill, y + 2, 0x50FFFFFF);
    }

    private static String language() { return Minecraft.getInstance().getLanguageManager().getSelected(); }
    /** 換成玩家選的語言。畫字、量寬度之前都要經過這裡。 */
    static String tr(String s) { return com.mmorpgcore.util.Tr.to(language(), s); }
    static net.minecraft.network.chat.MutableComponent tr(net.minecraft.network.chat.Component c) { return com.mmorpgcore.util.Tr.to(language(), c); }
    static net.minecraft.network.chat.MutableComponent lit(String s) { return net.minecraft.network.chat.Component.literal(tr(s)); }
    static int width(String s) { return font().width(tr(s)); }

    static void text(GuiGraphics g, String s, int x, int y, int color) {
        s = tr(s);
        g.drawString(font(), s, x, y, color, false);
    }

    static void center(GuiGraphics g, String s, int cx, int y, int color) {
        s = tr(s);
        g.drawString(font(), s, cx - font().width(s) / 2, y, color, false);
    }

    static void right(GuiGraphics g, String s, int rx, int y, int color) {
        s = tr(s);
        g.drawString(font(), s, rx - font().width(s), y, color, false);
    }

    /** 放不下就縮小字 (最多縮到七成)，還是放不下才截斷。align：0 靠左、1 置中、2 靠右。 */
    static void slim(GuiGraphics g, String s, int x, int y, int w, int color, int align) {
        s = tr(s);
        int full = font().width(s);
        float k = full <= w || full == 0 ? 1F : Math.max(0.7F, (float) w / full);
        if (k < 1F) s = fit(s, (int) Math.ceil(w / k));
        float left = align == 0 ? x : x - font().width(s) * k / (align == 1 ? 2F : 1F);
        if (k == 1F) { g.drawString(font(), s, (int) left, y, color, false); return; }
        g.pose().pushPose();
        g.pose().translate(left, y + 4 * (1 - k), 0);
        g.pose().scale(k, k, 1F);
        g.drawString(font(), s, 0, 0, color, false);
        g.pose().popPose();
    }
    /** 現在是不是中文介面 (設定檔的註解只有中文)。 */
    static boolean chinese() { return language().startsWith("zh") || language().equals("lzh"); }

    /** 太長就截斷並加上「…」。 */
    static String fit(String s, int w) {
        s = tr(s);
        return font().width(s) <= w ? s : font().plainSubstrByWidth(s, w - font().width("…")) + "…";
    }

    /** 圖示檔名 (textures/gui/icon/*.png)。設定檔自訂的屬性沒有專屬圖示，使用星星。 */
    private static String iconFile(String id) {
        return switch (id) {
            case RpgRules.HUMAN -> "human";
            case RpgRules.ELF -> "elf";
            case RpgRules.DWARF -> "dwarf";
            case RpgRules.DEMON -> "demon";
            case RpgRules.ORC -> "orc";
            case RpgRules.ANGEL -> "angel";
            case RpgRules.WARRIOR, RpgRules.MELEE -> "warrior";
            case RpgRules.MAGE, RpgRules.MAGIC -> "mage";
            case RpgRules.ARCHER, RpgRules.RANGED -> "archer";
            case RpgRules.GUNNER -> "gunner";
            case RpgRules.ASSASSIN -> "assassin";
            case RpgRules.GUARDIAN -> "guardian";
            case RpgRules.PRIEST -> "priest";
            case RpgRules.FISHER -> "fisher";
            case RpgRules.CHEF -> "chef";
            case RpgRules.MINER -> "miner";
            case RpgRules.FARMER -> "farmer";
            case RpgRules.CRAFT_LIFE -> "life";
            case "STR" -> "str";
            case RpgRules.INT -> "int";
            case RpgRules.DEX -> "dex";
            case "AGI" -> "agi";
            case "VIT" -> "vit";
            default -> "talent";
        };
    }

    private static final Map<String, ResourceLocation> ICONS = new HashMap<>();

    /** 把圖示縮放成 size x size 繪製。 */
    static void icon(GuiGraphics g, String id, int x, int y, int size) {
        ResourceLocation tex = ICONS.computeIfAbsent(id, k -> RpgRules.id("textures/gui/icon/" + iconFile(k) + ".png"));
        RenderSystem.enableBlend();
        g.blit(tex, x, y, size, size, 0F, 0F, 96, 96, 96, 96);
        RenderSystem.disableBlend();
    }

    /** 每個種族、主職、副職的代表色。 */
    static int accent(String id) {
        return switch (id) {
            case RpgRules.HUMAN -> 0xFFF0A860;
            case RpgRules.ELF -> 0xFF8FDC6A;
            case RpgRules.DWARF -> 0xFFE8904A;
            case RpgRules.DEMON -> 0xFFF25C6A;
            case RpgRules.ORC -> 0xFF9CC04E;
            case RpgRules.ANGEL -> 0xFFFFE28A;
            case RpgRules.WARRIOR, RpgRules.MELEE, "STR" -> 0xFFF07A6A;
            case RpgRules.ASSASSIN -> 0xFFC08CFF;
            case RpgRules.GUARDIAN -> 0xFFF0C050;
            case RpgRules.ARCHER, RpgRules.RANGED, RpgRules.DEX -> 0xFF86D86E;
            case RpgRules.MAGE, RpgRules.MAGIC, RpgRules.INT -> 0xFF9A90FF;
            case RpgRules.GUNNER, "AGI" -> 0xFF62C8E8;
            case RpgRules.PRIEST -> 0xFFFFE9A8;
            case "VIT" -> 0xFFFF8FAE;
            case RpgRules.CHEF -> 0xFFFFB060;
            case RpgRules.MINER -> 0xFF70BEF0;
            case RpgRules.FARMER -> 0xFFDCC85A;
            case RpgRules.FISHER -> 0xFF5CD0C8;
            default -> GOLD;
        };
    }

    private static final int ART_W = 256, ART_H = 256;
    private static final Map<String, ResourceLocation> ART = new HashMap<>();

    /** 立繪：填滿整個區域，多出來的上下或左右裁掉 (直向優先保留上半身)。 */
    static void portrait(GuiGraphics g, String id, int x, int y, int w, int h) {
        ResourceLocation tex = ART.computeIfAbsent(id, k -> RpgRules.id("textures/gui/art/" + iconFile(k) + ".png"));
        double zoom = Math.max((double) w / ART_W, (double) h / ART_H);
        int uw = (int) Math.min(ART_W, Math.round(w / zoom)), vh = (int) Math.min(ART_H, Math.round(h / zoom));
        g.blit(tex, x, y, w, h, (ART_W - uw) / 2F, (ART_H - vh) / 4F, uw, vh, ART_W, ART_H);
    }

    /** 把大圖最上面一排的背景色往上延伸。 */
    static void artTop(GuiGraphics g, String id, int x, int y, int w, int h) {
        if (h <= 0) return;
        ResourceLocation tex = ART.computeIfAbsent(id, k -> RpgRules.id("textures/gui/art/" + iconFile(k) + ".png"));
        g.blit(tex, x, y, w, h, 0F, 0F, ART_W, 1, ART_W, ART_H);
    }

    static void item(GuiGraphics g, ItemStack stack, int x, int y, float scale) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.renderFakeItem(stack, 0, 0);
        g.pose().popPose();
    }
}
