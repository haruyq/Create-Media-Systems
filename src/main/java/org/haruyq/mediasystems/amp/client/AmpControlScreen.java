package org.haruyq.mediasystems.amp.client;

import org.haruyq.mediasystems.platform.MsNetwork;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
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
import org.haruyq.mediasystems.amp.AmpBlockEntity;
import org.haruyq.mediasystems.amp.AmpPackets;
import org.haruyq.mediasystems.amp.AmpSpec;
import org.haruyq.mediasystems.amp.AmpSpec.ControlKind;
import org.haruyq.mediasystems.amp.AmpSpec.ControlSpec;
import org.haruyq.mediasystems.amp.AmpState;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

/**
 * Pure front-facing 3D close-up control screen for Guitar Amplifiers (Combos & Heads).
 * Matches {@link org.haruyq.mediasystems.pedalboard.client.PedalControlScreen}:
 * - Grab and drag any 3D knob vertically (Shift for fine control), scroll over knobs, right-click or double-click to reset.
 * - Click any 3D toggle, rocker, or 3-way channel switch to flip it live.
 * - Crisp unscaled 1:1 tooltips shown only when hovering/dragging a 3D control, with zero extra HUD chrome.
 */
public final class AmpControlScreen extends Screen {
    private static final float DRAG_SWEEP_PX = 120f;
    private static final float DRAG_FINE_PX = 380f;

    private final BlockPos pos;
    private float screenCx, screenCy, pxPer16;
    private int draggingControl = -1;
    private float dragAccumulator;
    private int pendingSyncControl = -1;
    private int pendingSyncValue;
    private long lastClickMs;
    private int lastClickedControl = -1;

    public AmpControlScreen(BlockPos pos, AmpSpec spec) {
        super(spec.displayName());
        this.pos = pos.immutable();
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
        AmpSpec spec = resolveSpec();
        if (spec == null) return;
        float wModel = (spec.maxX - spec.minX) + 0.8f;
        float hModel = (spec.maxY - spec.minY) + 0.8f;
        screenCx = width * 0.5f;
        screenCy = height * 0.5f;
        pxPer16 = Math.min((height * 0.84f) / hModel, (width * 0.88f) / wModel);
    }

    @Nullable
    private AmpBlockEntity resolveEntity() {
        Level level = minecraft != null ? minecraft.level : null;
        return level != null && level.getBlockEntity(pos) instanceof AmpBlockEntity be ? be : null;
    }

    @Nullable
    private AmpSpec resolveSpec() {
        AmpBlockEntity be = resolveEntity();
        return be != null ? be.spec() : null;
    }

    @Nullable
    private AmpState resolveState() {
        AmpBlockEntity be = resolveEntity();
        return be != null ? be.ampState() : null;
    }

    private float modelCenterX(AmpSpec spec) { return (spec.minX + spec.maxX) * 0.5f; }
    private float modelCenterY(AmpSpec spec) { return (spec.minY + spec.maxY) * 0.5f; }

    private float localX(double mouseX, AmpSpec spec) {
        return modelCenterX(spec) + (float) (mouseX - screenCx) / pxPer16;
    }

    private float localY(double mouseY, AmpSpec spec) {
        return modelCenterY(spec) - (float) (mouseY - screenCy) / pxPer16;
    }

    private int controlAt(double mouseX, double mouseY, AmpSpec spec) {
        float lx = localX(mouseX, spec);
        float ly = localY(mouseY, spec);
        for (ControlSpec c : spec.controls) {
            float hitR = c.radius() + 0.16f;
            if (Math.hypot(lx - c.x(), ly - c.y()) <= hitR) {
                return c.index();
            }
        }
        return -1;
    }

    private boolean onAmpBody(double mouseX, double mouseY, AmpSpec spec) {
        float lx = localX(mouseX, spec);
        float ly = localY(mouseY, spec);
        return lx >= spec.minX - 0.5f && lx <= spec.maxX + 0.5f
                && ly >= spec.minY - 0.5f && ly <= spec.maxY + 0.5f;
    }

    private void applyControl(int idx, int newValue, boolean immediatePacket) {
        AmpSpec spec = resolveSpec();
        AmpState cur = resolveState();
        if (spec == null || cur == null || idx < 0 || idx >= spec.controls.size()) return;
        int clamped = spec.controls.get(idx).clamp(newValue);
        if (cur.value(idx) == clamped) return;

        AmpBlockEntity be = resolveEntity();
        if (be != null) be.setControl(idx, clamped);

        if (immediatePacket) {
            MsNetwork.sendToServer(new AmpPackets.SetAmpControl(pos, idx, clamped));
            if (pendingSyncControl == idx) pendingSyncControl = -1;
        } else {
            if (pendingSyncControl >= 0 && pendingSyncControl != idx) flushPendingSync();
            pendingSyncControl = idx;
            pendingSyncValue = clamped;
        }
    }

