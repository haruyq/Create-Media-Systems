package org.haruyq.mediasystems.pedalboard.client;

import org.haruyq.mediasystems.platform.MsNetwork;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import org.haruyq.mediasystems.pedalboard.JackAddress;
import org.haruyq.mediasystems.pedalboard.PedalBlockEntity;
import org.haruyq.mediasystems.pedalboard.PedalRegistry;
import org.haruyq.mediasystems.pedalboard.PedalSpec;
import org.haruyq.mediasystems.pedalboard.PedalSpec.ControlKind;
import org.haruyq.mediasystems.pedalboard.PedalSpec.ControlSpec;
import org.haruyq.mediasystems.pedalboard.PedalState;
import org.haruyq.mediasystems.pedalboard.PedalboardBlockEntity;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.haruyq.mediasystems.pedalboard.PedalboardPackets;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * Pure top-down 3D close-up view of the actual physical stompbox (floor or pedalboard-mounted).
 * No synthetic panels, gauges, or non-physical UI chrome: grab and drag any 3D knob vertically
 * (Shift for fine adjustment), scroll over knobs, right-click or double-click a knob to reset,
 * and click the 3D footswitch treadle (or press Space) to toggle bypass.
 */
public final class PedalControlScreen extends Screen {
    private static final float DRAG_SWEEP_PX = 120f;
    private static final float DRAG_FINE_PX = 380f;

    private final BlockPos pos;
    private final int unitId; // -1 for floor PedalBlockEntity, >= 0 for mounted pedal on PedalboardBlockEntity

    private float screenCx, screenCy, pxPer16;
    private int draggingControl = -1;
    private float dragAccumulator;
    private int pendingSyncControl = -1;
    private int pendingSyncValue;
    private long lastClickMs;
    private int lastClickedControl = -1;
    private long localStompPressNanos;

    private PedalControlScreen(BlockPos pos, int unitId, Component title) {
        super(title);
        this.pos = pos.immutable();
        this.unitId = unitId;
    }

    public static PedalControlScreen forFloor(BlockPos pos, PedalSpec spec) {
        return new PedalControlScreen(pos, -1, spec.displayName());
    }

    public static PedalControlScreen forBoard(BlockPos boardRoot, int unitId, PedalSpec spec) {
        return new PedalControlScreen(boardRoot, unitId, spec.displayName());
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        updateProjection();
    }

    private void updateProjection() {
        PedalSpec spec = resolveSpec();
        float depth = spec != null ? spec.depth : 14.68f;
        float wide = spec != null ? spec.width + 0.8f : 8.6f;
        screenCx = width * 0.5f;
        screenCy = height * 0.5f;
        pxPer16 = Math.min((height * 0.84f) / depth, (width * 0.76f) / wide);
    }

    @Nullable
    private PedalSpec resolveSpec() {
        PedalState st = resolveState();
        return st != null ? PedalRegistry.get(st.pedalId()) : null;
    }

    @Nullable
    private PedalState resolveState() {
        Level level = minecraft != null ? minecraft.level : null;
        if (level == null) return null;
        if (unitId < 0) {
            return level.getBlockEntity(pos) instanceof PedalBlockEntity pedal ? pedal.pedalState() : null;
        }
        if (level.getBlockEntity(pos) instanceof PedalboardBlockEntity board) {
            MountedPedal mp = board.pedal(unitId);
            return mp != null ? mp.state() : null;
        }
        return null;
    }

    private boolean resolvePowered() {
        Level level = minecraft != null ? minecraft.level : null;
        if (level == null || unitId < 0) return true;
        if (level.getBlockEntity(pos) instanceof PedalboardBlockEntity board) {
            return board.isUnitPowered(unitId)
                    || PedalClientState.snapshot().hasExternalDcPower(level, JackAddress.board(pos, unitId, "dc"));
        }
        return false;
    }

    private long resolvePressedAt() {
        Level level = minecraft != null ? minecraft.level : null;
        long bePressed = 0L;
        if (level != null) {
            if (unitId < 0 && level.getBlockEntity(pos) instanceof PedalBlockEntity pedal) {
                bePressed = pedal.pressedAt();
            } else if (unitId >= 0 && level.getBlockEntity(pos) instanceof PedalboardBlockEntity board) {
                bePressed = board.pressedAt(unitId);
            }
        }
        return Math.max(bePressed, localStompPressNanos);
    }

    private float localX(double mouseX, PedalSpec spec) {
        return spec.centerX() + (float) (mouseX - screenCx) / pxPer16;
    }

    private float localZ(double mouseY, PedalSpec spec) {
        return spec.centerZ() + (float) (mouseY - screenCy) / pxPer16;
    }

