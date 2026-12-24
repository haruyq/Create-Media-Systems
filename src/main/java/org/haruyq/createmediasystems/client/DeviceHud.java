package org.haruyq.createmediasystems.client;

import java.util.ArrayList;
import java.util.List;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.DeviceInfo;
import org.haruyq.createmediasystems.ProxyDeviceInfo;
import org.haruyq.createmediasystems.items.partybox.stage320.PartyBoxEntity;
import org.haruyq.createmediasystems.items.power.BatteryItem;

import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;

/**
 * Standalone HUD overlay showing live device diagnostics (status, links, battery, levels) when sneaking
 * or holding any CMS tool (Tuning Wrench, Range Quill, Remote, cables) while aiming at a device.
 */
public final class DeviceHud {
    private static final ResourceLocation LAYER = CreateMediaSystems.id("device_hud");

    private DeviceHud() {
    }

    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterGuiLayersEvent event) ->
                event.registerAbove(VanillaGuiLayers.CROSSHAIR, LAYER, DeviceHud::render));
    }

    private static boolean active(Minecraft mc) {
        if (mc.options.hideGui || mc.screen != null || mc.player == null || mc.level == null
                || mc.gameMode == null || mc.gameMode.getPlayerMode() == GameType.SPECTATOR) {
            return false;
        }
        return mc.player.isShiftKeyDown()
                || mc.player.getMainHandItem().is(ControlDrag.BLOCK_TOOLS)
                || mc.player.getOffhandItem().is(ControlDrag.BLOCK_TOOLS);
    }

    private static void render(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (!active(mc) || mc.hitResult == null) {
            return;
        }
        List<Component> lines = new ArrayList<>();
        ItemStack icon = ItemStack.EMPTY;

        if (mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = hit.getBlockPos();
            BlockState state = mc.level.getBlockState(pos);
            if (state.getBlock() instanceof ProxyDeviceInfo proxy) {
                pos = proxy.getInformationSource(mc.level, pos, state);
                state = mc.level.getBlockState(pos);
            }
            if (mc.level.getBlockEntity(pos) instanceof DeviceInfo info
                    && info.addToDeviceTooltip(lines, mc.player.isShiftKeyDown()) && !lines.isEmpty()) {
                icon = state.getBlock().asItem().getDefaultInstance();
            }
        } else if (mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof PartyBoxEntity box) {
            lines.add(box.getName().copy().withStyle(ChatFormatting.WHITE));
            if (box.battery().isEmpty()) {
                lines.add(Component.translatable("partybox.goggles.no_battery").withStyle(ChatFormatting.GRAY));
            } else {
                lines.add(Component.translatable("partybox.goggles.battery",
                        DevicePanel.percent((float) box.energy() / BatteryItem.CAPACITY)).withStyle(ChatFormatting.GRAY));
                lines.add(Component.translatable("cell.create_media_systems.energy", box.energy(), BatteryItem.CAPACITY)
                        .withStyle(ChatFormatting.DARK_GRAY));
            }
            icon = box.getPickResult();
        }

        if (lines.isEmpty()) {
            return;
        }

        Font font = mc.font;
        int pad = 6;
        int iconW = icon.isEmpty() ? 0 : 20;
        int maxText = 0;
        for (int i = 0; i < lines.size(); i++) {
            int w = font.width(lines.get(i)) + (i == 0 ? iconW : 0);
            if (w > maxText) maxText = w;
        }
        int boxW = maxText + pad * 2;
        int boxH = lines.size() * 11 + pad * 2 - 2;
        int x = graphics.guiWidth() / 2 + 16;
        int y = graphics.guiHeight() / 2 - boxH / 2;
        if (x + boxW > graphics.guiWidth() - 6) {
            x = graphics.guiWidth() / 2 - boxW - 16;
        }
        y = Math.clamp(y, 6, Math.max(6, graphics.guiHeight() - boxH - 6));

        graphics.fill(x, y, x + boxW, y + boxH, 0xCC12161C);
        graphics.fill(x, y, x + boxW, y + 1, 0xFF3E6A78);
        graphics.fill(x, y + boxH - 1, x + boxW, y + boxH, 0xFF273944);
        graphics.fill(x, y, x + 1, y + boxH, 0xFF2F4D5A);
        graphics.fill(x + boxW - 1, y, x + boxW, y + boxH, 0xFF2F4D5A);

        int textY = y + pad;
        if (!icon.isEmpty()) {
            graphics.renderItem(icon, x + pad - 2, y + pad - 3);
        }
        for (int i = 0; i < lines.size(); i++) {
            int tx = x + pad + (i == 0 ? iconW : 0);
            graphics.drawString(font, lines.get(i), tx, textY + i * 11, 0xFFFFFF, true);
        }
    }
}
