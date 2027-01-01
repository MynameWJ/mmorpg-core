package com.mmorpgcore.client;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.network.OreSensePayload;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

/** 礦工的礦脈感應：把附近同種的礦框起來，隔著石頭也看得到。 */
@EventBusSubscriber(modid = MmorpgCore.MODID, value = Dist.CLIENT)
public final class OreSense {
    private OreSense() {}

    private static final Map<BlockPos, Long> ORES = new HashMap<>(); // 位置 → 亮到哪個遊戲刻

    public static void receive(OreSensePayload p) {
        if (Minecraft.getInstance().level == null) return;
        long until = Minecraft.getInstance().level.getGameTime() + p.ticks();
        for (BlockPos at : p.ores()) ORES.merge(at, until, Math::max);
    }

    public static int count() { return ORES.size(); }

    @SubscribeEvent
    public static void onRender(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS || ORES.isEmpty()) return;
        var level = Minecraft.getInstance().level;
        if (level == null) {
            ORES.clear();
            return;
        }
        long now = level.getGameTime();
        ORES.entrySet().removeIf(e -> e.getValue() <= now || level.getBlockState(e.getKey()).isAir());
        if (ORES.isEmpty()) return;
        Vec3 cam = event.getCamera().getPosition();
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = pose.last().pose();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.disableCull();
        RenderSystem.setShader(GameRenderer::getPositionColorShader);
        BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION_COLOR);
        ORES.forEach((at, until) -> {
            float a = Math.min(1F, (until - now) / 15F);
            int color = level.getBlockState(at).getMapColor(level, at).col;
            boolean dull = color == 0x707070 || color == 0x646464; // 石頭色的礦看不清楚，改用亮青色
            box(b, m, at, dull ? 0x6FE9FF : color, a);
        });
        BufferUploader.drawWithShader(b.buildOrThrow());
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.disableBlend();
        pose.popPose();
    }

    /** 十二條邊，每條是細長的方塊 (GL 線條在新顯卡上只有一個像素寬，看不清楚)。 */
    private static void box(BufferBuilder b, Matrix4f m, BlockPos p, int rgb, float a) {
        float t = 0.04F;
        for (int axis = 0; axis < 3; axis++) {
            for (int i = 0; i < 4; i++) {
                float[] lo = new float[3], hi = new float[3];
                int u = (axis + 1) % 3, v = (axis + 2) % 3;
                lo[axis] = 0F;
                hi[axis] = 1F;
                lo[u] = (i & 1) == 0 ? 0F : 1F - t;
                hi[u] = lo[u] + t;
                lo[v] = (i & 2) == 0 ? 0F : 1F - t;
                hi[v] = lo[v] + t;
                bar(b, m, p.getX() + lo[0], p.getY() + lo[1], p.getZ() + lo[2], p.getX() + hi[0], p.getY() + hi[1], p.getZ() + hi[2], rgb, a);
            }
        }
    }

    private static void bar(BufferBuilder b, Matrix4f m, float x0, float y0, float z0, float x1, float y1, float z1, int rgb, float a) {
        float[][] f = {{x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1}, {x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0},
                {x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0}, {x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1},
                {x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0}, {x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1}};
        int c = (int) (a * 230) << 24 | rgb & 0xFFFFFF;
        for (float[] q : f) for (int i = 0; i < 12; i += 3) b.addVertex(m, q[i], q[i + 1], q[i + 2]).setColor(c);
    }
}