    /** Exact orthographic hit-test against the 3D pedal's physical knobs & sliders (prioritizing inner concentric caps). */
    private int controlAt(double mouseX, double mouseY, PedalSpec spec) {
        float lx = localX(mouseX, spec);
        float lz = localZ(mouseY, spec);
        for (ControlSpec c : spec.controls) {
            if (c.kind() == ControlKind.KNOB_INNER && Math.hypot(lx - c.x(), lz - c.z()) <= c.radius() + 0.05f) {
                return c.index();
            }
        }
        for (ControlSpec c : spec.controls) {
            if (c.kind() == ControlKind.SLIDER) {
                if (Math.abs(lx - c.x()) <= 0.38f && Math.abs(lz - c.z()) <= 1.25f) {
                    return c.index();
                }
            } else if (c.kind() != ControlKind.KNOB_INNER && Math.hypot(lx - c.x(), lz - c.z()) <= c.radius() + 0.14f) {
                return c.index();
            }
        }
        return -1;
    }

    private boolean onFootSwitch(double mouseX, double mouseY, PedalSpec spec) {
        if (spec.footSwitch == null) return false;
        float lx = localX(mouseX, spec);
        float lz = localZ(mouseY, spec);
        var fs = spec.footSwitch;
        // Include the entire lower hinged treadle or push-switch plate (from hinge/pivotZ to bottom edge)
        return lx >= fs.minX() - 0.15f && lx <= fs.maxX() + 0.15f
                && lz >= Math.min(fs.minZ(), fs.pivotZ()) - 0.10f && lz <= fs.maxZ() + 0.35f;
    }

    private boolean onPedalBody(double mouseX, double mouseY, PedalSpec spec) {
        float lx = localX(mouseX, spec);
        float lz = localZ(mouseY, spec);
        return lx >= spec.minX - 0.5f && lx <= spec.maxX + 0.5f
                && lz >= spec.minZ - 0.5f && lz <= spec.maxZ + 0.5f;
    }

    private void applyControl(int controlIndex, int newValue, boolean immediatePacket) {
        PedalSpec spec = resolveSpec();
        if (spec == null || controlIndex < 0 || controlIndex >= spec.controls.size()) return;
        ControlSpec ctrl = spec.controls.get(controlIndex);
        int clamped = ctrl.clamp(newValue);
        PedalState cur = resolveState();
        if (cur == null || cur.value(controlIndex) == clamped) return;

        Level level = minecraft.level;
        if (level != null) {
            if (unitId < 0 && level.getBlockEntity(pos) instanceof PedalBlockEntity pedal) {
                pedal.setControl(controlIndex, clamped);
            } else if (unitId >= 0 && level.getBlockEntity(pos) instanceof PedalboardBlockEntity board) {
                board.setControl(unitId, controlIndex, clamped);
            }
        }
        if (immediatePacket) {
            MsNetwork.sendToServer(new PedalboardPackets.SetPedalControl(pos, unitId, controlIndex, clamped));
            if (pendingSyncControl == controlIndex) pendingSyncControl = -1;
        } else {
            if (pendingSyncControl >= 0 && pendingSyncControl != controlIndex) {
                flushPendingSync();
            }
            pendingSyncControl = controlIndex;
            pendingSyncValue = clamped;
        }
    }

    private void flushPendingSync() {
        if (pendingSyncControl >= 0) {
            MsNetwork.sendToServer(new PedalboardPackets.SetPedalControl(pos, unitId, pendingSyncControl, pendingSyncValue));
            pendingSyncControl = -1;
        }
    }

    private void toggleStomp() {
        PedalSpec spec = resolveSpec();
        if (spec == null || !spec.hasFootSwitch()) return;
        localStompPressNanos = System.nanoTime();
        MsNetwork.sendToServer(new PedalboardPackets.ToggleBoardStomp(pos, unitId));
    }

    @Override
    public void tick() {
        if (minecraft == null || minecraft.player == null || minecraft.level == null) {
            onClose();
            return;
        }
        double maxDist = org.haruyq.mediasystems.platform.MsCompat.blockInteractionRange(minecraft.player) + 3.5;
        if (minecraft.player.position().distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > maxDist * maxDist
                || resolveSpec() == null) {
            onClose();
            return;
        }
        flushPendingSync();
        if (draggingControl >= 0 && !minecraft.isWindowActive()) {
            draggingControl = -1;
        }
    }

