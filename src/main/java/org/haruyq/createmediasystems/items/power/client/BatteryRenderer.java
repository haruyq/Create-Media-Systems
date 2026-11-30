package org.haruyq.createmediasystems.items.power.client;

import org.haruyq.createmediasystems.client.ClientFeature;
import org.haruyq.createmediasystems.client.ItemRenderers;
import org.haruyq.createmediasystems.client.mesh.Mesh;
import org.haruyq.createmediasystems.client.mesh.Shapes;
import org.haruyq.createmediasystems.items.power.PowerFeature;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

/**
 * A shrink-wrapped Ni-MH pack: five upright cells side by side under black film, a white label on the front (-z), and
 * red, white and black leads that leave its left end, loop under it and end in crimped terminals. Units are model pixels.
 */
public final class BatteryRenderer extends BlockEntityWithoutLevelRenderer {
    private static final int FILM = 0x1C1E22, FILM_END = 0x2A2D32, LABEL = 0xE9EDEE, PRINT = 0x4A4F55, METAL = 0xB7BBC0;
    private static final int[] LEADS = {0xC8282B, 0xE6E6E2, 0x1A1A1A};
    private static final float CELL = 1, HEIGHT = 8, FACE = -CELL;
    /** The leads' shared centre line in x, y: out of the pack's left end, down its side, under it, up past its right end. */
    private static final float[] LEAD = {-4.6f, 7.2f, -5.6f, 7.0f, -6.4f, 6.0f, -6.8f, 4.2f, -6.7f, 2.0f, -6.2f, .4f,
            -5.0f, -.6f, -3.0f, -1.1f, 0, -1.3f, 3.0f, -1.2f, 5.6f, -.8f, 7.0f, .2f, 7.6f, 1.4f};
    /** Label print as x0, y0, x1, y1: a title and rule, the specification lines, the warnings, the maker. */
    private static final float[] PRINT_LINES = {-2.8f, 5.35f, .9f, 5.6f, -2.9f, 5.15f, 3.1f, 5.2f,
            -2.8f, 4.75f, -.2f, 4.9f, -2.8f, 4.35f, .4f, 4.5f, -2.8f, 3.95f, .1f, 4.1f, -2.8f, 3.55f, -.6f, 3.7f,
            -2.8f, 3.0f, .9f, 3.12f, -2.8f, 2.75f, .6f, 2.87f, -2.8f, 2.35f, -1.0f, 2.5f,
            1.3f, 5.45f, 3.0f, 5.6f, 1.3f, 3.6f, 3.0f, 3.75f, 1.3f, 3.6f, 1.45f, 5.6f, 2.85f, 3.6f, 3.0f, 5.6f,
            1.6f, 3.95f, 2.7f, 4.15f, 1.75f, 4.5f, 2.55f, 5.15f};

    private BatteryRenderer() {
        super(Minecraft.getInstance().getBlockEntityRenderDispatcher(), Minecraft.getInstance().getEntityModels());
    }

    public static final ClientFeature CLIENT = (IEventBus modBus) -> modBus.addListener(
            (RegisterClientExtensionsEvent event) -> ItemRenderers.register(event, BatteryRenderer::new,
                    PowerFeature.BATTERY.get()));

    @Override
    public void renderByItem(ItemStack stack, ItemDisplayContext context, PoseStack p, MultiBufferSource buffers, int light, int overlay) {
        p.pushPose();
        p.translate(.5, .3, .5);
        p.scale(1 / 16f, 1 / 16f, 1 / 16f);
        VertexConsumer v = buffers.getBuffer(Mesh.solid());
        for (int i = 0; i < 5; i++) {
            p.pushPose();
            p.translate(-4 + 2 * i, 0, 0);
            p.mulPose(Axis.XP.rotationDegrees(-90));
            Shapes.cylinder(p, v, CELL, HEIGHT, 12, FILM, FILM_END, light);
            Mesh.ring(p, v, 0, 0, 0, CELL, 0, 12, -1, FILM_END, light);
            p.popPose();
        }
        // The film pulled flat between the cells.
        Mesh.box(p, v, -4, .02f, -.82f, 4, HEIGHT - .02f, .82f, FILM, light);
        Mesh.box(p, v, -3.1f, 2.2f, FACE - .06f, 3.3f, 5.9f, FACE, LABEL, light);
        for (int i = 0; i < PRINT_LINES.length; i += 4) {
            Mesh.box(p, v, PRINT_LINES[i], PRINT_LINES[i + 1], FACE - .075f, PRINT_LINES[i + 2], PRINT_LINES[i + 3], FACE - .06f, PRINT, light);
        }
        for (int lead = 0; lead < LEADS.length; lead++) lead(p, v, (lead - 1) * .5f, LEADS[lead], light);
        p.popPose();
    }

    /** One lead, {@code offset} beside the shared centre line, as two crossed bands so it reads as round from any side. */
    private static void lead(PoseStack p, VertexConsumer v, float offset, int color, int light) {
        int points = LEAD.length / 2;
        float[] path = new float[points * 3], facing = new float[points * 3], side = new float[points * 3];
        for (int i = 0; i < points; i++) {
            int before = Math.max(i - 1, 0) * 2, after = Math.min(i + 1, points - 1) * 2;
            float tx = LEAD[after] - LEAD[before], ty = LEAD[after + 1] - LEAD[before + 1];
            float length = (float) Math.sqrt(tx * tx + ty * ty);
            float nx = -ty / length, ny = tx / length;
            path[i * 3] = LEAD[i * 2] + nx * offset;
            path[i * 3 + 1] = LEAD[i * 2 + 1] + ny * offset;
            facing[i * 3 + 2] = -1;
            side[i * 3] = nx;
            side[i * 3 + 1] = ny;
        }
        Shapes.ribbon(p, v, path, facing, .2f, color, light);
        Shapes.ribbon(p, v, path, side, .2f, color, light);
        float x = path[path.length - 3], y = path[path.length - 2];
        Mesh.box(p, v, x - .25f, y - .1f, -.25f, x + .25f, y + .7f, .25f, METAL, light);
    }
}
