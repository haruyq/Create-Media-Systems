package org.haruyq.createmediasystems.items.partybox.stage320.client;

import java.util.ArrayList;
import java.util.List;

import org.haruyq.createmediasystems.client.DevicePanel;
import org.haruyq.createmediasystems.items.partybox.stage320.PartyBoxEntity;
import org.haruyq.createmediasystems.items.power.BatteryItem;

import com.simibubi.create.AllItems;
import com.simibubi.create.content.equipment.goggles.GogglesItem;
import com.simibubi.create.foundation.gui.RemovedGuiUtils;
import com.simibubi.create.infrastructure.config.AllConfigs;

import net.createmod.catnip.gui.element.BoxElement;
import net.createmod.catnip.gui.element.GuiGameElement;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.EntityHitResult;

/** Create's goggle readout for a PartyBox: Create draws one only for blocks, so this draws the same box for the entity. */
final class PartyBoxGoggles {
    private PartyBoxGoggles() {}

    static void render(GuiGraphics graphics, DeltaTracker delta) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.player == null || mc.gameMode.getPlayerMode() == GameType.SPECTATOR
                || !(mc.hitResult instanceof EntityHitResult hit) || !(hit.getEntity() instanceof PartyBoxEntity box)
                || !GogglesItem.isWearingGoggles(mc.player)) return;
        List<Component> lines = new ArrayList<>();
        lines.add(Component.literal("    ").append(box.getName()));
        if (box.battery().isEmpty()) {
            lines.add(Component.translatable("partybox.goggles.no_battery").withStyle(ChatFormatting.GRAY));
        } else {
            lines.add(Component.translatable("partybox.goggles.battery",
                    DevicePanel.percent((float) box.energy() / BatteryItem.CAPACITY)).withStyle(ChatFormatting.GRAY));
            lines.add(Component.translatable("cell.create_media_systems.energy", box.energy(), BatteryItem.CAPACITY)
                    .withStyle(ChatFormatting.DARK_GRAY));
        }
        int width = graphics.guiWidth(), height = graphics.guiHeight();
        int x = width / 2 + AllConfigs.client().overlayOffsetX.get();
        int y = height / 2 + AllConfigs.client().overlayOffsetY.get();
        GuiGameElement.of(AllItems.GOGGLES.asStack()).at(x + 10, y - 16, 450).render(graphics);
        RemovedGuiUtils.drawHoveringText(graphics, lines, x, y, width, height, -1,
                BoxElement.COLOR_VANILLA_BACKGROUND.scaleAlpha(.75f).getRGB(),
                BoxElement.COLOR_VANILLA_BORDER.getFirst().getRGB(), BoxElement.COLOR_VANILLA_BORDER.getSecond().getRGB(), mc.font);
    }
}