    @Override
    public void removed() {
        flushPendingSync();
        draggingControl = -1;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        PedalSpec spec = resolveSpec();
        PedalState state = resolveState();
        if (spec == null || state == null) return super.mouseClicked(mouseX, mouseY, button);

        int idx = controlAt(mouseX, mouseY, spec);
        if (idx >= 0) {
            ControlSpec ctrl = spec.controls.get(idx);
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                applyControl(idx, ctrl.defaultValue(), true);
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.4f, 0.22f));
                return true;
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                long now = System.currentTimeMillis();
                if (lastClickedControl == idx && now - lastClickMs < 280) {
                    applyControl(idx, ctrl.defaultValue(), true);
                    lastClickedControl = -1;
                    minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.4f, 0.22f));
                    return true;
                }
                lastClickMs = now;
                lastClickedControl = idx;
                draggingControl = idx;
                dragAccumulator = state.value(idx);
                return true;
            }
        }

        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (onFootSwitch(mouseX, mouseY, spec)) {
                toggleStomp();
                return true;
            }
            if (!onPedalBody(mouseX, mouseY, spec)) {
                onClose();
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingControl >= 0 && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            PedalSpec spec = resolveSpec();
            if (spec == null || draggingControl >= spec.controls.size()) {
                draggingControl = -1;
                return false;
            }
            ControlSpec ctrl = spec.controls.get(draggingControl);
            float sweep = hasShiftDown() ? DRAG_FINE_PX : DRAG_SWEEP_PX;
            float range = Math.max(1, ctrl.max() - ctrl.min());
            dragAccumulator = Mth.clamp(dragAccumulator + (float) (-dragY) * (range / sweep), ctrl.min(), ctrl.max());
            applyControl(draggingControl, Math.round(dragAccumulator), false);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (draggingControl >= 0) {
            flushPendingSync();
            draggingControl = -1;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    //? if >=1.21 {
    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
    //? } else {
    /*@Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
    *///? }
        if (scrollY == 0) return false;
        PedalSpec spec = resolveSpec();
        PedalState state = resolveState();
        if (spec == null || state == null) return false;
        int idx = controlAt(mouseX, mouseY, spec);
        if (idx < 0) return false;
        int step = hasShiftDown() ? 1 : 3;
        applyControl(idx, state.value(idx) + (scrollY > 0 ? step : -step), true);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_SPACE) {
            toggleStomp();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_E || (minecraft != null && minecraft.options.keyInventory.matches(keyCode, scanCode))) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    //? if >=1.21 {
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Keep the live world visible with only a very light studio dim so dark stompboxes pop clearly.
        g.fill(0, 0, width, height, 0x48000000);
    }
    //? } else {
    /*@Override
    public void renderBackground(GuiGraphics g) {
        g.fill(0, 0, width, height, 0x48000000);
    }
    *///? }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        //? if >=1.21 {
        renderBackground(g, mouseX, mouseY, partialTick);
        //? } else {
        /*renderBackground(g);
        *///? }
        PedalSpec spec = resolveSpec();
        PedalState state = resolveState();
        if (spec == null || state == null) return;
        updateProjection();

        boolean powered = resolvePowered();
        var reading = spec.id.equals(PedalRegistry.TUNER_ID)
                ? PedalClientState.tunerReading(pos.asLong(), unitId) : null;

        // Render the ACTUAL 3D pedal model straight from directly above (exact orthographic top-down close-up)!
        g.flush();
        PoseStack pose = g.pose();
        float baseZ = 50f;
        float topKnobZ = baseZ + 7.5f * pxPer16;
        pose.pushPose();
        pose.translate(screenCx, screenCy, baseZ);
        float pxPerBlock = pxPer16 * 16f;
        pose.scale(pxPerBlock, -pxPerBlock, pxPerBlock);
        pose.mulPose(Axis.XP.rotationDegrees(90f));
        pose.translate(-spec.centerX() / 16f, 0f, -spec.centerZ() / 16f);

        RenderSystem.enableDepthTest();
        RenderSystem.setShaderLights(
                new Vector3f(-0.18f, -0.22f, 0.96f).normalize(),
                new Vector3f(0.24f, 0.20f, 0.95f).normalize());
        PedalMeshRenderer.drawPedal(pose, g.bufferSource(), spec, state, powered,
                resolvePressedAt(), System.nanoTime(), reading, true,
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        g.flush();
        Lighting.setupFor3DItems();
        pose.popPose();

        // Only when pointing at or turning a 3D knob, show a crisp unscaled 1:1 tooltip strictly above the 3D knobs.
        int tipIdx = draggingControl >= 0 ? draggingControl : controlAt(mouseX, mouseY, spec);
        if (tipIdx >= 0 && tipIdx < spec.controls.size()) {
            ControlSpec ctrl = spec.controls.get(tipIdx);
            Component tip = spec.controlLabel(ctrl).copy()
                    .append("  " + ctrl.readout().apply(state.value(tipIdx)));
            pose.pushPose();
            pose.translate(0f, 0f, Math.max(0f, topKnobZ - 350f));
            g.renderTooltip(font, tip, mouseX, mouseY);
            pose.popPose();
        }
    }
}
