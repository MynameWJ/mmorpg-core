package com.mmorpgcore.client;

import com.mmorpgcore.MmorpgCore;
import com.mmorpgcore.entity.ModEntities;
import com.mmorpgcore.entity.TrainingDummy;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.HumanoidModel;
import com.mojang.math.Axis;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** 稻草人姿勢 (雙手平舉)，頭上兩行：等級名稱與傷害。 */
@EventBusSubscriber(modid = MmorpgCore.MODID, bus = EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
final class DummyRenderer extends HumanoidMobRenderer<TrainingDummy, DummyRenderer.Model> {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(MmorpgCore.MODID, "textures/entity/training_dummy.png");

    private static final ModelLayerLocation LAYER = new ModelLayerLocation(ResourceLocation.fromNamespaceAndPath(MmorpgCore.MODID, "training_dummy"), "main");
    private static final boolean NEAT = net.neoforged.fml.ModList.get().isLoaded("neat");

    @SubscribeEvent
    static void register(EntityRenderersEvent.RegisterRenderers event) { event.registerEntityRenderer(ModEntities.TRAINING_DUMMY.get(), DummyRenderer::new); }

    @SubscribeEvent
    static void layers(EntityRenderersEvent.RegisterLayerDefinitions event) { event.registerLayerDefinition(LAYER, Model::create); }

    static final class Model extends HumanoidModel<TrainingDummy> {
        private final ModelPart straw;

        Model(ModelPart root) {
            super(root);
            straw = head.getChild("straw_hat");
        }

        /** 人形加上草帽與圍巾，貼圖 64x128。 */
        static LayerDefinition create() {
            MeshDefinition mesh = HumanoidModel.createMesh(CubeDeformation.NONE, 0);
            PartDefinition root = mesh.getRoot();
            root.getChild("head").addOrReplaceChild("straw_hat", CubeListBuilder.create()
                    .texOffs(0, 32).addBox(-7, -8, -7, 14, 1, 14)
                    .texOffs(0, 48).addBox(-4.5F, -12, -4.5F, 9, 4, 9), PartPose.rotation(-0.1F, 0, 0.07F));
            root.getChild("body").addOrReplaceChild("scarf", CubeListBuilder.create()
                    .texOffs(0, 64).addBox(-4.5F, -0.6F, -3, 9, 2, 6)
                    .texOffs(32, 64).addBox(1.5F, 1.2F, -2.7F, 2, 6, 1), PartPose.ZERO);
            return LayerDefinition.create(mesh, 64, 128);
        }

        @Override
        public void setupAnim(TrainingDummy e, float limb, float amount, float age, float yaw, float pitch) {
            super.setupAnim(e, 0, 0, 0, 0, 0);
            rightArm.setRotation(0, 0, 1.45F);
            leftArm.setRotation(0, 0, -1.45F);
            hat.visible = false;
            straw.visible = e.getItemBySlot(EquipmentSlot.HEAD).isEmpty(); // 戴頭盔時收起草帽
        }
    }

    DummyRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new Model(ctx.bakeLayer(LAYER)), 0.4F);
        addLayer(new HumanoidArmorLayer<>(this, new HumanoidModel<>(ctx.bakeLayer(ModelLayers.ZOMBIE_INNER_ARMOR)),
                new HumanoidModel<>(ctx.bakeLayer(ModelLayers.ZOMBIE_OUTER_ARMOR)), ctx.getModelManager()));
    }

    @Override
    public ResourceLocation getTextureLocation(TrainingDummy e) { return TEXTURE; }

    @Override
    protected void setupRotations(TrainingDummy e, PoseStack pose, float bob, float yaw, float partial, float scale) {
        super.setupRotations(e, pose, bob, yaw, partial, scale);
        pose.mulPose(Axis.XP.rotationDegrees(e.wobble(partial)));
    }

    /** 傷害自己畫一行：Neat 等血條模組會把原版名牌整個換掉。 */
    @Override
    public void render(TrainingDummy e, float yaw, float partial, PoseStack pose, MultiBufferSource buffer, int light) {
        super.render(e, yaw, partial, pose, buffer, light);
        double far = entityRenderDispatcher.distanceToSqr(e);
        if (e.info().isEmpty() || far > 1024 || far < 20) return; // 貼很近時會超出畫面，看物品欄上方那行就好
        pose.pushPose();
        pose.translate(0, NEAT ? 0.52 : 0.27, 0);
        renderNameTag(e, Component.literal("§e" + e.info()), pose, buffer, light, partial);
        pose.popPose();
    }
}
