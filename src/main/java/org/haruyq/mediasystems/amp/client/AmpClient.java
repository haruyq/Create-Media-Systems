package org.haruyq.mediasystems.amp.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.core.Direction;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import org.haruyq.mediasystems.amp.AmpBlockEntity;
import org.haruyq.mediasystems.amp.AmpFeature;
import org.haruyq.mediasystems.amp.AmpSpec;
import org.haruyq.mediasystems.amp.AmpState;
import org.haruyq.mediasystems.client.BlockMeshCache;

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

    static long hashAmp(AmpSpec spec, AmpState state, Direction facing, int frontLight, int overlay) {
        long h = BlockMeshCache.hashInit();
        h = BlockMeshCache.hashInt(h, spec.id.hashCode());
        h = BlockMeshCache.hashInt(h, facing.ordinal());
        h = BlockMeshCache.hashInt(h, frontLight);
        h = BlockMeshCache.hashInt(h, overlay);
        int[] values = state.values();
        h = BlockMeshCache.hashInt(h, values.length);
        for (int v : values) {
            h = BlockMeshCache.hashInt(h, v);
        }
        return h;
    }

    private static final class AmpRenderer implements BlockEntityRenderer<AmpBlockEntity> {
        @Override
        public void render(AmpBlockEntity amp, float partialTick, PoseStack pose, MultiBufferSource buffers,
                           int light, int overlay) {
            if (amp.getLevel() == null) return;
            AmpSpec spec = amp.spec();
            if (spec == null) return;
            if (spec.controls.isEmpty() && spec.powerLamp == null && spec.channelLamp == null) return;
            Direction facing = amp.facing();
            int frontLight = LevelRenderer.getLightColor(amp.getLevel(), amp.getBlockPos().relative(facing));
            AmpState state = amp.ampState();
            long h = hashAmp(spec, state, facing, frontLight, overlay);
            BlockMeshCache.render(amp, pose, buffers, h, (p, b) -> {
                p.pushPose();
                p.translate(0.5, 0, 0.5);
                p.mulPose(Axis.YP.rotationDegrees(-facing.toYRot()));
                p.translate(-0.5, 0, -0.5);
                AmpMeshRenderer.drawAmp(p, b, spec, state, false, frontLight, overlay);
                p.popPose();
            });
        }
    }
}
