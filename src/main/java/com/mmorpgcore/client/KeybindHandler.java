package com.mmorpgcore.client;

import com.mmorpgcore.MmorpgCore;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import org.lwjgl.glfw.GLFW;

/** 註冊 O 鍵 (MOD bus) 並在每個客戶端 tick 偵測按下 (GAME bus)。僅在客戶端載入。 */
@EventBusSubscriber(modid = MmorpgCore.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class KeybindHandler {
    private KeybindHandler() {}

    public static final KeyMapping OPEN_STATUS = new KeyMapping(
            "key.mmorpgcore.open_status",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_O,
            "key.categories.mmorpgcore");

    @SubscribeEvent
    public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
        event.register(OPEN_STATUS);
    }

    @EventBusSubscriber(modid = MmorpgCore.MODID, value = Dist.CLIENT)
    public static final class Tick {
        private Tick() {}

        @SubscribeEvent
        public static void onClientTick(ClientTickEvent.Post event) {
            Minecraft mc = Minecraft.getInstance();
            while (OPEN_STATUS.consumeClick()) {
                if (mc.player != null && mc.screen == null) {
                    mc.setScreen(new RpgStatusScreen());
                }
            }
        }
    }
}
