package org.haruyq.createmediasystems.amp.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.Direction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import org.haruyq.createmediasystems.amp.AmpBlockEntity;
import org.haruyq.createmediasystems.amp.AmpFeature;
import org.haruyq.createmediasystems.amp.AmpSpec;

/** Registers client renderers and standalone OBJ models for amplifiers, cabinets, and high-detail control hardware. */
public final class AmpClient {
    private AmpClient() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
                event.registerBlockEntityRenderer(AmpFeature.AMP_ENTITY.get(), ctx -> new AmpRenderer()));

        modBus.addListener((ModelEvent.RegisterAdditional event) ->
                AmpMeshRenderer.ALL_PARTS.forEach(event::register));
    }

    private static final class AmpRenderer implements BlockEntityRenderer<AmpBlockEntity> {
        @Override
        public void render(AmpBlockEntity amp, float partialTick, PoseStack pose, MultiBufferSource buffers,
                           int light, int overlay) {
            if (amp.getLevel() == null) return;
            AmpSpec spec = amp.spec();
            if (spec == null) return;
            Direction facing = amp.facing();
            int frontLight = LevelRenderer.getLightColor(amp.getLevel(), amp.getBlockPos().relative(facing));

            pose.pushPose();
            pose.translate(0.5, 0, 0.5);
            pose.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
            pose.translate(-0.5, 0, -0.5);
            AmpMeshRenderer.drawAmp(pose, buffers, spec, amp.ampState(), false, frontLight, overlay);
            pose.popPose();
        }
    }
}
