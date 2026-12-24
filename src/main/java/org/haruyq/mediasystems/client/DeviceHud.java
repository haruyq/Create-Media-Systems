package org.haruyq.mediasystems.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.haruyq.mediasystems.DeviceInfo;
import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.ProxyDeviceInfo;
import org.haruyq.mediasystems.items.partybox.stage320.PartyBoxEntity;
import org.haruyq.mediasystems.items.power.BatteryItem;
import org.haruyq.mediasystems.lighting.LightingFeature;
import org.joml.Matrix4f;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;

import net.createmod.catnip.gui.element.BoxElement;
import net.createmod.catnip.gui.element.GuiGameElement;
import net.createmod.catnip.theme.Color;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.tooltip.ClientTooltipComponent;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.ClientHooks;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderTooltipEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Create-style hovering device diagnostics HUD, shown only while holding the Tuning Wrench
 * ({@link LightingFeature#LIGHTING_LINK}) and aiming at a {@link DeviceInfo} block or {@link PartyBoxEntity}.
 * Matches Create's {@code GoggleOverlayRenderer} / {@code RemovedGuiUtils} layout, colors, and slide-in animation,
 * with the Tuning Wrench icon in place of Engineer's Goggles.
 */
public final class DeviceHud {
    private static final ResourceLocation LAYER = MediaSystems.id("device_hud");
    private static final int OVERLAY_OFFSET_X = 20;
    private static final int OVERLAY_OFFSET_Y = 0;

    private static int hoverTicks;

    private DeviceHud() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterGuiLayersEvent event) ->
                event.registerAbove(VanillaGuiLayers.CROSSHAIR, LAYER, DeviceHud::render));
    }

    private static boolean holdingWrench(Minecraft mc) {
        if (mc.options.hideGui || mc.screen != null || mc.player == null || mc.level == null
                || mc.gameMode == null || mc.gameMode.getPlayerMode() == GameType.SPECTATOR) {
            return false;
        }
        return mc.player.getMainHandItem().is(LightingFeature.LIGHTING_LINK.get())
                || mc.player.getOffhandItem().is(LightingFeature.LIGHTING_LINK.get());
    }

    private static BlockPos proxiedPosition(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof ProxyDeviceInfo proxy) {
            return proxy.getInformationSource(level, pos, state);
        }
        return pos;
    }

    private static void render(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (!holdingWrench(mc) || mc.hitResult == null) {
            hoverTicks = 0;
            return;
        }

        List<Component> tooltip = new ArrayList<>();
        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = proxiedPosition(mc.level, hit.getBlockPos());
            if (!(mc.level.getBlockEntity(pos) instanceof DeviceInfo info)
                    || !info.addToDeviceTooltip(tooltip, mc.player.isShiftKeyDown())) {
                hoverTicks = 0;
                return;
            }
        } else if (mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof PartyBoxEntity box) {
            tooltip.add(Component.literal("    ").append(box.getName()));
            if (box.battery().isEmpty()) {
                tooltip.add(Component.translatable("partybox.goggles.no_battery").withStyle(ChatFormatting.GRAY));
            } else {
                tooltip.add(Component.translatable("partybox.goggles.battery",
                        DevicePanel.percent((float) box.energy() / BatteryItem.CAPACITY)).withStyle(ChatFormatting.GRAY));
                tooltip.add(Component.translatable("cell.media_systems.energy", box.energy(), BatteryItem.CAPACITY)
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
        } else {
            hoverTicks = 0;
            return;
        }

        if (tooltip.isEmpty()) {
            hoverTicks = 0;
            return;
        }

        hoverTicks++;

        PoseStack poseStack = graphics.pose();
        poseStack.pushPose();

        int tooltipTextWidth = 0;
        for (FormattedText textLine : tooltip) {
            int textLineWidth = mc.font.width(textLine);
            if (textLineWidth > tooltipTextWidth) {
                tooltipTextWidth = textLineWidth;
            }
        }

        int tooltipHeight = 8;
        if (tooltip.size() > 1) {
            tooltipHeight += 2 + (tooltip.size() - 1) * 10;
        }

        int width = graphics.guiWidth();
        int height = graphics.guiHeight();
        int posX = Math.min(width / 2 + OVERLAY_OFFSET_X, width - tooltipTextWidth - 20);
        int posY = Math.min(height / 2 + OVERLAY_OFFSET_Y, height - tooltipHeight - 20);

        float fade = Mth.clamp((hoverTicks + delta.getGameTimeDeltaPartialTick(false)) / 24f, 0, 1);
        Color colorBackground = BoxElement.COLOR_VANILLA_BACKGROUND.scaleAlpha(0.75f);
        Color colorBorderTop = BoxElement.COLOR_VANILLA_BORDER.getFirst().copy();
        Color colorBorderBot = BoxElement.COLOR_VANILLA_BORDER.getSecond().copy();

        if (fade < 1) {
            poseStack.translate(Math.pow(1 - fade, 3) * Math.signum(OVERLAY_OFFSET_X + 0.5f) * 8, 0, 0);
            colorBackground.scaleAlpha(fade);
            colorBorderTop.scaleAlpha(fade);
            colorBorderBot.scaleAlpha(fade);
        }

        GuiGameElement.of(new ItemStack(LightingFeature.LIGHTING_LINK.get()))
                .at(posX + 10, posY - 16, 450)
                .render(graphics);

        drawHoveringText(graphics, tooltip, posX, posY, width, height, -1,
                colorBackground.getRGB(), colorBorderTop.getRGB(), colorBorderBot.getRGB(), mc.font);

        poseStack.popPose();
    }

    /** Exact port of Create's {@code RemovedGuiUtils.drawHoveringText} so the overlay box matches Create pixel-for-pixel. */
    private static void drawHoveringText(GuiGraphics graphics, List<? extends FormattedText> textLines,
            int mouseX, int mouseY, int screenWidth, int screenHeight, int maxTextWidth,
            int backgroundColor, int borderColorStart, int borderColorEnd, Font font) {
        if (textLines.isEmpty()) {
            return;
        }

        ItemStack stack = ItemStack.EMPTY;
        List<ClientTooltipComponent> list = ClientHooks.gatherTooltipComponents(
                stack, textLines, stack.getTooltipImage(), mouseX, screenWidth, screenHeight, font);
        RenderTooltipEvent.Pre event = new RenderTooltipEvent.Pre(
                stack, graphics, mouseX, mouseY, screenWidth, screenHeight, font, list, null);
        if (NeoForge.EVENT_BUS.post(event).isCanceled()) {
            return;
        }

        PoseStack pStack = graphics.pose();
        mouseX = event.getX();
        mouseY = event.getY();
        screenWidth = event.getScreenWidth();
        screenHeight = event.getScreenHeight();
        font = event.getFont();

        RenderSystem.disableDepthTest();
        int tooltipTextWidth = 0;
        for (FormattedText textLine : textLines) {
            int textLineWidth = font.width(textLine);
            if (textLineWidth > tooltipTextWidth) {
                tooltipTextWidth = textLineWidth;
            }
        }

        boolean needsWrap = false;
        int titleLinesCount = 1;
        int tooltipX = mouseX + 12;
        if (tooltipX + tooltipTextWidth + 4 > screenWidth) {
            tooltipX = mouseX - 16 - tooltipTextWidth;
            if (tooltipX < 4) {
                if (mouseX > screenWidth / 2) {
                    tooltipTextWidth = mouseX - 12 - 8;
                } else {
                    tooltipTextWidth = screenWidth - 16 - mouseX;
                }
                needsWrap = true;
            }
        }

        if (maxTextWidth > 0 && tooltipTextWidth > maxTextWidth) {
            tooltipTextWidth = maxTextWidth;
            needsWrap = true;
        }

        if (needsWrap) {
            int wrappedTooltipWidth = 0;
            List<FormattedText> wrappedTextLines = new ArrayList<>();
            for (int i = 0; i < textLines.size(); i++) {
                FormattedText textLine = textLines.get(i);
                List<FormattedText> wrappedLine = font.getSplitter().splitLines(textLine, tooltipTextWidth, Style.EMPTY);
                if (i == 0) {
                    titleLinesCount = wrappedLine.size();
                }
                for (FormattedText line : wrappedLine) {
                    int lineWidth = font.width(line);
                    if (lineWidth > wrappedTooltipWidth) {
                        wrappedTooltipWidth = lineWidth;
                    }
                    wrappedTextLines.add(line);
                }
            }
            tooltipTextWidth = wrappedTooltipWidth;
            textLines = wrappedTextLines;
            tooltipX = mouseX > screenWidth / 2 ? mouseX - 16 - tooltipTextWidth : mouseX + 12;
        }

        int tooltipY = mouseY - 12;
        int tooltipHeight = 8;
        if (textLines.size() > 1) {
            tooltipHeight += (textLines.size() - 1) * 10;
            if (textLines.size() > titleLinesCount) {
                tooltipHeight += 2;
            }
        }

        if (tooltipY < 4) {
            tooltipY = 4;
        } else if (tooltipY + tooltipHeight + 4 > screenHeight) {
            tooltipY = screenHeight - tooltipHeight - 4;
        }

        final int zLevel = 400;
        RenderTooltipEvent.Color colorEvent = new RenderTooltipEvent.Color(
                stack, graphics, tooltipX, tooltipY, font, backgroundColor, borderColorStart, borderColorEnd, list);
        NeoForge.EVENT_BUS.post(colorEvent);
        backgroundColor = colorEvent.getBackgroundStart();
        borderColorStart = colorEvent.getBorderStart();
        borderColorEnd = colorEvent.getBorderEnd();

        pStack.pushPose();
        Matrix4f mat = pStack.last().pose();
        graphics.fillGradient(tooltipX - 3, tooltipY - 4, tooltipX + tooltipTextWidth + 3, tooltipY - 3, zLevel, backgroundColor, backgroundColor);
        graphics.fillGradient(tooltipX - 3, tooltipY + tooltipHeight + 3, tooltipX + tooltipTextWidth + 3, tooltipY + tooltipHeight + 4, zLevel, backgroundColor, backgroundColor);
        graphics.fillGradient(tooltipX - 3, tooltipY - 3, tooltipX + tooltipTextWidth + 3, tooltipY + tooltipHeight + 3, zLevel, backgroundColor, backgroundColor);
        graphics.fillGradient(tooltipX - 4, tooltipY - 3, tooltipX - 3, tooltipY + tooltipHeight + 3, zLevel, backgroundColor, backgroundColor);
        graphics.fillGradient(tooltipX + tooltipTextWidth + 3, tooltipY - 3, tooltipX + tooltipTextWidth + 4, tooltipY + tooltipHeight + 3, zLevel, backgroundColor, backgroundColor);
        graphics.fillGradient(tooltipX - 3, tooltipY - 3 + 1, tooltipX - 3 + 1, tooltipY + tooltipHeight + 3 - 1, zLevel, borderColorStart, borderColorEnd);
        graphics.fillGradient(tooltipX + tooltipTextWidth + 2, tooltipY - 3 + 1, tooltipX + tooltipTextWidth + 3, tooltipY + tooltipHeight + 3 - 1, zLevel, borderColorStart, borderColorEnd);
        graphics.fillGradient(tooltipX - 3, tooltipY - 3, tooltipX + tooltipTextWidth + 3, tooltipY - 3 + 1, zLevel, borderColorStart, borderColorStart);
        graphics.fillGradient(tooltipX - 3, tooltipY + tooltipHeight + 2, tooltipX + tooltipTextWidth + 3, tooltipY + tooltipHeight + 3, zLevel, borderColorEnd, borderColorEnd);

        MultiBufferSource.BufferSource renderType = graphics.bufferSource();
        pStack.translate(0.0, 0.0, zLevel);

        int y = tooltipY;
        for (int lineNumber = 0; lineNumber < list.size(); ++lineNumber) {
            ClientTooltipComponent line = list.get(lineNumber);
            if (line != null) {
                line.renderText(font, tooltipX, y, mat, renderType);
            }
            if (lineNumber + 1 == titleLinesCount) {
                y += 2;
            }
            y += line == null ? 10 : line.getHeight();
        }

        renderType.endBatch();
        pStack.popPose();
        RenderSystem.enableDepthTest();
    }
}