    private void flushPendingSync() {
        if (pendingSyncControl >= 0) {
            MsNetwork.sendToServer(new AmpPackets.SetAmpControl(pos, pendingSyncControl, pendingSyncValue));
            pendingSyncControl = -1;
        }
    }

    @Override
    public void tick() {
        if (minecraft == null || minecraft.player == null || minecraft.level == null) {
            onClose();
            return;
        }
        double maxDist = org.haruyq.mediasystems.platform.MsCompat.blockInteractionRange(minecraft.player) + 4.0;
        if (minecraft.player.position().distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) > maxDist * maxDist
                || resolveSpec() == null) {
            onClose();
            return;
        }
        flushPendingSync();
        if (draggingControl >= 0 && !minecraft.isWindowActive()) draggingControl = -1;
    }

    @Override
    public void removed() {
        flushPendingSync();
        draggingControl = -1;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        AmpSpec spec = resolveSpec();
        AmpState state = resolveState();
        if (spec == null || state == null) return super.mouseClicked(mouseX, mouseY, button);

        int idx = controlAt(mouseX, mouseY, spec);
        if (idx >= 0) {
            ControlSpec ctrl = spec.controls.get(idx);
            if (ctrl.kind() != ControlKind.KNOB) {
                int nextVal = button == GLFW.GLFW_MOUSE_BUTTON_RIGHT
                        ? ctrl.defaultValue()
                        : (state.value(idx) + 1) % (ctrl.max() - ctrl.min() + 1) + ctrl.min();
                applyControl(idx, nextVal, true);
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.LEVER_CLICK, 1.3f, 0.32f));
                return true;
            }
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
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && !onAmpBody(mouseX, mouseY, spec)) {
            onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingControl >= 0 && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            AmpSpec spec = resolveSpec();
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
        AmpSpec spec = resolveSpec();
        AmpState state = resolveState();
        if (spec == null || state == null) return false;
        int idx = controlAt(mouseX, mouseY, spec);
        if (idx < 0) return false;
        ControlSpec ctrl = spec.controls.get(idx);
        int step = ctrl.kind() == ControlKind.KNOB ? (hasShiftDown() ? 1 : 3) : 1;
        applyControl(idx, state.value(idx) + (scrollY > 0 ? step : -step), true);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_E || (minecraft != null && minecraft.options.keyInventory.matches(keyCode, scanCode))) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    //? if >=1.21 {
    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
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
        AmpSpec spec = resolveSpec();
        AmpState state = resolveState();
        if (spec == null || state == null) return;
        updateProjection();

        // Render the ACTUAL 3D amplifier straight from the front (+Z facing viewer)!
        g.flush();
        PoseStack pose = g.pose();
        float baseZ = 50f;
        float topKnobZ = baseZ + 12.0f * pxPer16;
        pose.pushPose();
        pose.translate(screenCx, screenCy, baseZ);
        float pxPerBlock = pxPer16 * 16f;
        pose.scale(pxPerBlock, -pxPerBlock, pxPerBlock);
        pose.translate(-modelCenterX(spec) / 16f, -modelCenterY(spec) / 16f, -(spec.minZ + spec.maxZ) * 0.5f / 16f);

        RenderSystem.enableDepthTest();
        RenderSystem.setShaderLights(
                new Vector3f(-0.20f, 0.25f, 0.94f).normalize(),
                new Vector3f(0.26f, -0.18f, 0.94f).normalize());
        AmpMeshRenderer.drawAmp(pose, g.bufferSource(), spec, state, true,
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        g.flush();
        Lighting.setupFor3DItems();
        pose.popPose();

        // Unscaled 1:1 tooltip ONLY when hovering or dragging an actual 3D knob or switch
        int tipIdx = draggingControl >= 0 ? draggingControl : controlAt(mouseX, mouseY, spec);
        if (tipIdx >= 0 && tipIdx < spec.controls.size()) {
            ControlSpec ctrl = spec.controls.get(tipIdx);
            Component tip = spec.controlLabel(ctrl).copy()
                    .append("  " + ctrl.readout().apply(state.value(tipIdx)));
            pose.pushPose();
            pose.translate(0f, 0f, Math.max(0f, topKnobZ - 50f));
            g.renderTooltip(font, tip, mouseX, mouseY);
            pose.popPose();
        }
    }
}
