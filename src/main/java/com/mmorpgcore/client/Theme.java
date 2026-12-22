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

    static void text(GuiGraphics g, String s, int x, int y, int color) {
        g.drawString(font(), s, x, y, color, false);
    }

    static void center(GuiGraphics g, String s, int cx, int y, int color) {
        g.drawString(font(), s, cx - font().width(s) / 2, y, color, false);
    }

    static void right(GuiGraphics g, String s, int rx, int y, int color) {
        g.drawString(font(), s, rx - font().width(s), y, color, false);
    }

    /** 太長就截斷並加上「…」。 */
    static String fit(String s, int w) {
        return font().width(s) <= w ? s : font().plainSubstrByWidth(s, w - font().width("…")) + "…";
    }

    /** 圖示檔名 (textures/gui/icon/*.png)。設定檔自訂的屬性沒有專屬圖示，使用星星。 */
    private static String iconFile(String id) {
        return switch (id) {
            case RpgRules.HUMAN -> "human";
            case RpgRules.ELF -> "elf";
            case RpgRules.DWARF -> "dwarf";
            case RpgRules.DEMON -> "demon";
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

    static void item(GuiGraphics g, ItemStack stack, int x, int y, float scale) {
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        g.renderFakeItem(stack, 0, 0);
        g.pose().popPose();
    }
}
