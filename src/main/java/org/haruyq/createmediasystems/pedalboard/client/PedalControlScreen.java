package org.haruyq.createmediasystems.pedalboard.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;
import org.haruyq.createmediasystems.pedalboard.JackAddress;
import org.haruyq.createmediasystems.pedalboard.PedalBlockEntity;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalSpec;
import org.haruyq.createmediasystems.pedalboard.PedalSpec.ControlKind;
import org.haruyq.createmediasystems.pedalboard.PedalSpec.ControlSpec;
import org.haruyq.createmediasystems.pedalboard.PedalState;
import org.haruyq.createmediasystems.pedalboard.PedalboardBlockEntity;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.haruyq.createmediasystems.pedalboard.PedalboardPackets;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFW;

/**
 * Amp-simulator / DAW style stompbox control screen for both floor-placed and pedalboard-mounted effectors.
 * Features realistic 270-degree rotary potentiometers (including dual-concentric rings for MT-2),
 * vertical mouse drag (Shift for fine precision), scroll-wheel dialing, right-click / double-click reset,
 * tactile stomp footswitch, live chromatic tuner display, real-time DSP sync, and board pedal switcher.
 */
public final class PedalControlScreen extends Screen {
    private static final float STOMP_W = 186f;
    private static final float RACK_W = 192f;
    private static final float GAP = 10f;
    private static final float CONSOLE_W = STOMP_W + GAP + RACK_W;
    private static final float CONSOLE_H = 220f;
    private static final float STRIP_H = 24f;
    private static final float STRIP_GAP = 8f;

    /** Vertical drag distance (in logical GUI pixels) for a full 0..100 sweep. */
    private static final float DRAG_SWEEP_PX = 120f;
    private static final float DRAG_FINE_PX = 380f;

    private static final String[] NOTE_NAMES = {"C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B"};

    private record KnobLayout(int shaftIndex, float cx, float cy, float outerR, float innerR,
                              @Nullable ControlSpec fullOrOuter, @Nullable ControlSpec inner) {
        boolean concentric() {
            return inner != null && fullOrOuter != null;
        }
    }

