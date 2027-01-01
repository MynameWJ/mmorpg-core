package com.mmorpgcore.client;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.util.RpgRules;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/** 血量超過 10 顆心時改成一排：造型和原版一樣，每多一層換一個顏色 (紅橙黃綠藍靛紫)，左邊寫數字。10 顆心以內維持原版。 */
@EventBusSubscriber(modid = MmorpgCore.MODID, value = Dist.CLIENT)
final class HeartBar {
    private HeartBar() {}

    private static final ResourceLocation HEART = RpgRules.id("textures/gui/heart.png"); // 橙黃綠藍靛紫，上排整顆、下排半顆；紅色用原版的圖
    private static final ResourceLocation CONTAINER = ResourceLocation.withDefaultNamespace("hud/heart/container");
    private static final ResourceLocation BLINK = ResourceLocation.withDefaultNamespace("hud/heart/container_blinking");
    /** 數字的顏色：每 20 滴血換一色，紫色之後再從紅色開始。 */
    private static final int[] COLORS = {0xFF4040, 0xFF9A3A, 0xFFE03A, 0x5FE04A, 0x4CC2FF, 0x7F8BFF, 0xC070FF};
    private static final int GOLD = 0xFFD54A;

    private static int color(int layer) { return COLORS[layer % COLORS.length]; }

    @SubscribeEvent
    static void onLayer(RenderGuiLayerEvent.Pre event) {
        if (!event.getName().equals(VanillaGuiLayers.PLAYER_HEALTH) || event.isCanceled()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.gameMode == null || !mc.gameMode.canHurtPlayer() || !(mc.getCameraEntity() instanceof Player p)) return;
        if (p.getMaxHealth() + p.getAbsorptionAmount() <= 20F) return;
        event.setCanceled(true);
        GuiGraphics g = event.getGuiGraphics();
        draw(g, p, g.guiWidth() / 2 - 91, g.guiHeight() - mc.gui.leftHeight);
        mc.gui.leftHeight += 10; // 護甲接在上面
    }

    private static void draw(GuiGraphics g, Player p, int x, int y) {
        int hp = Mth.ceil(p.getHealth()), max = Mth.ceil(p.getMaxHealth()), extra = Mth.ceil(p.getAbsorptionAmount());
        int layer = Math.max(0, (hp - 1) / 20), top = hp - layer * 20; // 最上面那層還有幾滴
        String state = p.hasEffect(MobEffects.POISON) ? "poisoned_" : p.hasEffect(MobEffects.WITHER) ? "withered_" : p.isFullyFrozen() ? "frozen_" : "";
        ResourceLocation box = p.hurtTime > 0 && p.hurtTime / 3 % 2 == 1 ? BLINK : CONTAINER;
        for (int i = 0; i < 10; i++) {
            int hx = x + i * 8;
            if (i * 2 < max) g.blitSprite(box, hx, y, 9, 9);
            if (layer > 0) heart(g, hx, y, false, state, layer - 1);
            if (i * 2 + 1 < top) heart(g, hx, y, false, state, layer);
            else if (i * 2 + 1 == top) heart(g, hx, y, true, state, layer);
        }
        String text = hp + "/" + max;
        int tx = x - 3 - Theme.width(text);
        g.drawString(Theme.font(), Theme.tr(text), tx, y + 1, state.isEmpty() ? 0xFF000000 | color(layer) : 0xFFFFFFFF);
        if (extra > 0) { // 黃心寫成數字，不另外佔一排
            String plus = "+" + extra;
            g.drawString(Theme.font(), Theme.tr(plus), tx - 3 - Theme.width(plus), y + 1, 0xFF000000 | GOLD);
        }
    }

    /** 中毒、凋零、冰凍時沿用原版的顏色。 */
    private static void heart(GuiGraphics g, int x, int y, boolean half, String state, int layer) {
        int color = layer % COLORS.length;
        if (color == 0 || !state.isEmpty()) g.blitSprite(ResourceLocation.withDefaultNamespace("hud/heart/" + state + (half ? "half" : "full")), x, y, 9, 9);
        else g.blit(HEART, x, y, (color - 1) * 9, half ? 9 : 0, 9, 9, 54, 18);
    }
}