    private record RowLayout(ControlSpec control, float x, float y, float w, float h,
                             float barX, float barY, float barW, float barH) {
        boolean contains(float mx, float my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record BoardTab(int unitId, PedalSpec spec, float x, float y, float w, float h) {
        boolean contains(float mx, float my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record RectF(float x, float y, float w, float h) {
        boolean contains(float mx, float my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private final BlockPos pos;
    private int unitId; // -1 for floor PedalBlockEntity, >= 0 for mounted pedal on PedalboardBlockEntity

    // Computed logical canvas transform
    private float originX, originY, uiScale = 1f;
    private float totalH = CONSOLE_H;

    // Interactive regions in logical console coordinates [0..CONSOLE_W, 0..totalH]
    private List<KnobLayout> knobLayouts = List.of();
    private List<RowLayout> rowLayouts = List.of();
    private List<BoardTab> boardTabs = List.of();
    private RectF treadleRect = new RectF(18, 128, STOMP_W - 36, 78);
    private RectF stompBtnRect = new RectF(STOMP_W + GAP + 10, CONSOLE_H - 36, 108, 18);
    private RectF resetBtnRect = new RectF(STOMP_W + GAP + 124, CONSOLE_H - 36, 58, 18);

    // Active drag state
    private int draggingControl = -1;
    private boolean draggingSlider;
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
        rebuildLayout();
    }

    private void rebuildLayout() {
        PedalSpec spec = resolveSpec();
        List<MountedPedal> switcherUnits = resolveBoardSwitcherUnits();
        boolean showStrip = switcherUnits.size() >= 2;
        totalH = showStrip ? CONSOLE_H + STRIP_GAP + STRIP_H : CONSOLE_H;

        float availW = Math.max(120f, width - 20f);
        float availH = Math.max(120f, height - 20f);
        uiScale = Math.min(1f, Math.min(availW / CONSOLE_W, availH / totalH));
        originX = (width - CONSOLE_W * uiScale) * 0.5f;
        originY = (height - totalH * uiScale) * 0.5f;

        if (spec == null) {
            knobLayouts = List.of();
            rowLayouts = List.of();
            boardTabs = List.of();
            return;
        }

        // Build knob shafts from PedalSpec controls (automatically pairs dual-concentric outer + inner pots!)
        knobLayouts = buildKnobLayouts(spec);
        rowLayouts = buildRowLayouts(spec);
        boardTabs = showStrip ? buildBoardTabs(switcherUnits) : List.of();
    }

    private List<KnobLayout> buildKnobLayouts(PedalSpec spec) {
        if (spec.controls.isEmpty()) return List.of();
        List<ControlSpec[]> shafts = new ArrayList<>();
        boolean[] used = new boolean[spec.controls.size()];
        for (int i = 0; i < spec.controls.size(); i++) {
            if (used[i]) continue;
            ControlSpec c = spec.controls.get(i);
            if (c.kind() == ControlKind.KNOB_OUTER) {
                ControlSpec partnerInner = null;
                for (int j = 0; j < spec.controls.size(); j++) {
                    if (j != i && !used[j]) {
                        ControlSpec other = spec.controls.get(j);
                        if (other.kind() == ControlKind.KNOB_INNER && other.outerPartner() == c.index()) {
                            partnerInner = other;
                            used[j] = true;
                            break;
                        }
                    }
                }
                used[i] = true;
                shafts.add(new ControlSpec[]{c, partnerInner});
            } else if (c.kind() == ControlKind.KNOB_INNER) {
                // Fallback if inner appeared before outer
                used[i] = true;
                shafts.add(new ControlSpec[]{c, null});
            } else {
                used[i] = true;
                shafts.add(new ControlSpec[]{c, null});
            }
        }

        List<KnobLayout> out = new ArrayList<>(shafts.size());
        // Control deck inner bounds on stompbox: x in [11..175], y in [22..94]
        float deckLeft = 14f, deckRight = STOMP_W - 14f;
        float deckCenterY = 58f;
        int n = shafts.size();
        // Detect if controls have distinct Z stagger (like BOSS TR-2 Tremolo's triangle!)
        float minZ = Float.POSITIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
        for (ControlSpec[] pair : shafts) {
            minZ = Math.min(minZ, pair[0].z());
            maxZ = Math.max(maxZ, pair[0].z());
        }
        boolean staggeredZ = (maxZ - minZ) > 0.35f;

        for (int i = 0; i < n; i++) {
            ControlSpec primary = shafts.get(i)[0];
            ControlSpec inner = shafts.get(i)[1];
            float cx;
            if (n == 1) {
                cx = STOMP_W * 0.5f;
            } else {
                float pad = n >= 4 ? 19f : 28f;
                cx = Mth.lerp(i / (float) (n - 1), deckLeft + pad, deckRight - pad);
            }
            float cy = deckCenterY;
            if (staggeredZ) {
                float tz = (primary.z() - minZ) / (maxZ - minZ);
                cy = Mth.lerp(tz, 48f, 68f);
            }
            boolean concentric = inner != null;
            float outerR = concentric ? 15.5f : (n <= 3 ? 15.0f : 13.5f);
            float innerR = concentric ? 9.5f : 0f;
            out.add(new KnobLayout(i, cx, cy, outerR, innerR, primary, inner));
        }
        return out;
    }

    private List<RowLayout> buildRowLayouts(PedalSpec spec) {
        if (spec.controls.isEmpty()) return List.of();
        float rx = STOMP_W + GAP + 10f;
        float rw = RACK_W - 20f;
        float topY = 40f;
        float avail = (CONSOLE_H - 44f) - topY;
        int n = spec.controls.size();
        float pitch = Math.min(24f, avail / n);
        float rowH = Math.max(18f, pitch - 2f);
        List<RowLayout> out = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            float y = topY + i * pitch;
            out.add(new RowLayout(spec.controls.get(i), rx, y, rw, rowH,
                    rx + 4f, y + rowH - 6.5f, rw - 8f, 4.5f));
        }
        return out;
    }

    private List<BoardTab> buildBoardTabs(List<MountedPedal> units) {
        List<BoardTab> tabs = new ArrayList<>(units.size());
        float y = CONSOLE_H + STRIP_GAP;
        float pad = 4f;
        int n = units.size();
        float tabW = Math.min(116f, (CONSOLE_W - pad * (n - 1)) / n);
        float totalW = tabW * n + pad * (n - 1);
        float startX = (CONSOLE_W - totalW) * 0.5f;
        for (int i = 0; i < n; i++) {
            MountedPedal u = units.get(i);
            PedalSpec spec = PedalRegistry.get(u.state().pedalId());
            if (spec == null) continue;
            tabs.add(new BoardTab(u.unitId(), spec, startX + i * (tabW + pad), y, tabW, STRIP_H));
        }
        return tabs;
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
        if (level == null) return true;
        if (unitId < 0) return true;
        if (level.getBlockEntity(pos) instanceof PedalboardBlockEntity board) {
            return board.isUnitPowered(unitId)
                    || PedalClientState.snapshot().hasExternalDcPower(level, JackAddress.board(pos, unitId, "dc"));
        }
        return false;
    }

    private List<MountedPedal> resolveBoardSwitcherUnits() {
        if (unitId < 0 || minecraft == null || minecraft.level == null) return List.of();
        if (!(minecraft.level.getBlockEntity(pos) instanceof PedalboardBlockEntity board)) return List.of();
        List<MountedPedal> list = new ArrayList<>();
        for (MountedPedal mp : board.pedals()) {
            PedalSpec s = PedalRegistry.get(mp.state().pedalId());
            if (s != null && (!s.controls.isEmpty() || s.hasFootSwitch())) {
                list.add(mp);
            }
        }
        list.sort(Comparator.comparingDouble((MountedPedal m) -> m.u()).thenComparingDouble(MountedPedal::v));
        return list;
    }

    private void applyControl(int controlIndex, int newValue, boolean immediatePacket) {
        PedalSpec spec = resolveSpec();
        if (spec == null || controlIndex < 0 || controlIndex >= spec.controls.size()) return;
        ControlSpec ctrl = spec.controls.get(controlIndex);
        int clamped = ctrl.clamp(newValue);
        PedalState cur = resolveState();
        if (cur == null || cur.value(controlIndex) == clamped) return;

        // Update local client BlockEntity immediately so both 3D world model and live DSP sound update at 60 FPS!
        Level level = minecraft.level;
        if (level != null) {
            if (unitId < 0 && level.getBlockEntity(pos) instanceof PedalBlockEntity pedal) {
                pedal.setControl(controlIndex, clamped);
            } else if (unitId >= 0 && level.getBlockEntity(pos) instanceof PedalboardBlockEntity board) {
                board.setControl(unitId, controlIndex, clamped);
            }
        }
        if (immediatePacket) {
            PacketDistributor.sendToServer(new PedalboardPackets.SetPedalControl(pos, unitId, controlIndex, clamped));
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
            PacketDistributor.sendToServer(new PedalboardPackets.SetPedalControl(pos, unitId, pendingSyncControl, pendingSyncValue));
            pendingSyncControl = -1;
        }
    }

    private void toggleStomp() {
        PedalSpec spec = resolveSpec();
        if (spec == null || !spec.hasFootSwitch()) return;
        localStompPressNanos = System.nanoTime();
        PacketDistributor.sendToServer(new PedalboardPackets.ToggleBoardStomp(pos, unitId));
    }

    private void resetAllControls() {
        PedalSpec spec = resolveSpec();
        if (spec == null || spec.controls.isEmpty()) return;
        flushPendingSync();
        boolean changed = false;
        PedalState state = resolveState();
        for (ControlSpec c : spec.controls) {
            if (state != null && state.value(c.index()) != c.defaultValue()) {
                applyControl(c.index(), c.defaultValue(), true);
                changed = true;
            }
        }
        if (changed) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.35f, 0.25f));
        }
    }

    private void switchUnit(int newUnitId) {
        if (newUnitId == unitId) return;
        flushPendingSync();
        draggingControl = -1;
        unitId = newUnitId;
        rebuildLayout();
        minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.5f, 0.22f));
    }

    @Override
    public void tick() {
        if (minecraft == null || minecraft.player == null || minecraft.level == null) {
            onClose();
            return;
        }
        double maxDist = minecraft.player.blockInteractionRange() + 3.5;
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

    private float toLocalX(double mouseX) {
        return (float) ((mouseX - originX) / uiScale);
    }

    private float toLocalY(double mouseY) {
        return (float) ((mouseY - originY) / uiScale);
    }

    /** Returns the ControlSpec index hovered on the stompbox knobs (-1 if none), prioritizing inner cap on dual-concentric pots. */
    private int knobAt(float mx, float my) {
        for (KnobLayout kl : knobLayouts) {
            float dx = mx - kl.cx;
            float dy = my - kl.cy;
            float dist = (float) Math.hypot(dx, dy);
            if (kl.concentric()) {
                if (dist <= kl.innerR + 1.0f) return kl.inner.index();
                if (dist <= kl.outerR + 4.5f) return kl.fullOrOuter.index();
            } else if (kl.fullOrOuter != null && dist <= kl.outerR + 4.5f) {
                return kl.fullOrOuter.index();
            }
        }
        return -1;
    }

    @Nullable
    private RowLayout rowAt(float mx, float my) {
        for (RowLayout rl : rowLayouts) {
            if (rl.contains(mx, my)) return rl;
        }
        return null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        float mx = toLocalX(mouseX);
        float my = toLocalY(mouseY);
        PedalSpec spec = resolveSpec();
        PedalState state = resolveState();
        if (spec == null || state == null) return super.mouseClicked(mouseX, mouseY, button);

        // 1. Pedalboard quick-switcher tabs
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            for (BoardTab tab : boardTabs) {
                if (tab.contains(mx, my)) {
                    switchUnit(tab.unitId);
                    return true;
                }
            }
        }

        // 2. Rotary knobs on the stompbox hardware
        int knobIdx = knobAt(mx, my);
        if (knobIdx >= 0) {
            ControlSpec ctrl = spec.controls.get(knobIdx);
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                applyControl(knobIdx, ctrl.defaultValue(), true);
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.4f, 0.22f));
                return true;
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                long now = System.currentTimeMillis();
                if (lastClickedControl == knobIdx && now - lastClickMs < 280) {
                    // Double-click resets knob to factory default (classic DAW / VST convention!)
                    applyControl(knobIdx, ctrl.defaultValue(), true);
                    lastClickedControl = -1;
                    minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.4f, 0.22f));
                    return true;
                }
                lastClickMs = now;
                lastClickedControl = knobIdx;
                draggingControl = knobIdx;
                draggingSlider = false;
                dragAccumulator = state.value(knobIdx);
                return true;
            }
        }

        // 3. Parameter rows / fader bars in the studio rack
        RowLayout row = rowAt(mx, my);
        if (row != null) {
            ControlSpec ctrl = row.control;
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                applyControl(ctrl.index(), ctrl.defaultValue(), true);
                minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.4f, 0.22f));
                return true;
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                long now = System.currentTimeMillis();
                if (lastClickedControl == ctrl.index() && now - lastClickMs < 280) {
                    applyControl(ctrl.index(), ctrl.defaultValue(), true);
                    lastClickedControl = -1;
                    minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK.value(), 1.4f, 0.22f));
                    return true;
                }
                lastClickMs = now;
                lastClickedControl = ctrl.index();
                draggingControl = ctrl.index();
                draggingSlider = true;
                int val = sliderValueForX(row, mx);
                dragAccumulator = val;
                applyControl(ctrl.index(), val, false);
                return true;
            }
        }

        // 4. Stomp footswitch treadle OR rack ON/BYPASS button OR Reset button
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            if (spec.hasFootSwitch() && (treadleRect.contains(mx, my) || stompBtnRect.contains(mx, my))) {
                toggleStomp();
                return true;
            }
            if (!spec.controls.isEmpty() && resetBtnRect.contains(mx, my)) {
                resetAllControls();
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
            if (draggingSlider) {
                float mx = toLocalX(mouseX);
                for (RowLayout rl : rowLayouts) {
                    if (rl.control.index() == draggingControl) {
                        int val = sliderValueForX(rl, mx);
                        dragAccumulator = val;
                        applyControl(draggingControl, val, false);
                        return true;
                    }
                }
            } else {
                // Classic VST / Amp-Sim vertical drag: drag UP increases, drag DOWN decreases; Shift = fine precision!
                float sweep = hasShiftDown() ? DRAG_FINE_PX : DRAG_SWEEP_PX;
                float range = Math.max(1, ctrl.max() - ctrl.min());
                dragAccumulator = Mth.clamp(dragAccumulator + (float) (-dragY / uiScale) * (range / sweep), ctrl.min(), ctrl.max());
                applyControl(draggingControl, Math.round(dragAccumulator), false);
                return true;
            }
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (draggingControl >= 0) {
            flushPendingSync();
            draggingControl = -1;
            draggingSlider = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0) return false;
        PedalSpec spec = resolveSpec();
        PedalState state = resolveState();
        if (spec == null || state == null) return false;

        float mx = toLocalX(mouseX);
        float my = toLocalY(mouseY);
        int idx = knobAt(mx, my);
        if (idx < 0) {
            RowLayout row = rowAt(mx, my);
            if (row != null) idx = row.control.index();
        }
        if (idx < 0) return false;

        int step = hasShiftDown() ? 1 : 3;
        int dir = scrollY > 0 ? 1 : -1;
        applyControl(idx, state.value(idx) + dir * step, true);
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
        if (!boardTabs.isEmpty() && (keyCode == GLFW.GLFW_KEY_LEFT || keyCode == GLFW.GLFW_KEY_RIGHT || keyCode == GLFW.GLFW_KEY_TAB)) {
            int curIdx = -1;
            for (int i = 0; i < boardTabs.size(); i++) {
                if (boardTabs.get(i).unitId == unitId) {
                    curIdx = i;
                    break;
                }
            }
            if (curIdx >= 0) {
                int step = (keyCode == GLFW.GLFW_KEY_LEFT || (keyCode == GLFW.GLFW_KEY_TAB && hasShiftDown())) ? -1 : 1;
                int next = Math.floorMod(curIdx + step, boardTabs.size());
                switchUnit(boardTabs.get(next).unitId);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private static int sliderValueForX(RowLayout row, float mx) {
        float t = Mth.clamp((mx - row.barX) / row.barW, 0f, 1f);
        return Math.round(Mth.lerp(t, row.control.min(), row.control.max()));
    }

    // =========================================================================
    // Rendering: Studio Amp-Sim Hardware Canvas + Parameter Rack + Board Switcher
    // =========================================================================

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Subtle dark studio vignette so the live world & 3D pedalboard remain visible behind!
        g.fill(0, 0, width, height, 0x8607080B);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g, mouseX, mouseY, partialTick);
        PedalSpec spec = resolveSpec();
        PedalState state = resolveState();
        if (spec == null || state == null) return;

        boolean powered = resolvePowered();
        float mx = toLocalX(mouseX);
        float my = toLocalY(mouseY);

        int hoveredControl = draggingControl >= 0 ? draggingControl : knobAt(mx, my);
        if (hoveredControl < 0) {
            RowLayout row = rowAt(mx, my);
            if (row != null) hoveredControl = row.control.index();
        }

        g.pose().pushPose();
        g.pose().translate(originX, originY, 0f);
        g.pose().scale(uiScale, uiScale, 1f);

        drawStompbox(g, spec, state, powered, hoveredControl, mx, my);
        drawStudioRack(g, spec, state, powered, hoveredControl, mx, my);
        if (!boardTabs.isEmpty()) {
            drawBoardSwitcher(g, mx, my);
        }

        g.pose().popPose();
    }

    private void drawStompbox(GuiGraphics g, PedalSpec spec, PedalState state, boolean powered,
                              int activeControl, float mx, float my) {
        int chassis = spec.visuals.caseColor();
        int deck = spec.visuals.faceColor();
        int accent = spec.visuals.accentColor();
        boolean isMt2 = spec.id.equals(PedalRegistry.METAL_ZONE_ID);
        boolean isTuner = spec.id.equals(PedalRegistry.TUNER_ID);
        boolean lit = powered && state.enabled();
        int ledCol = spec.led != null ? spec.led.color() : 0xFF3A30;

        // Ambient cast drop shadow under the stompbox
        drawRoundedRect(g, 5, 7, STOMP_W, CONSOLE_H, 10, 0x66000000);

        // Side 1/4" chrome jack nuts (LEFT = OUT, RIGHT = IN) + Top 9V DC barrel stub
        drawRoundedRect(g, -6, 94, 8, 22, 2, 0xFFB8C0C8);
        drawRoundedRect(g, -4, 96, 5, 18, 1, 0xFF7A828C);
        drawRoundedRect(g, STOMP_W - 2, 94, 8, 22, 2, 0xFFB8C0C8);
        drawRoundedRect(g, STOMP_W - 1, 96, 5, 18, 1, 0xFF7A828C);
        // Top 9V DC jack stub
        drawRoundedRect(g, STOMP_W * 0.5f - 9, -5, 18, 7, 2, 0xFF1D2026);
        drawRoundedRect(g, STOMP_W * 0.5f - 5, -4, 10, 4, 1, powered ? 0xFF3BD46E : 0xFFE84646);

        // Outer die-cast beveled enclosure shell
        drawRoundedRect(g, 0, 0, STOMP_W, CONSOLE_H, 10, argb(255, shade(chassis, 0.55f)));
        drawRoundedRect(g, 2, 2, STOMP_W - 4, CONSOLE_H - 4, 9, argb(255, chassis));
        // Subtle top metallic bevel rim highlight
        drawRoundedRect(g, 3, 2.5f, STOMP_W - 6, 3, 2, argb(70, shade(chassis, 1.55f)));
        // Subtle brushed horizontal metallic sheen lines on upper chassis
        for (int y = 98; y < 126; y += 3) {
            fillRect(g, 6, y, STOMP_W - 6, y + 1, argb(18, 0xFFFFFF));
        }

        // Recessed upper control deck
        drawRoundedRect(g, 9, 10, STOMP_W - 18, 86, 6, argb(255, shade(chassis, 0.48f)));
        drawRoundedRect(g, 11, 12, STOMP_W - 22, 82, 5, argb(255, isMt2 ? 0x26292E : deck));
        // Hairline bezel border inside control deck
        drawRectOutline(g, 11, 12, STOMP_W - 22, 82, 1f, argb(55, 0xFFFFFF));

        // CHECK label + Glowing Jewel LED
        float ledX = STOMP_W * 0.5f;
        float ledY = 20.5f;
        drawScaledCentered(g, "CHECK", ledX, 13.5f, 0.62f, isTuner ? 0xFF8C92A0 : 0xFFB8BDC8);
        if (lit) {
            // Soft multi-layer radial LED glow halo!
            drawDisc(g, ledX, ledY, 10.5f, argb(32, ledCol));
            drawDisc(g, ledX, ledY, 7.0f, argb(65, ledCol));
        }
        drawDisc(g, ledX, ledY, 4.4f, 0xFF14161A);
        drawDisc(g, ledX, ledY, 3.3f, lit ? argb(255, ledCol) : argb(255, shade(ledCol, 0.26f)));
        if (lit) {
            drawDisc(g, ledX - 0.9f, ledY - 0.9f, 1.2f, 0xCCFFFFFF);
        }

        // Either Live Chromatic Tuner OLED Display OR Interactive Rotary Knobs!
        if (isTuner) {
            drawTunerDisplay(g, state, powered);
        } else {
            for (KnobLayout kl : knobLayouts) {
                drawRotaryKnob(g, spec, state, kl, activeControl, accent, isMt2);
            }
        }

        // Middle Nameplate Strip (← OUTPUT / Model Name / INPUT ←)
        int inkCol = isTuner ? 0xFF1E2028 : argb(255, accent);
        drawScaledText(g, "← OUT", 12, 101, 0.72f, inkCol);
        drawScaledRightText(g, "IN ←", STOMP_W - 12, 101, 0.72f, inkCol);
        String[] branding = pedalBranding(spec);
        drawScaledCentered(g, branding[0], STOMP_W * 0.5f, 109f, isMt2 ? 1.12f : 1.04f, inkCol);
        if (!branding[1].isEmpty()) {
            drawScaledRightText(g, branding[1], STOMP_W - 14, 118.5f, 0.76f, inkCol);
        }

        // Interactive Rubber Stomp Footswitch Treadle (presses smoothly when clicked!)
        float pressPx = stompPressOffset();
        boolean treadHover = spec.hasFootSwitch() && treadleRect.contains(mx, my);
        float tx = treadleRect.x, ty = treadleRect.y + pressPx, tw = treadleRect.w, th = treadleRect.h;

        // Recessed hinge cavity
        drawRoundedRect(g, tx - 3, treadleRect.y - 3, tw + 6, th + 7, 7, argb(255, shade(chassis, 0.42f)));
        // Treadle aluminum rim
        drawRoundedRect(g, tx - 1, ty - 1, tw + 2, th + 2, 6, treadHover ? argb(255, shade(chassis, 1.35f)) : argb(255, shade(chassis, 0.88f)));
        // Vulcanized dark rubber stomp pad
        drawRoundedRect(g, tx + 2, ty + 2, tw - 4, th - 4, 5, treadHover ? 0xFF1E2026 : 0xFF15171C);
        drawRectOutline(g, tx + 4, ty + 4, tw - 8, th - 8, 1f, treadHover ? 0x55FFFFFF : 0x26FFFFFF);

        // Embossed brand & tactile grip ribs on rubber pad
        String emblem = isMt2 ? "BOSS" : "CMS AUDIO";
        drawScaledCentered(g, emblem, tx + tw * 0.5f, ty + 14f, 1.05f, treadHover ? 0xFF565B68 : 0xFF3B3F4A);
        for (int r = 0; r < 5; r++) {
            float ry = ty + 34f + r * 6.5f;
            fillRect(g, tx + 14, ry, tx + tw - 14, ry + 1.5f, 0xFF0E1014);
            fillRect(g, tx + 14, ry + 1.5f, tx + tw - 14, ry + 2.5f, 0x1AFFFFFF);
        }
        // Subtle "CLICK / SPACE" status pill on treadle bottom
        String stompHint = state.enabled() ? "● ON" : "○ BYPASS";
        drawScaledCentered(g, stompHint, tx + tw * 0.5f, ty + th - 10f, 0.68f,
                lit ? 0xFF5CE68A : (treadHover ? 0xFFD0D5E0 : 0xFF6B7180));

        // Classic front chrome thumbscrew at bottom center
        drawRoundedRect(g, STOMP_W * 0.5f - 10, CONSOLE_H - 4, 20, 6, 2, 0xFF282B32);
        for (int sx = -7; sx <= 7; sx += 3) {
            fillRect(g, STOMP_W * 0.5f + sx, CONSOLE_H - 3.5f, STOMP_W * 0.5f + sx + 1.2f, CONSOLE_H + 1.5f, 0xFF585E6A);
        }
    }

    private void drawRotaryKnob(GuiGraphics g, PedalSpec spec, PedalState state, KnobLayout kl,
                                int activeControl, int accentRgb, boolean isMt2) {
        int accentCol = isMt2 ? 0xFFF9892C : argb(255, brightenAccent(accentRgb));

        if (kl.concentric()) {
            ControlSpec outer = kl.fullOrOuter;
            ControlSpec inner = kl.inner;
            boolean outerActive = activeControl == outer.index();
            boolean innerActive = activeControl == inner.index();

            // Outer 270° collar arc (blue-silver / accent)
            drawValueArc(g, kl.cx, kl.cy, kl.outerR + 2.0f, kl.outerR + 4.0f, outer, state.value(outer.index()),
                    outerActive ? 0xFFFFB259 : 0xFF8EB8E5);

            // Outer knurled potentiometer skirt
            drawDisc(g, kl.cx + 0.8f, kl.cy + 1.6f, kl.outerR + 0.4f, 0x80000000);
            drawDisc(g, kl.cx, kl.cy, kl.outerR, outerActive ? 0xFF424752 : 0xFF2B2E36);
            drawRingArc(g, kl.cx, kl.cy, kl.outerR - 1.2f, kl.outerR, 0, 360, 32,
                    outerActive ? 0xFFE6A24C : 0xFF525866);
            drawKnobPointer(g, kl.cx, kl.cy, kl.innerR + 1.2f, kl.outerR - 1.2f, outer, state.value(outer.index()),
                    1.8f, outerActive ? 0xFFFFD580 : 0xFFCBD4E0);

            // Inner stacked potentiometer cap
            drawDisc(g, kl.cx + 0.5f, kl.cy + 1.1f, kl.innerR + 0.5f, 0x95000000);
            drawDisc(g, kl.cx, kl.cy, kl.innerR, innerActive ? 0xFF343842 : 0xFF1A1C22);
            drawRingArc(g, kl.cx, kl.cy, kl.innerR - 1.0f, kl.innerR, 0, 360, 24,
                    innerActive ? accentCol : 0xFF464B57);
            drawKnobPointer(g, kl.cx, kl.cy, 2.2f, kl.innerR - 1.5f, inner, state.value(inner.index()),
                    1.6f, innerActive ? 0xFFFFFFFF : 0xFFEAEAE4);

            // Compact dual label under shaft
            drawScaledCentered(g, shortControlTag(spec, inner), kl.cx, kl.cy + kl.outerR + 5.8f, 0.56f,
                    innerActive ? 0xFFFFFFFF : 0xFFD0D4DC);
            drawScaledCentered(g, shortControlTag(spec, outer), kl.cx, kl.cy + kl.outerR + 11.8f, 0.54f,
                    outerActive ? 0xFFFFC066 : 0xFF8C96A8);
        } else if (kl.fullOrOuter != null) {
            ControlSpec ctrl = kl.fullOrOuter;
            boolean active = activeControl == ctrl.index();
            int val = state.value(ctrl.index());

            // 270° radial scale ticks + glowing progress collar arc
            drawScaleTicks(g, kl.cx, kl.cy, kl.outerR + 2.2f, kl.outerR + 4.6f, 0x66C8CED8);
            drawValueArc(g, kl.cx, kl.cy, kl.outerR + 1.8f, kl.outerR + 3.8f, ctrl, val,
                    active ? 0xFFFFFFFF : accentCol);

            // 3D-shaded potentiometer skirt & cap
            drawDisc(g, kl.cx + 0.9f, kl.cy + 1.8f, kl.outerR + 0.5f, 0x88000000);
            drawDisc(g, kl.cx, kl.cy, kl.outerR, active ? 0xFF353944 : 0xFF22252C);
            drawRingArc(g, kl.cx, kl.cy, kl.outerR - 1.4f, kl.outerR, 0, 360, 28,
                    active ? accentCol : 0xFF474C59);
            drawDisc(g, kl.cx, kl.cy, kl.outerR * 0.72f, active ? 0xFF282C34 : 0xFF191B21);

            // Crisp rotating pointer line
            drawKnobPointer(g, kl.cx, kl.cy, 2.5f, kl.outerR - 1.5f, ctrl, val,
                    1.9f, active ? 0xFFFFFFFF : 0xFFEDEBE2);

            // Crisp silkscreen label below knob
            drawScaledCentered(g, shortControlTag(spec, ctrl), kl.cx, kl.cy + kl.outerR + 6.5f, 0.62f,
                    active ? 0xFFFFFFFF : 0xFFD0D4DD);
        }
    }

    private void drawTunerDisplay(GuiGraphics g, PedalState state, boolean powered) {
        float sx = 16f, sy = 28f, sw = STOMP_W - 32f, sh = 60f;
        drawRoundedRect(g, sx, sy, sw, sh, 4, 0xFF07090D);
        drawRectOutline(g, sx, sy, sw, sh, 1f, 0xFF252A34);

        var reading = PedalClientState.tunerReading(pos.asLong(), unitId);
        int activeBar = -1;
        if (powered && reading != null) {
            activeBar = Math.clamp(Math.round(5f + reading.cents() / 8f), 0, 10);
        }

        // 11-segment studio chromatic LED bar
        float barStart = sx + 10f;
        float pitch = (sw - 20f) / 11f;
        for (int i = 0; i < 11; i++) {
            boolean center = i == 5;
            boolean on = powered && (i == activeBar || (reading == null && center && state.enabled()));
            float bx = barStart + i * pitch + 1.5f;
            float bw = pitch - 3f;
            float bh = center ? 11f : 8f;
            float by = sy + 8f + (11f - bh) * 0.5f;
            int col = on ? (center ? 0xFF3BFF78 : (Math.abs(i - 5) <= 2 ? 0xFFFFC440 : 0xFFFF463D))
                    : (center ? 0xFF12281A : 0xFF261214);
            fillRect(g, bx, by, bx + bw, by + bh, col);
        }

        if (!powered) {
            drawScaledCentered(g, "NO 9V DC", sx + sw * 0.5f, sy + 34f, 0.9f, 0xFFE84646);
            return;
        }

        String note = reading != null ? NOTE_NAMES[Math.floorMod(reading.midiNote(), 12)] : "--";
        boolean inTune = reading != null && Math.abs(reading.cents()) <= 6f;
        int noteCol = reading == null ? 0xFF424A59 : (inTune ? 0xFF4BFF84 : 0xFFFF5A4A);
        drawScaledCentered(g, note, sx + sw * 0.5f, sy + 24f, 2.3f, noteCol);

        String sub = reading == null
                ? Component.translatable("pedalboard.create_media_systems.ui.no_signal").getString()
                : inTune ? Component.translatable("pedalboard.create_media_systems.ui.in_tune").getString()
                : String.format(Locale.ROOT, "%+.1f ¢", reading.cents());
        drawScaledCentered(g, sub, sx + sw * 0.5f, sy + 49f, 0.72f, inTune ? 0xFF4BFF84 : 0xFF9EA6B6);
    }

    private void drawStudioRack(GuiGraphics g, PedalSpec spec, PedalState state, boolean powered,
                                int activeControl, float mx, float my) {
        float rx = STOMP_W + GAP;
        int accent = spec.id.equals(PedalRegistry.METAL_ZONE_ID) ? 0xFFF9892C
                : spec.id.equals(PedalRegistry.TUNER_ID) ? 0xFF4BFF84
                : argb(255, brightenAccent(spec.visuals.accentColor()));

        // Cast shadow + sleek dark brushed studio rack chassis
        drawRoundedRect(g, rx + 4, 6, RACK_W, CONSOLE_H, 8, 0x60000000);
        drawRoundedRect(g, rx, 0, RACK_W, CONSOLE_H, 8, 0xFF282C36);
        drawRoundedRect(g, rx + 1.5f, 1.5f, RACK_W - 3, CONSOLE_H - 3, 7, 0xFF13151B);
        // Top hardware accent stripe matching the pedal
        drawRoundedRect(g, rx + 8, 2.5f, RACK_W - 16, 2.5f, 1, argb(230, spec.visuals.caseColor() == 0x191A1D ? 0xF9892C : spec.visuals.caseColor()));

        // Header: Localized Pedal Name + Status Pills
        String titleStr = font.plainSubstrByWidth(spec.displayName().getString(), (int) (RACK_W - 22));
        g.flush();
        g.drawString(font, titleStr, Math.round(rx + 10), 10, 0xFFF2F4F8, false);
        g.flush();

        // Status badges row (ACTIVE / BYPASSED + 9V DC status)
        boolean active = powered && state.enabled();
        String stateTxt = Component.translatable(active
                ? "pedalboard.create_media_systems.ui.active"
                : "pedalboard.create_media_systems.ui.bypassed").getString();
        drawBadge(g, rx + 10, 23, stateTxt, active ? 0xFF1B3A26 : 0xFF23262F, active ? 0xFF58F088 : 0xFF8C93A4);

        if (spec.requiresPower && unitId >= 0) {
            String pwrTxt = Component.translatable(powered
                    ? "pedalboard.create_media_systems.ui.dc_ok"
                    : "pedalboard.create_media_systems.ui.no_power").getString();
            float px = rx + RACK_W - 10 - (font.width(pwrTxt) * 0.72f + 10);
            drawBadge(g, px, 23, pwrTxt, powered ? 0xFF172C38 : 0xFF42181B, powered ? 0xFF6CD6FF : 0xFFFF6860);
        }

        // Divider rule
        fillRect(g, rx + 10, 36.5f, rx + RACK_W - 10, 37.5f, 0xFF252933);

        // Parameter rows (or Tuner status card if 0 knobs)
        if (rowLayouts.isEmpty()) {
            drawTunerRackInfo(g, rx, state, powered);
        } else {
            for (RowLayout rl : rowLayouts) {
                ControlSpec c = rl.control;
                int val = state.value(c.index());
                boolean isAct = activeControl == c.index();
                boolean bipolar = isBipolar(c);

                if (isAct) {
                    drawRoundedRect(g, rl.x, rl.y, rl.w, rl.h, 3, 0xFF1E222D);
                    drawRectOutline(g, rl.x, rl.y, rl.w, rl.h, 0.8f, argb(120, accent));
                }

                String name = spec.controlLabel(c).getString();
                String readout = c.readout().apply(val);
                drawScaledText(g, name, rl.x + 4, rl.y + 3f, 0.78f, isAct ? 0xFFFFFFFF : 0xFFB8C0CE);
                drawScaledRightText(g, readout, rl.x + rl.w - 4, rl.y + 3f, 0.78f, isAct ? accent : 0xFFE2E6EE);

                // Horizontal interactive DAW slider bar
                drawRoundedRect(g, rl.barX, rl.barY, rl.barW, rl.barH, 2, 0xFF0B0C10);
                float t = c.normalized(val);
                int barCol = isAct ? 0xFFFFFFFF : accent;
                if (bipolar) {
                    float midX = rl.barX + rl.barW * 0.5f;
                    float curX = rl.barX + rl.barW * t;
                    float x0 = Math.min(midX, curX), x1 = Math.max(midX, curX);
                    if (x1 - x0 > 0.5f) {
                        fillRect(g, x0, rl.barY + 0.5f, x1, rl.barY + rl.barH - 0.5f, barCol);
                    }
                    // Center detent tick
                    fillRect(g, midX - 0.5f, rl.barY - 1f, midX + 0.5f, rl.barY + rl.barH + 1f, 0xAAFFFFFF);
                } else {
                    float fillW = rl.barW * t;
                    if (fillW > 0.5f) {
                        drawRoundedRect(g, rl.barX, rl.barY + 0.5f, fillW, rl.barH - 1f, 1.5f, barCol);
                    }
                }
                // Slider thumb pip
                float thumbX = rl.barX + rl.barW * t;
                drawDisc(g, thumbX, rl.barY + rl.barH * 0.5f, isAct ? 3.2f : 2.3f, isAct ? 0xFFFFFFFF : 0xFFDCE2EC);
            }
        }

        // Bottom Buttons: Stomp (Space) & Reset
        if (spec.hasFootSwitch()) {
            boolean hov = stompBtnRect.contains(mx, my);
            int bg = active ? (hov ? 0xFF285C3A : 0xFF1F472D) : (hov ? 0xFF2B303C : 0xFF1E222B);
            int border = active ? 0xFF4EE07F : (hov ? 0xFF60687C : 0xFF343A48);
            drawRoundedRect(g, stompBtnRect.x, stompBtnRect.y, stompBtnRect.w, stompBtnRect.h, 4, bg);
            drawRectOutline(g, stompBtnRect.x, stompBtnRect.y, stompBtnRect.w, stompBtnRect.h, 1f, border);
            String lbl = Component.translatable("pedalboard.create_media_systems.ui.stomp").getString();
            drawScaledCentered(g, lbl, stompBtnRect.x + stompBtnRect.w * 0.5f, stompBtnRect.y + 5.5f, 0.78f,
                    active ? 0xFFE8FFF0 : 0xFFD0D5E0);
        }

        if (!spec.controls.isEmpty()) {
            boolean anyDiff = hasModifiedControls(spec, state);
            boolean hov = anyDiff && resetBtnRect.contains(mx, my);
            int bg = hov ? 0xFF33262A : 0xFF1B1E26;
            int border = hov ? 0xFFE87070 : (anyDiff ? 0xFF3C4252 : 0xFF232732);
            drawRoundedRect(g, resetBtnRect.x, resetBtnRect.y, resetBtnRect.w, resetBtnRect.h, 4, bg);
            drawRectOutline(g, resetBtnRect.x, resetBtnRect.y, resetBtnRect.w, resetBtnRect.h, 1f, border);
            String lbl = Component.translatable("pedalboard.create_media_systems.ui.reset").getString();
            drawScaledCentered(g, lbl, resetBtnRect.x + resetBtnRect.w * 0.5f, resetBtnRect.y + 5.5f, 0.78f,
                    anyDiff ? 0xFFE6E9F0 : 0xFF5A6070);
        }

        // Subtle single-line DAW control hint footer
        String hint = Component.translatable("pedalboard.create_media_systems.ui.controls_hint").getString();
        drawScaledCentered(g, hint, rx + RACK_W * 0.5f, CONSOLE_H - 12f, 0.62f, 0xFF6F7788);
    }

    private void drawTunerRackInfo(GuiGraphics g, float rx, PedalState state, boolean powered) {
        drawRoundedRect(g, rx + 10, 48, RACK_W - 20, 74, 5, 0xFF0D0F14);
        drawRectOutline(g, rx + 10, 48, RACK_W - 20, 74, 1f, 0xFF242935);
        String mode = Component.translatable(state.enabled()
                ? "pedalboard.create_media_systems.ui.tuner_muted"
                : "pedalboard.create_media_systems.ui.tuner_pass").getString();
        drawScaledCentered(g, mode, rx + RACK_W * 0.5f, 62f, 0.78f, state.enabled() ? 0xFFFFB250 : 0xFF58E888);

        var reading = PedalClientState.tunerReading(pos.asLong(), unitId);
        if (powered && reading != null) {
            String note = NOTE_NAMES[Math.floorMod(reading.midiNote(), 12)] + (reading.midiNote() / 12 - 1);
            String info = String.format(Locale.ROOT, "%s   (%+.1f ¢)", note, reading.cents());
            drawScaledCentered(g, info, rx + RACK_W * 0.5f, 84f, 1.05f,
                    Math.abs(reading.cents()) <= 6f ? 0xFF4BFF84 : 0xFFFFD060);
        } else {
            String idle = Component.translatable("pedalboard.create_media_systems.ui.no_signal").getString();
            drawScaledCentered(g, idle, rx + RACK_W * 0.5f, 86f, 0.80f, 0xFF646C7E);
        }
    }

    private void drawBoardSwitcher(GuiGraphics g, float mx, float my) {
        Level level = minecraft != null ? minecraft.level : null;
        PedalboardBlockEntity board = level != null && level.getBlockEntity(pos) instanceof PedalboardBlockEntity b ? b : null;
        for (BoardTab tab : boardTabs) {
            boolean selected = tab.unitId == unitId;
            boolean hov = tab.contains(mx, my);
            int bg = selected ? 0xFF202532 : (hov ? 0xFF1A1E28 : 0xE6111319);
            int border = selected ? argb(255, brightenAccent(tab.spec.visuals.accentColor())) : (hov ? 0xFF485064 : 0xFF262B36);
            drawRoundedRect(g, tab.x, tab.y, tab.w, tab.h, 5, bg);
            drawRectOutline(g, tab.x, tab.y, tab.w, tab.h, selected ? 1.2f : 0.8f, border);

            // Color bar representing the pedal's physical enclosure
            drawRoundedRect(g, tab.x + 3, tab.y + 4, 3.5f, tab.h - 8, 1.5f, argb(255, tab.spec.visuals.caseColor()));

            // Tiny live LED indicator dot
            boolean enabled = true, powered = true;
            if (board != null) {
                MountedPedal mp = board.pedal(tab.unitId);
                if (mp != null) enabled = mp.state().enabled();
                powered = board.isUnitPowered(tab.unitId);
            }
            int ledDot = (enabled && powered) ? argb(255, tab.spec.led != null ? tab.spec.led.color() : 0x4BFF84) : 0xFF3E434F;
            drawDisc(g, tab.x + tab.w - 8, tab.y + tab.h * 0.5f, 2.5f, ledDot);

            String label = font.plainSubstrByWidth(tab.spec.displayName().getString(), (int) ((tab.w - 22) / 0.72f));
            drawScaledText(g, label, tab.x + 10, tab.y + 8.5f, 0.72f, selected ? 0xFFFFFFFF : 0xFFA6AEBE);
        }
    }

    // =========================================================================
    // Smooth GPU Vector Drawing Helpers (RenderType.gui())
    // =========================================================================

    private void drawValueArc(GuiGraphics g, float cx, float cy, float rIn, float rOut,
                              ControlSpec ctrl, int value, int argbCol) {
        // Dim background track from 135° to 405° (270° total)
        drawRingArc(g, cx, cy, rIn, rOut, 135f, 405f, 28, 0x5506080C);
        float t = ctrl.normalized(value);
        float curDeg = 135f + 270f * t;
        if (isBipolar(ctrl)) {
            float midDeg = 270f;
            if (Math.abs(curDeg - midDeg) > 1.0f) {
                drawRingArc(g, cx, cy, rIn, rOut, Math.min(midDeg, curDeg), Math.max(midDeg, curDeg), 20, argbCol);
            }
        } else if (curDeg > 136f) {
            drawRingArc(g, cx, cy, rIn, rOut, 135f, curDeg, 24, argbCol);
        }
    }

    private void drawScaleTicks(GuiGraphics g, float cx, float cy, float r0, float r1, int argbCol) {
        for (int i = 0; i <= 10; i++) {
            float deg = 135f + i * 27f;
            float rad = deg * Mth.DEG_TO_RAD;
            float cos = Mth.cos(rad), sin = Mth.sin(rad);
            float halfW = (i == 0 || i == 5 || i == 10) ? 0.65f : 0.40f;
            drawThickLine(g, cx + cos * r0, cy + sin * r0, cx + cos * r1, cy + sin * r1, halfW, argbCol);
        }
    }

    private void drawKnobPointer(GuiGraphics g, float cx, float cy, float rStart, float rEnd,
                                 ControlSpec ctrl, int value, float width, int argbCol) {
        float deg = 135f + 270f * ctrl.normalized(value);
        float rad = deg * Mth.DEG_TO_RAD;
        float cos = Mth.cos(rad), sin = Mth.sin(rad);
        drawThickLine(g, cx + cos * rStart, cy + sin * rStart, cx + cos * rEnd, cy + sin * rEnd, width * 0.5f, argbCol);
    }

    private static void drawDisc(GuiGraphics g, float cx, float cy, float radius, int argb) {
        drawRingArc(g, cx, cy, 0f, radius, 0f, 360f, 28, argb);
    }

    private static void drawRingArc(GuiGraphics g, float cx, float cy, float rIn, float rOut,
                                    float startDeg, float endDeg, int segments, int argb) {
        if (endDeg <= startDeg || rOut <= 0f) return;
        int a = (argb >>> 24) & 255, r = (argb >>> 16) & 255, gr = (argb >>> 8) & 255, b = argb & 255;
        Matrix4f mat = g.pose().last().pose();
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        for (int i = 0; i < segments; i++) {
            float a0 = Mth.lerp(i / (float) segments, startDeg, endDeg) * Mth.DEG_TO_RAD;
            float a1 = Mth.lerp((i + 1) / (float) segments, startDeg, endDeg) * Mth.DEG_TO_RAD;
            float c0 = Mth.cos(a0), s0 = Mth.sin(a0);
            float c1 = Mth.cos(a1), s1 = Mth.sin(a1);
            // Front-facing winding matching GuiGraphics.fill (negative signed 2D area in +Y-down screen space)
            vc.addVertex(mat, cx + c0 * rOut, cy + s0 * rOut, 0f).setColor(r, gr, b, a);
            vc.addVertex(mat, cx + c0 * rIn, cy + s0 * rIn, 0f).setColor(r, gr, b, a);
            vc.addVertex(mat, cx + c1 * rIn, cy + s1 * rIn, 0f).setColor(r, gr, b, a);
            vc.addVertex(mat, cx + c1 * rOut, cy + s1 * rOut, 0f).setColor(r, gr, b, a);
        }
    }

    private static void drawThickLine(GuiGraphics g, float ax, float ay, float bx, float by, float halfW, int argb) {
        float dx = bx - ax, dy = by - ay;
        float len = (float) Math.hypot(dx, dy);
        if (len < 1e-4f) return;
        float nx = (-dy / len) * halfW;
        float ny = (dx / len) * halfW;
        int a = (argb >>> 24) & 255, r = (argb >>> 16) & 255, gr = (argb >>> 8) & 255, b = argb & 255;
        Matrix4f mat = g.pose().last().pose();
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        vc.addVertex(mat, ax - nx, ay - ny, 0f).setColor(r, gr, b, a);
        vc.addVertex(mat, ax + nx, ay + ny, 0f).setColor(r, gr, b, a);
        vc.addVertex(mat, bx + nx, by + ny, 0f).setColor(r, gr, b, a);
        vc.addVertex(mat, bx - nx, by - ny, 0f).setColor(r, gr, b, a);
    }

    private static void fillRect(GuiGraphics g, float x0, float y0, float x1, float y1, int argb) {
        int a = (argb >>> 24) & 255, r = (argb >>> 16) & 255, gr = (argb >>> 8) & 255, b = argb & 255;
        Matrix4f mat = g.pose().last().pose();
        VertexConsumer vc = g.bufferSource().getBuffer(RenderType.gui());
        vc.addVertex(mat, x0, y0, 0f).setColor(r, gr, b, a);
        vc.addVertex(mat, x0, y1, 0f).setColor(r, gr, b, a);
        vc.addVertex(mat, x1, y1, 0f).setColor(r, gr, b, a);
        vc.addVertex(mat, x1, y0, 0f).setColor(r, gr, b, a);
    }

    private static void drawRoundedRect(GuiGraphics g, float x, float y, float w, float h, float rad, int argb) {
        float r = Math.min(rad, Math.min(w, h) * 0.5f);
        if (r <= 0.5f) {
            fillRect(g, x, y, x + w, y + h, argb);
            return;
        }
        fillRect(g, x + r, y, x + w - r, y + h, argb);
        fillRect(g, x, y + r, x + r, y + h - r, argb);
        fillRect(g, x + w - r, y + r, x + w, y + h - r, argb);
        drawRingArc(g, x + r, y + r, 0, r, 180, 270, 8, argb);
        drawRingArc(g, x + w - r, y + r, 0, r, 270, 360, 8, argb);
        drawRingArc(g, x + w - r, y + h - r, 0, r, 0, 90, 8, argb);
        drawRingArc(g, x + r, y + h - r, 0, r, 90, 180, 8, argb);
    }

    private static void drawRectOutline(GuiGraphics g, float x, float y, float w, float h, float t, int argb) {
        fillRect(g, x, y, x + w, y + t, argb);
        fillRect(g, x, y + h - t, x + w, y + h, argb);
        fillRect(g, x, y + t, x + t, y + h - t, argb);
        fillRect(g, x + w - t, y + t, x + w, y + h - t, argb);
    }

    private void drawBadge(GuiGraphics g, float x, float y, String text, int bg, int fg) {
        float tw = font.width(text) * 0.72f;
        drawRoundedRect(g, x, y, tw + 10f, 11f, 3f, bg);
        drawScaledText(g, text, x + 5f, y + 2.5f, 0.72f, fg);
    }

    private void drawScaledText(GuiGraphics g, String text, float x, float y, float scale, int color) {
        // Flush pending RenderType.gui() vector batches first so text always draws strictly in painter's order!
        g.flush();
        g.pose().pushPose();
        g.pose().translate(x, y, 0f);
        g.pose().scale(scale, scale, 1f);
        g.drawString(font, text, 0, 0, color, false);
        g.flush();
        g.pose().popPose();
    }

    private void drawScaledCentered(GuiGraphics g, String text, float cx, float y, float scale, int color) {
        float w = font.width(text) * scale;
        drawScaledText(g, text, cx - w * 0.5f, y, scale, color);
    }

    private void drawScaledRightText(GuiGraphics g, String text, float rightX, float y, float scale, int color) {
        float w = font.width(text) * scale;
        drawScaledText(g, text, rightX - w, y, scale, color);
    }

    private float stompPressOffset() {
        if (localStompPressNanos == 0L) return 0f;
        double elapsed = (System.nanoTime() - localStompPressNanos) / 1e9;
        if (elapsed > 0.16) return 0f;
        float travel = Mth.clamp((float) Math.min(elapsed / 0.035, (0.16 - elapsed) / 0.125), 0f, 1f);
        return 2.2f * travel * travel * (3f - 2f * travel);
    }

    private static boolean isBipolar(ControlSpec ctrl) {
        return ctrl.readout().apply(ctrl.min()).startsWith("-");
    }

    private static boolean hasModifiedControls(PedalSpec spec, PedalState state) {
        for (ControlSpec c : spec.controls) {
            if (state.value(c.index()) != c.defaultValue()) return true;
        }
        return false;
    }

    private static String shortControlTag(PedalSpec spec, ControlSpec ctrl) {
        String s = ctrl.name().toUpperCase(Locale.ROOT).replace('_', ' ');
        return switch (ctrl.name()) {
            case "mid_freq" -> "M.FREQ";
            case "middle" -> "MID";
            case "sustain" -> "SUST";
            case "attack" -> "ATK";
            default -> s.length() <= 6 ? s : spec.controlLabel(ctrl).getString();
        };
    }

    private static String[] pedalBranding(PedalSpec spec) {
        String path = spec.id.getPath();
        return switch (path) {
            case "boss_mt_2" -> new String[]{"Metal Zone", "MT-2"};
            case "auto_wah_pedal" -> new String[]{"Dynamic Wah", "AW-3"};
            case "auto_tremolo_pedal" -> new String[]{"Tremolo", "TR-2"};
            case "auto_chorus_pedal" -> new String[]{"Super Chorus", "CH-1"};
            case "auto_compressor_pedal" -> new String[]{"Compressor", "CS-3"};
            case "pedal_tuner" -> new String[]{"Chromatic Tuner", "TU-3"};
            default -> new String[]{spec.displayName().getString(), ""};
        };
    }

    private static int argb(int a, int rgb) {
        return ((a & 255) << 24) | (rgb & 0xFFFFFF);
    }

    private static int shade(int rgb, float factor) {
        int r = Math.clamp(Math.round(((rgb >> 16) & 255) * factor), 0, 255);
        int g = Math.clamp(Math.round(((rgb >> 8) & 255) * factor), 0, 255);
        int b = Math.clamp(Math.round((rgb & 255) * factor), 0, 255);
        return (r << 16) | (g << 8) | b;
    }

    private static int brightenAccent(int rgb) {
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        if (r + g + b < 240) {
            return shade(rgb, 1.85f);
        }
        return rgb;
    }
}
