package org.haruyq.createmediasystems.bench;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.api.lighting.client.SceneLights;
import org.haruyq.createmediasystems.blocks.display.DisplayBlock;
import org.haruyq.createmediasystems.blocks.display.DisplayFeature;
import org.haruyq.createmediasystems.blocks.display.DisplayLightBenchBridge;
import org.haruyq.createmediasystems.lighting.ConsoleLayout;
import org.haruyq.createmediasystems.lighting.LightingBenchBridge;
import org.haruyq.createmediasystems.lighting.LightingConsoleBlock;
import org.haruyq.createmediasystems.lighting.LightingFeature;
import org.haruyq.createmediasystems.lighting.LightingSettings;
import org.haruyq.createmediasystems.lighting.StageLightBlock;
import org.haruyq.createmediasystems.lighting.scene.SceneLightEngine;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL33;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.slf4j.Logger;

/**
 * Automated real-client A/B benchmark runner for CMS lighting optimization phases.
 * Active only when run via {@code runBenchClient} with {@code -Dcms.bench.out}.
 */
@EventBusSubscriber(modid = CreateMediaSystems.MOD_ID, value = Dist.CLIENT)
public final class LightingBenchRunner {
    private static final Logger LOG = LogUtils.getLogger();
    private static final String LABEL = System.getProperty("cms.bench.label", "");
    private static final String OUT_PROP = System.getProperty("cms.bench.out", "");
    private static final String SCENARIOS_PROP = System.getProperty("cms.bench.scenarios", "");
    private static final String WORLD_SRC_PROP = System.getProperty("cms.bench.worldSrc", "");
    private static final boolean ENABLED = !OUT_PROP.isBlank();

    private static final int WARMUP_FRAMES = 45;
    private static final int MEASURE_FRAMES = 180;
    private static final int MAX_SETTLE_TICKS = 240; // 12s safety cap
    private static final int GPU_RING = 6;
    private static final int WINDOW_W = Integer.parseInt(System.getProperty("cms.bench.width", "1280"));
    private static final int WINDOW_H = Integer.parseInt(System.getProperty("cms.bench.height", "720"));

    private enum State {
        IDLE, LAUNCHING_WORLD, WAIT_WORLD, BUILDING_WORLD, WAIT_BUILD,
        START_SCENARIO, WAIT_CHUNKS, WAIT_SETTLE, WARMUP, MEASURE, SCREENSHOT, DONE
    }

    private record CameraPose(double x, double y, double z, float yaw, float pitch) {}

    private record Scenario(
            String id,
            CameraPose camera,
            List<BlockPos> displayAnchors,
            ResourceLocation displayTexture,
            boolean expectStageLights,
            boolean expectDisplays,
            boolean expectSceneLights,
            int expectedLights,
            GameType gameMode,
            int renderDistance,
            boolean fastGraphics
    ) {
        Scenario(String id, CameraPose camera, List<BlockPos> displayAnchors, ResourceLocation displayTexture,
                 boolean expectStageLights, boolean expectDisplays, boolean expectSceneLights, int expectedLights) {
            this(id, camera, displayAnchors, displayTexture, expectStageLights, expectDisplays, expectSceneLights,
                    expectedLights, GameType.SPECTATOR, 8, false);
        }
    }

    private static final List<SceneLights.Handle> activeSceneHandles = new ArrayList<>();
    private static final List<SceneLights.Handle> switchCeilingHandles = new ArrayList<>();
    private static final List<SceneLights.Handle> switchPanelHandles = new ArrayList<>();
    private static long switchStartNs;
    private static boolean switchWaitingRebake;
    private static double switchRebake1Ms = -1;
    private static double switchRebake2Ms = -1;
    private static int switchPhase;

    private static State state = State.IDLE;
    private static boolean worldLaunched;
    private static volatile boolean worldBuilt;
    private static final List<Scenario> scenarios = new ArrayList<>();
    private static int scenarioIndex = -1;
    private static Scenario current;
    private static int waitTicks;
    private static int settleTicks;
    private static long settleStartNs;
    private static double settleMs;
    private static int frameCount;
    private static long lastFrameNs;
    private static long framePreNs;
    private static long afterEntitiesNs;
    private static long afterBeNs;
    private static long afterDisplayNs;
    private static long afterTripwireNs;
    private static long framePostNs;
    private static long cpuBeStartNs;
    private static double lastCpuLightingMs;

    private static final List<Double> wallFrameSamples = new ArrayList<>(MEASURE_FRAMES);
    private static final List<Double> gpuFrameSamples = new ArrayList<>(MEASURE_FRAMES);
    private static final List<Double> gpuLightSamples = new ArrayList<>(MEASURE_FRAMES);
    private static final List<Double> gpuPostEntitySamples = new ArrayList<>(MEASURE_FRAMES);
    private static final List<Double> cpuLightSamples = new ArrayList<>(MEASURE_FRAMES);
    private static final List<Double> cpuPreEntSamples = new ArrayList<>(MEASURE_FRAMES);
    private static final List<Double> cpuBeOnlySamples = new ArrayList<>(MEASURE_FRAMES);
    private static final List<Double> cpuDisplayOnlySamples = new ArrayList<>(MEASURE_FRAMES);
    private static final List<Double> cpuPostDispSamples = new ArrayList<>(MEASURE_FRAMES);
    private static final List<Double> cpuPostTripSamples = new ArrayList<>(MEASURE_FRAMES);
    private static final List<Double> cpuSwapSamples = new ArrayList<>(MEASURE_FRAMES);
    private static final List<Double> gpuDisplayElapsedSamples = new ArrayList<>(MEASURE_FRAMES);
    private static final int[] qDisplayElapsed = new int[GPU_RING];
    private static final boolean[] qDisplayElapsedRecorded = new boolean[GPU_RING];
    private static final Map<String, Map<String, Object>> results = new LinkedHashMap<>();

    // Non-stalling GL_TIMESTAMP ring buffers
    private static boolean gpuTimersReady;
    private static boolean gpuTimersSupported;
    private static final int[] qFrameStart = new int[GPU_RING];
    private static final int[] qFrameEnd = new int[GPU_RING];
    private static final int[] qPostEntStart = new int[GPU_RING];
    private static final int[] qLightStart = new int[GPU_RING];
    private static final int[] qDisplayEnd = new int[GPU_RING];
    private static final int[] qLightEnd = new int[GPU_RING];
    private static final boolean[] qRecorded = new boolean[GPU_RING];
    private static final boolean[] qLightRecorded = new boolean[GPU_RING];
    private static final List<Double> gpuDisplaySamples = new ArrayList<>(MEASURE_FRAMES);
    private static int gpuRingCursor;
    private static boolean inFrameTimer;
    private static boolean inLightTimer;
    private static String glRenderer = "unknown";
    private static String glVersion = "unknown";

    private static final List<BlockPos> stageDisplays = List.of();
    private static final List<BlockPos> cinemaDisplays = new ArrayList<>();
    private static final List<BlockPos> atriumDisplays = new ArrayList<>();
    private static final List<BlockPos> outdoorDisplays = new ArrayList<>();

    private LightingBenchRunner() {}

    @SubscribeEvent
    public static void onScreenOpen(ScreenEvent.Opening event) {
        if (!ENABLED || worldLaunched) return;
        if (event.getScreen() instanceof AccessibilityOnboardingScreen) {
            Minecraft.getInstance().options.onboardAccessibility = false;
            event.setNewScreen(new TitleScreen());
        }
    }

    private static void configureClientOptions(Minecraft mc) {
        mc.options.onboardAccessibility = false;
        mc.options.enableVsync().set(false);
        mc.options.framerateLimit().set(260); // Unlimited
        mc.options.pauseOnLostFocus = false;
        mc.options.hideGui = true;
        mc.options.renderDistance().set(8);
        mc.options.simulationDistance().set(6);
        mc.options.gamma().set(0.5);
        mc.options.entityShadows().set(false);
        long win = mc.getWindow().getWindow();
        if (win != 0L) {
            GLFW.glfwSetWindowSize(win, WINDOW_W, WINDOW_H);
        }
    }

    private static void launchFlatWorld(Minecraft mc, TitleScreen screen) {
        if (!WORLD_SRC_PROP.isBlank()) {
            String worldName = "cms_user_repro";
            Path srcDir = Path.of(WORLD_SRC_PROP);
            Path saveDir = mc.gameDirectory.toPath().resolve("saves").resolve(worldName);
            deleteRecursively(saveDir);
            copyRecursively(srcDir, saveDir);
            try { Files.deleteIfExists(saveDir.resolve("session.lock")); } catch (IOException ignored) {}
            LOG.info("[CMS-BENCH] Opening copied user world '{}' from '{}' (label={})", worldName, srcDir, LABEL);
            mc.createWorldOpenFlows().openWorld(worldName, () -> LOG.warn("[CMS-BENCH] openWorld cancelled"));
            state = State.WAIT_WORLD;
            return;
        }
        String worldName = "cms_lighting_bench";
        Path saveDir = mc.gameDirectory.toPath().resolve("saves").resolve(worldName);
        deleteRecursively(saveDir);
        LOG.info("[CMS-BENCH] Creating fresh superflat benchmark world '{}' (label={})", worldName, LABEL);
        LevelSettings settings = new LevelSettings(
                worldName, GameType.SPECTATOR, false, Difficulty.PEACEFUL, true,
                new GameRules(), WorldDataConfiguration.DEFAULT);
        WorldOptions worldOptions = new WorldOptions(424242L, false, false);
        mc.createWorldOpenFlows().createFreshLevel(
                worldName, settings, worldOptions,
                registries -> registries.registryOrThrow(Registries.WORLD_PRESET)
                        .getHolderOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                screen);
        state = State.WAIT_WORLD;
    }

    private static void copyRecursively(Path src, Path dst) {
        try (Stream<Path> walk = Files.walk(src)) {
            walk.forEach(p -> {
                try {
                    Path rel = src.relativize(p);
                    if (rel.toString().equals("session.lock")) return;
                    Path target = dst.resolve(rel);
                    if (Files.isDirectory(p)) {
                        Files.createDirectories(target);
                    } else {
                        Files.createDirectories(target.getParent());
                        Files.copy(p, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                } catch (IOException e) {
                    LOG.warn("[CMS-BENCH] Copy skip {}: {}", p, e.getMessage());
                }
            });
        } catch (IOException e) {
            LOG.error("[CMS-BENCH] Failed to copy world from {}", src, e);
        }
    }

    private static void deleteRecursively(Path dir) {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {}
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (!ENABLED) return;
        Minecraft mc = Minecraft.getInstance();
        if (!worldLaunched && mc.getOverlay() == null
                && (mc.screen instanceof TitleScreen || mc.screen instanceof AccessibilityOnboardingScreen)) {
            worldLaunched = true;
            state = State.LAUNCHING_WORLD;
            configureClientOptions(mc);
            TitleScreen title = mc.screen instanceof TitleScreen t ? t : new TitleScreen();
            mc.execute(() -> launchFlatWorld(mc, title));
            return;
        }
        if (state == State.WAIT_WORLD) {
            if (mc.level != null && mc.player != null && mc.getSingleplayerServer() != null && mc.screen == null) {
                configureClientOptions(mc);
                state = State.BUILDING_WORLD;
                worldBuilt = false;
                MinecraftServer server = mc.getSingleplayerServer();
                server.execute(() -> {
                    if (WORLD_SRC_PROP.isBlank()) {
                        buildBenchmarkWorld(server);
                    } else {
                        ServerLevel overworld = server.overworld();
                        overworld.setDayTime(18000L);
                        overworld.setWeatherParameters(1_000_000, 0, false, false);
                        overworld.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
                        LOG.info("[CMS-BENCH] Prepared copied user world at time 18000.");
                    }
                    worldBuilt = true;
                });
                state = State.WAIT_BUILD;
            }
            return;
        }
        if (state == State.WAIT_BUILD) {
            if (worldBuilt) {
                prepareScenarios();
                scenarioIndex = -1;
                state = State.START_SCENARIO;
            }
            return;
        }
        if (mc.level == null || mc.player == null) return;

        // Keep client options locked and camera stationary
        mc.options.hideGui = true;
        mc.options.pauseOnLostFocus = false;
        if (current != null) {
            lockCamera(mc, current.camera());
        }

        switch (state) {
            case START_SCENARIO -> {
                clearSceneLights();
                scenarioIndex++;
                if (scenarioIndex >= scenarios.size()) {
                    writeResultsAndStop(mc);
                    state = State.DONE;
                    return;
                }
                current = scenarios.get(scenarioIndex);
                LOG.info("[CMS-BENCH] === Starting scenario '{}' ({}/{}) ===",
                        current.id(), scenarioIndex + 1, scenarios.size());
                mc.options.renderDistance().set(current.renderDistance());
                mc.options.graphicsMode().set(current.fastGraphics()
                        ? net.minecraft.client.GraphicsStatus.FAST : net.minecraft.client.GraphicsStatus.FANCY);
                mc.options.fov().set(current.id().startsWith("user_") ? 100 : 70);
                if (!WORLD_SRC_PROP.isBlank() && mc.getSingleplayerServer() != null) {
                    long targetTime = "user_studio_closeup".equals(current.id()) ? 6000L : 18000L;
                    MinecraftServer srv = mc.getSingleplayerServer();
                    srv.execute(() -> srv.overworld().setDayTime(targetTime));
                }
                teleportServerPlayer(mc, current.camera(), current.gameMode());
                lockCamera(mc, current.camera());
                waitTicks = 0;
                settleTicks = 0;
                switchWaitingRebake = false;
                switchRebake1Ms = -1;
                switchRebake2Ms = -1;
                switchPhase = 0;
                state = State.WAIT_CHUNKS;
            }
            case WAIT_CHUNKS -> {
                waitTicks++;
                // Wait 25 ticks for chunks around new location + block entities to sync & render.
                if (waitTicks >= 25) {
                    if (current.expectSceneLights() && mc.level != null) {
                        setupSceneLightsForScenario(mc.level, current.id());
                    }
                    settleStartNs = System.nanoTime();
                    settleTicks = 0;
                    state = State.WAIT_SETTLE;
                }
            }
            case WAIT_SETTLE -> {
                settleTicks++;
                boolean settled = checkScenarioSettled(mc);
                if (settled && settleTicks >= 10 || settleTicks >= MAX_SETTLE_TICKS) {
                    settleMs = (System.nanoTime() - settleStartNs) / 1e6;
                    LOG.info("[CMS-BENCH] Scenario '{}' settled={} in {} ticks ({} ms)",
                            current.id(), settled, settleTicks, String.format(Locale.ROOT, "%.1f", settleMs));
                    frameCount = 0;
                    wallFrameSamples.clear();
                    gpuFrameSamples.clear();
                    gpuLightSamples.clear();
                    gpuDisplaySamples.clear();
                    gpuDisplayElapsedSamples.clear();
                    gpuPostEntitySamples.clear();
                    cpuLightSamples.clear();
                    cpuPreEntSamples.clear();
                    cpuBeOnlySamples.clear();
                    cpuDisplayOnlySamples.clear();
                    cpuPostDispSamples.clear();
                    cpuPostTripSamples.clear();
                    cpuSwapSamples.clear();
                    framePostNs = 0;
                    lastFrameNs = 0;
                    state = State.WARMUP;
                }
            }
            default -> {}
        }
    }

    private static boolean checkScenarioSettled(Minecraft mc) {
        if (current == null || mc.level == null) return false;
        if (current.expectDisplays()) {
            DisplayLightBenchBridge.Stats ds = DisplayLightBenchBridge.inspect(mc.level, current.displayAnchors());
            if (!ds.allSettled()) return false;
        }
        if (current.expectStageLights()) {
            LightingBenchBridge.Stats ls = LightingBenchBridge.inspect();
            if (!ls.occlusionReady() || ls.settledBeams() == 0) return false;
        }
        if (current.expectSceneLights()) {
            SceneLightEngine.Stats ss = SceneLightEngine.stats();
            if (!ss.allSettled()) return false;
        }
        return true;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderFramePre(RenderFrameEvent.Pre event) {
        if (!ENABLED) return;
        Minecraft mc = Minecraft.getInstance();
        if (current != null && mc.player != null) {
            lockCamera(mc, current.camera());
        }
        ensureGpuTimers();
        if (state == State.WARMUP || state == State.MEASURE) {
            long now = System.nanoTime();
            framePreNs = now;
            if (state == State.MEASURE && framePostNs != 0) {
                cpuSwapSamples.add((now - framePostNs) / 1e6);
            }
            if (state == State.MEASURE && lastFrameNs != 0) {
                wallFrameSamples.add((now - lastFrameNs) / 1e6);
            }
            lastFrameNs = now;

            // Harvest GPU timestamp queries from GPU_RING frames ago (zero pipeline stall)
            if (gpuTimersSupported && state == State.MEASURE) {
                int slot = gpuRingCursor % GPU_RING;
                if (qRecorded[slot]) {
                    if (GL15.glGetQueryObjecti(qFrameEnd[slot], GL15.GL_QUERY_RESULT_AVAILABLE) != 0) {
                        long fs = GL33.glGetQueryObjectui64(qFrameStart[slot], GL15.GL_QUERY_RESULT);
                        long fe = GL33.glGetQueryObjectui64(qFrameEnd[slot], GL15.GL_QUERY_RESULT);
                        if (fe >= fs) {
                            gpuFrameSamples.add((fe - fs) / 1e6);
                        }
                        if (qLightRecorded[slot]
                                && GL15.glGetQueryObjecti(qLightEnd[slot], GL15.GL_QUERY_RESULT_AVAILABLE) != 0) {
                            long pe = GL33.glGetQueryObjectui64(qPostEntStart[slot], GL15.GL_QUERY_RESULT);
                            long ls = GL33.glGetQueryObjectui64(qLightStart[slot], GL15.GL_QUERY_RESULT);
                            long de = GL33.glGetQueryObjectui64(qDisplayEnd[slot], GL15.GL_QUERY_RESULT);
                            long le = GL33.glGetQueryObjectui64(qLightEnd[slot], GL15.GL_QUERY_RESULT);
                            if (de >= ls) gpuDisplaySamples.add((de - ls) / 1e6);
                            if (le >= ls) gpuLightSamples.add((le - ls) / 1e6);
                            if (le >= pe) gpuPostEntitySamples.add((le - pe) / 1e6);
                        }
                        if (qDisplayElapsedRecorded[slot]
                                && GL15.glGetQueryObjecti(qDisplayElapsed[slot], GL15.GL_QUERY_RESULT_AVAILABLE) != 0) {
                            long el = GL33.glGetQueryObjectui64(qDisplayElapsed[slot], GL15.GL_QUERY_RESULT);
                            gpuDisplayElapsedSamples.add(el / 1e6);
                        }
                    }
                    qRecorded[slot] = false;
                    qLightRecorded[slot] = false;
                    qDisplayElapsedRecorded[slot] = false;
                }
                GL33.glQueryCounter(qFrameStart[slot], GL33.GL_TIMESTAMP);
                inFrameTimer = true;
                inLightTimer = false;
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderStagePostEntities(RenderLevelStageEvent event) {
        if (!ENABLED || current == null) return;
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_ENTITIES) {
            long now = System.nanoTime();
            afterEntitiesNs = now;
            if (state == State.MEASURE && framePreNs != 0) {
                cpuPreEntSamples.add((now - framePreNs) / 1e6);
            }
            if (inFrameTimer && gpuTimersSupported) {
                int slot = gpuRingCursor % GPU_RING;
                GL33.glQueryCounter(qPostEntStart[slot], GL33.GL_TIMESTAMP);
            }
            cpuBeStartNs = now;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderStageAfterBlockEntitiesPre(RenderLevelStageEvent event) {
        if (!ENABLED || current == null) return;
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) {
            long t0 = System.nanoTime();
            afterBeNs = t0;
            if (state == State.MEASURE && afterEntitiesNs != 0) {
                cpuBeOnlySamples.add((t0 - afterEntitiesNs) / 1e6);
            }
            boolean elapsedBegun = false;
            int elapsedSlot = gpuRingCursor % GPU_RING;
            if (inFrameTimer && gpuTimersSupported) {
                GL33.glQueryCounter(qLightStart[elapsedSlot], GL33.GL_TIMESTAMP);
                GL15.glBeginQuery(GL33.GL_TIME_ELAPSED, qDisplayElapsed[elapsedSlot]);
                elapsedBegun = true;
                inLightTimer = true;
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && !current.displayAnchors().isEmpty()) {
                DisplayLightBenchBridge.renderDisplays(
                        mc.level, current.displayAnchors(), current.displayTexture(),
                        event.getModelViewMatrix(), event.getProjectionMatrix(),
                        event.getCamera().getPosition(), current.expectDisplays() ? 1.0f : 0.0f);
            }
            if (elapsedBegun) {
                GL15.glEndQuery(GL33.GL_TIME_ELAPSED);
                qDisplayElapsedRecorded[elapsedSlot] = true;
            }
            if (inLightTimer && gpuTimersSupported) {
                GL33.glQueryCounter(qDisplayEnd[elapsedSlot], GL33.GL_TIMESTAMP);
            }
            long t1 = System.nanoTime();
            afterDisplayNs = t1;
            lastCpuLightingMs = (t1 - t0) / 1e6;
            if (state == State.MEASURE) {
                cpuDisplayOnlySamples.add(lastCpuLightingMs);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRenderStageAfterTranslucent(RenderLevelStageEvent event) {
        if (!ENABLED || current == null) return;
        if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_TRIPWIRE_BLOCKS) {
            long now = System.nanoTime();
            afterTripwireNs = now;
            if (state == State.MEASURE && afterDisplayNs != 0) {
                cpuPostDispSamples.add((now - afterDisplayNs) / 1e6);
            }
            if (inLightTimer && gpuTimersSupported) {
                int slot = gpuRingCursor % GPU_RING;
                GL33.glQueryCounter(qLightEnd[slot], GL33.GL_TIMESTAMP);
                qLightRecorded[slot] = true;
                inLightTimer = false;
            }
            if (cpuBeStartNs != 0) {
                double totalBandCpu = (now - cpuBeStartNs) / 1e6;
                if (state == State.MEASURE) {
                    cpuLightSamples.add(Math.max(lastCpuLightingMs, totalBandCpu));
                }
                cpuBeStartNs = 0;
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onRenderFramePost(RenderFrameEvent.Post event) {
        if (!ENABLED) return;
        long now = System.nanoTime();
        if (state == State.MEASURE && afterTripwireNs != 0) {
            cpuPostTripSamples.add((now - afterTripwireNs) / 1e6);
        }
        framePostNs = now;
        if (inFrameTimer && gpuTimersSupported) {
            int slot = gpuRingCursor % GPU_RING;
            GL33.glQueryCounter(qFrameEnd[slot], GL33.GL_TIMESTAMP);
            qRecorded[slot] = true;
            inFrameTimer = false;
            gpuRingCursor++;
        }

        if (state == State.WARMUP) {
            frameCount++;
            if (frameCount >= WARMUP_FRAMES) {
                frameCount = 0;
                lastFrameNs = 0;
                wallFrameSamples.clear();
                gpuFrameSamples.clear();
                gpuLightSamples.clear();
                gpuDisplaySamples.clear();
                gpuDisplayElapsedSamples.clear();
                gpuPostEntitySamples.clear();
                cpuLightSamples.clear();
                cpuPreEntSamples.clear();
                cpuBeOnlySamples.clear();
                cpuDisplayOnlySamples.clear();
                cpuPostDispSamples.clear();
                cpuPostTripSamples.clear();
                cpuSwapSamples.clear();
                framePostNs = 0;
                Arrays.fill(qRecorded, false);
                Arrays.fill(qLightRecorded, false);
                Arrays.fill(qDisplayElapsedRecorded, false);
                state = State.MEASURE;
            }
        } else if (state == State.MEASURE) {
            frameCount++;
            if (current != null && "arch_switch_api".equals(current.id())) {
                if (frameCount == 50) {
                    // Toggle 16 stationary ceiling downlights ON mid-benchmark
                    for (SceneLights.Handle h : switchCeilingHandles) {
                        h.setEnabled(true);
                    }
                    switchStartNs = System.nanoTime();
                    switchWaitingRebake = true;
                    switchPhase = 1;
                } else if (frameCount == 120) {
                    // Shift 16 stationary wall panels to cool evening blue mid-benchmark
                    for (SceneLights.Handle h : switchPanelHandles) {
                        h.setColorAndStrength(0x90C8FF, 0.85f);
                    }
                    switchStartNs = System.nanoTime();
                    switchWaitingRebake = true;
                    switchPhase = 2;
                } else if (switchWaitingRebake && SceneLightEngine.stats().dirtyBakeSections() == 0) {
                    double ms = (System.nanoTime() - switchStartNs) / 1e6;
                    if (switchPhase == 1) switchRebake1Ms = ms;
                    else if (switchPhase == 2) switchRebake2Ms = ms;
                    switchWaitingRebake = false;
                }
            }
            if (frameCount >= MEASURE_FRAMES) {
                state = State.SCREENSHOT;
            }
        } else if (state == State.SCREENSHOT) {
            captureScenarioScreenshotAndSummary();
            state = State.START_SCENARIO;
        }
    }

    private static void ensureGpuTimers() {
        if (gpuTimersReady) return;
        gpuTimersReady = true;
        glRenderer = GL11.glGetString(GL11.GL_RENDERER);
        glVersion = GL11.glGetString(GL11.GL_VERSION);
        gpuTimersSupported = GL.getCapabilities().OpenGL33;
        if (gpuTimersSupported) {
            GL15.glGenQueries(qFrameStart);
            GL15.glGenQueries(qFrameEnd);
            GL15.glGenQueries(qPostEntStart);
            GL15.glGenQueries(qLightStart);
            GL15.glGenQueries(qDisplayEnd);
            GL15.glGenQueries(qDisplayElapsed);
            GL15.glGenQueries(qLightEnd);
        }
        LOG.info("[CMS-BENCH] GL Renderer: {} | GL Version: {} | GL33 Timers: {}",
                glRenderer, glVersion, gpuTimersSupported);
    }

    private static void captureScenarioScreenshotAndSummary() {
        Minecraft mc = Minecraft.getInstance();
        Path outDir = Path.of(OUT_PROP);
        try {
            Files.createDirectories(outDir);
            Path png = outDir.resolve(current.id() + ".png");
            try (NativeImage img = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
                img.writeToFile(png);
            }
            LOG.info("[CMS-BENCH] Saved screenshot: {}", png);
        } catch (IOException e) {
            LOG.error("[CMS-BENCH] Failed to save screenshot", e);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("scenario", current.id());
        summary.put("label", LABEL);
        summary.put("expectedLights", current.expectedLights());
        summary.put("settleMs", round2(settleMs));
        summary.put("settleTicks", settleTicks);
        summary.put("samples", wallFrameSamples.size());
        addStats(summary, "wallFrameMs", wallFrameSamples);
        if (!wallFrameSamples.isEmpty()) {
            double avgMs = mean(wallFrameSamples);
            double p99Ms = percentile(wallFrameSamples, 99.0);
            double maxMs = wallFrameSamples.stream().mapToDouble(Double::doubleValue).max().orElse(0.0);
            summary.put("wallFrameMs_max", round3(maxMs));
            summary.put("fpsAvg", round2(avgMs > 0 ? 1000.0 / avgMs : 0.0));
            summary.put("fps1PercentLow", round2(p99Ms > 0 ? 1000.0 / p99Ms : 0.0));
        }
        addStats(summary, "gpuFrameMs", gpuFrameSamples);
        addStats(summary, "gpuDisplayMs", gpuDisplaySamples);
        addStats(summary, "gpuDisplayElapsedMs", gpuDisplayElapsedSamples);
        addStats(summary, "gpuLightBandMs", gpuLightSamples);
        addStats(summary, "gpuPostEntityBandMs", gpuPostEntitySamples);
        addStats(summary, "cpuPreEntMs", cpuPreEntSamples);
        addStats(summary, "cpuBeOnlyMs", cpuBeOnlySamples);
        addStats(summary, "cpuDisplayOnlyMs", cpuDisplayOnlySamples);
        addStats(summary, "cpuPostDispMs", cpuPostDispSamples);
        addStats(summary, "cpuPostTripMs", cpuPostTripSamples);
        addStats(summary, "cpuSwapMs", cpuSwapSamples);
        addStats(summary, "cpuPostEntityBandMs", cpuLightSamples);

        if (mc.level != null) {
            if (!current.displayAnchors().isEmpty()) {
                DisplayLightBenchBridge.Stats ds = DisplayLightBenchBridge.inspect(mc.level, current.displayAnchors());
                summary.put("displayActiveCount", ds.activeDisplays());
                summary.put("displayTotalVertices", ds.totalVertices());
            }
            LightingBenchBridge.Stats ls = LightingBenchBridge.inspect();
            if (current.expectStageLights() || ls.activeBeams() > 0) {
                summary.put("stageActiveBeams", ls.activeBeams());
                summary.put("stageGpuBeams", ls.gpuBeams());
                summary.put("stageTotalFaces", ls.totalFaces());
            }
            if (current.id().startsWith("user_")) {
                summary.put("beProfile", profileBlockEntities(mc));
            }
            if (current.expectSceneLights()) {
                SceneLightEngine.Stats ss = SceneLightEngine.stats();
                summary.put("sceneActiveLights", ss.activeLights());
                summary.put("sceneSections", ss.sections());
                summary.put("sceneTotalTiles", ss.totalTiles());
                summary.put("sceneSurfaceVertices", ss.surfaceVertices());
                summary.put("sceneGlossyVertices", ss.glossyVertices());
                summary.put("sceneWaterVertices", ss.waterVertices());
                if (switchRebake1Ms >= 0) summary.put("rebakeToggle16Ms", round2(switchRebake1Ms));
                if (switchRebake2Ms >= 0) summary.put("rebakeRecolor16Ms", round2(switchRebake2Ms));
            }
        }
        results.put(current.id(), summary);
        LOG.info("[CMS-BENCH] Result {}: FPS={} (1%low={}), wall={}ms, gpuFrame={}ms, gpuLight={}ms, settle={}ms",
                current.id(), summary.get("fpsAvg"), summary.get("fps1PercentLow"),
                summary.get("wallFrameMs_avg"), summary.get("gpuFrameMs_avg"),
                summary.get("gpuLightBandMs_avg"), summary.get("settleMs"));
    }

    private static String profileBlockEntities(Minecraft mc) {
        if (mc.level == null) return "";
        var dispatcher = mc.getBlockEntityRenderDispatcher();
        var frustum = mc.levelRenderer.getFrustum();
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        Map<String, double[]> stats = new LinkedHashMap<>();
        int cx0 = ((int) Math.floor(cam.x)) >> 4;
        int cz0 = ((int) Math.floor(cam.z)) >> 4;
        int rd = mc.options.renderDistance().get();
        try (var bb = new com.mojang.blaze3d.vertex.ByteBufferBuilder(65536)) {
            var dummyBuf = net.minecraft.client.renderer.MultiBufferSource.immediate(bb);
            for (int cx = cx0 - rd; cx <= cx0 + rd; cx++) {
                for (int cz = cz0 - rd; cz <= cz0 + rd; cz++) {
                    var chunk = mc.level.getChunkSource().getChunk(cx, cz, false);
                    if (chunk == null) continue;
                    for (var be : chunk.getBlockEntities().values()) {
                        var renderer = dispatcher.getRenderer(be);
                        if (renderer == null) continue;
                        var box = renderer.getRenderBoundingBox(be);
                        if (frustum != null && !frustum.isVisible(box)) continue;
                        String key = be.getType().builtInRegistryHolder().key().location().toString();
                        double[] arr = stats.computeIfAbsent(key, k -> new double[2]);
                        arr[0] += 1;
                        com.mojang.blaze3d.vertex.PoseStack pose = new com.mojang.blaze3d.vertex.PoseStack();
                        long t0 = System.nanoTime();
                        try {
                            pose.translate(be.getBlockPos().getX() - cam.x, be.getBlockPos().getY() - cam.y, be.getBlockPos().getZ() - cam.z);
                            renderer.render(be, 0.5f, pose, dummyBuf, 0xF000F0, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY);
                        } catch (Throwable ignored) {
                        }
                        arr[1] += (System.nanoTime() - t0) / 1e6;
                    }
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        stats.entrySet().stream()
                .sorted((a, b) -> Double.compare(b.getValue()[1], a.getValue()[1]))
                .forEach(e -> {
                    if (sb.length() > 0) sb.append("; ");
                    sb.append(e.getKey()).append(" x").append((int) e.getValue()[0])
                            .append("=").append(String.format(Locale.ROOT, "%.3fms", e.getValue()[1]));
                });
        LOG.info("[CMS-BENCH] BE Profile ({}): {}", current.id(), sb);
        return sb.toString();
    }

    private static void writeResultsAndStop(Minecraft mc) {
        Path outDir = Path.of(OUT_PROP);
        try {
            Files.createDirectories(outDir);
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("label", LABEL);
            root.put("glRenderer", glRenderer);
            root.put("glVersion", glVersion);
            root.put("resolution", WINDOW_W + "x" + WINDOW_H);
            root.put("scenarios", results);
            Path json = outDir.resolve("results.json");
            Files.writeString(json, toJson(root));
            LOG.info("[CMS-BENCH] Wrote benchmark results to {}", json);
        } catch (IOException e) {
            LOG.error("[CMS-BENCH] Failed to write results.json", e);
        }
        // Cleanly release scene/display light tasks before shutting down integrated server to prevent chunk-save stalls.
        clearSceneLights();
        Thread watchdog = new Thread(() -> {
            try { Thread.sleep(8000L); } catch (InterruptedException ignored) {}
            LOG.warn("[CMS-BENCH] Shutdown watchdog firing after 8s (results already saved); halting cleanly.");
            Runtime.getRuntime().halt(0);
        }, "CMS-Bench-Shutdown-Watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
        mc.execute(() -> {
            if (mc.level != null) {
                mc.level.disconnect();
            }
            mc.disconnect();
            mc.stop();
        });
    }

    private static void teleportServerPlayer(Minecraft mc, CameraPose pose, GameType gameMode) {
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null) return;
        server.execute(() -> {
            ServerLevel level = server.overworld();
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                p.setGameMode(gameMode);
                p.teleportTo(level, pose.x(), pose.y(), pose.z(), pose.yaw(), pose.pitch());
            }
        });
    }

    private static void lockCamera(Minecraft mc, CameraPose pose) {
        var player = mc.player;
        if (player == null) return;
        player.setPos(pose.x(), pose.y(), pose.z());
        player.xo = pose.x(); player.yo = pose.y(); player.zo = pose.z();
        player.xOld = pose.x(); player.yOld = pose.y(); player.zOld = pose.z();
        player.setYRot(pose.yaw()); player.yRotO = pose.yaw();
        player.setYHeadRot(pose.yaw()); player.yHeadRotO = pose.yaw();
        player.setXRot(pose.pitch()); player.xRotO = pose.pitch();
        player.setDeltaMovement(Vec3.ZERO);
    }

    private static void prepareScenarios() {
        scenarios.clear();
        List<Scenario> all = List.of(
                new Scenario(
                        "stage_24",
                        new CameraPose(2.5, 25.0, 2.5, -45f, 18f),
                        stageDisplays, DisplayLightBenchBridge.WARM_PANEL_TEX,
                        true, false, false, 24),
                new Scenario(
                        "display_cinema",
                        new CameraPose(162.5, 25.2, 21.5, -152f, 14f),
                        List.copyOf(cinemaDisplays), DisplayLightBenchBridge.CINEMA_TEX,
                        false, true, false, 1),
                new Scenario(
                        "arch_48",
                        new CameraPose(323.0, 28.0, 31.5, -135f, 18f),
                        List.copyOf(atriumDisplays), DisplayLightBenchBridge.WARM_PANEL_TEX,
                        true, true, false, 48),
                new Scenario(
                        "arch_48_api",
                        new CameraPose(483.0, 28.0, 31.5, -135f, 18f),
                        List.of(), DisplayLightBenchBridge.WARM_PANEL_TEX,
                        false, false, true, 48),
                new Scenario(
                        "arch_100_api",
                        new CameraPose(483.0, 28.0, 31.5, -135f, 18f),
                        List.of(), DisplayLightBenchBridge.WARM_PANEL_TEX,
                        false, false, true, 100),
                new Scenario(
                        "arch_switch_api",
                        new CameraPose(483.0, 28.0, 31.5, -135f, 18f),
                        List.of(), DisplayLightBenchBridge.WARM_PANEL_TEX,
                        false, false, true, 48),
                new Scenario(
                        "display_outdoor_front",
                        new CameraPose(611.0, -57.2, 34.0, -90.0f, 1.5f),
                        List.copyOf(outdoorDisplays), DisplayLightBenchBridge.OUTDOOR_HD_TEX,
                        false, true, false, 2),
                new Scenario(
                        "display_outdoor_side",
                        new CameraPose(635.0, -46.0, 14.0, -19.5f, 19.0f),
                        List.copyOf(outdoorDisplays), DisplayLightBenchBridge.OUTDOOR_HD_TEX,
                        false, true, false, 2),
                new Scenario(
                        "user_front_lit",
                        new CameraPose(-24.108, -56.216, 35.024, -90.3f, 0.1f),
                        List.of(new BlockPos(1, -60, 20), new BlockPos(-9, -60, 8), new BlockPos(-3, -60, -29)),
                        DisplayLightBenchBridge.OUTDOOR_HD_TEX,
                        false, true, false, 3, GameType.CREATIVE, 6, true),
                new Scenario(
                        "user_front_main_only",
                        new CameraPose(-24.108, -56.216, 35.024, -90.3f, 0.1f),
                        List.of(new BlockPos(1, -60, 20)),
                        DisplayLightBenchBridge.OUTDOOR_HD_TEX,
                        false, true, false, 1, GameType.CREATIVE, 6, true),
                new Scenario(
                        "user_front_nolight",
                        new CameraPose(-24.108, -56.216, 35.024, -90.3f, 0.1f),
                        List.of(new BlockPos(1, -60, 20), new BlockPos(-9, -60, 8), new BlockPos(-3, -60, -29)),
                        DisplayLightBenchBridge.OUTDOOR_HD_TEX,
                        false, false, false, 0, GameType.CREATIVE, 6, true),
                new Scenario(
                        "user_side_lit",
                        new CameraPose(-5.337, -46.097, 14.109, -19.5f, 18.8f),
                        List.of(new BlockPos(1, -60, 20), new BlockPos(-9, -60, 8), new BlockPos(-3, -60, -29)),
                        DisplayLightBenchBridge.OUTDOOR_HD_TEX,
                        false, true, false, 3, GameType.CREATIVE, 6, true),
                new Scenario(
                        "user_side_nolight",
                        new CameraPose(-5.337, -46.097, 14.109, -19.5f, 18.8f),
                        List.of(new BlockPos(1, -60, 20), new BlockPos(-9, -60, 8), new BlockPos(-3, -60, -29)),
                        DisplayLightBenchBridge.OUTDOOR_HD_TEX,
                        false, false, false, 0, GameType.CREATIVE, 6, true),
                new Scenario(
                        "user_studio_closeup",
                        new CameraPose(1.5, -54.5, 0.5, 132.0f, 26.0f),
                        List.of(),
                        DisplayLightBenchBridge.OUTDOOR_HD_TEX,
                        false, false, false, 0, GameType.CREATIVE, 6, true)
        );
        if (SCENARIOS_PROP.isBlank()) {
            // Default suite keeps the original 6 core scenarios.
            for (Scenario s : all) {
                if (!s.id().startsWith("display_outdoor_") && !s.id().startsWith("user_")) scenarios.add(s);
            }
        } else {
            var wanted = Arrays.stream(SCENARIOS_PROP.split(",")).map(String::trim).toList();
            for (String w : wanted) {
                for (Scenario s : all) {
                    if (s.id().equals(w)) {
                        scenarios.add(s);
                        break;
                    }
                }
            }
        }
    }

    private static void clearSceneLights() {
        for (SceneLights.Handle h : activeSceneHandles) {
            h.remove();
        }
        activeSceneHandles.clear();
        switchCeilingHandles.clear();
        switchPanelHandles.clear();
    }

    private static void setupSceneLightsForScenario(net.minecraft.world.level.Level level, String id) {
        clearSceneLights();
        int x0 = 480, y0 = 20, z0 = 0;
        int w = 34, h = 12, d = 34, my = y0 + 6;
        boolean stationary = "arch_switch_api".equals(id);
        SceneLights.Mobility mob = stationary ? SceneLights.Mobility.STATIONARY : SceneLights.Mobility.STATIC;

        int[] archColors = {0xFFE4B8, 0xFFF2DC, 0xDCEEFF, 0xFFD29A};
        Vec3 downDir = new Vec3(0.0, -0.99, 0.14).normalize();

        // 16 high-ceiling recessed downlights (exact match to arch_48: full spread 38 deg => halfAngle 19 deg)
        int lightIdx = 0;
        for (int gx = 0; gx < 4; gx++) {
            for (int gz = 0; gz < 4; gz++) {
                Vec3 pos = new Vec3(x0 + 5 + gx * 8 + 0.5, y0 + h - 0.15, z0 + 5 + gz * 8 + 0.5);
                int col = archColors[lightIdx % 2];
                SceneLights.Spec spec = SceneLights.Spec.spot(pos, downDir, 19f, 0.35f, 18f,
                        col, 0.72f, mob, true, true);
                if (stationary) {
                    spec = spec.withEnabled(false);
                }
                SceneLights.Handle handle = SceneLights.add(level, spec);
                activeSceneHandles.add(handle);
                if (stationary) switchCeilingHandles.add(handle);
                lightIdx++;
            }
        }

        // 16 under-mezzanine downlights (exact match to arch_48: full spread 48 deg => halfAngle 24 deg)
        int[][] underMezz = {
                {3, 4}, {3, 12}, {3, 20}, {3, 28},
                {31, 4}, {31, 12}, {31, 20}, {31, 28},
                {10, 3}, {18, 3}, {26, 3}, {10, 31},
                {18, 31}, {26, 31}, {14, 3}, {22, 31}
        };
        for (int[] uv : underMezz) {
            Vec3 pos = new Vec3(x0 + uv[0] + 0.5, my - 0.15, z0 + uv[1] + 0.5);
            int col = archColors[2 + (lightIdx % 2)];
            SceneLights.Spec spec = SceneLights.Spec.spot(pos, downDir, 24f, 0.85f, 16f,
                    col, 0.68f, mob, true, true);
            activeSceneHandles.add(SceneLights.add(level, spec));
            lightIdx++;
        }

        // 16 warm 3x2 architectural wall panels (exact match to arch_48)
        int[] offsets = {5, 12, 19, 26};
        int panelColor = 0xFFE1A8;
        for (int off : offsets) {
            // North wall facing South (+Z)
            SceneLights.Handle hN = SceneLights.add(level, SceneLights.Spec.areaRect(
                    new Vec3(x0 + off, y0 + 8, z0 + 1.05), new Vec3(1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, 1),
                    3f, 2f, panelColor, 0.55f, 16f, mob, true, true));
            // South wall facing North (-Z)
            SceneLights.Handle hS = SceneLights.add(level, SceneLights.Spec.areaRect(
                    new Vec3(x0 + off + 3, y0 + 8, z0 + d - 0.05), new Vec3(-1, 0, 0), new Vec3(0, 1, 0), new Vec3(0, 0, -1),
                    3f, 2f, panelColor, 0.55f, 16f, mob, true, true));
            // West wall facing East (+X)
            SceneLights.Handle hW = SceneLights.add(level, SceneLights.Spec.areaRect(
                    new Vec3(x0 + 1.05, y0 + 8, z0 + off + 3), new Vec3(0, 0, -1), new Vec3(0, 1, 0), new Vec3(1, 0, 0),
                    3f, 2f, panelColor, 0.55f, 16f, mob, true, true));
            // East wall facing West (-X)
            SceneLights.Handle hE = SceneLights.add(level, SceneLights.Spec.areaRect(
                    new Vec3(x0 + w - 0.05, y0 + 8, z0 + off), new Vec3(0, 0, 1), new Vec3(0, 1, 0), new Vec3(-1, 0, 0),
                    3f, 2f, panelColor, 0.55f, 16f, mob, true, true));
            activeSceneHandles.add(hN);
            activeSceneHandles.add(hS);
            activeSceneHandles.add(hW);
            activeSceneHandles.add(hE);
            if (stationary) {
                switchPanelHandles.add(hN);
                switchPanelHandles.add(hS);
                switchPanelHandles.add(hW);
                switchPanelHandles.add(hE);
            }
        }

        if (!"arch_100_api".equals(id)) {
            return;
        }

        // +24 indirect architectural cove STRIP lights (12 under mezzanine rim + 12 along roof cornice)
        int[] segs = {7, 15, 22};
        for (int s : segs) {
            // Mezzanine soffit indirect cove strips (warm gold)
            activeSceneHandles.add(SceneLights.add(level, SceneLights.Spec.strip(
                    new Vec3(x0 + s, my - 0.12, z0 + 6.8), new Vec3(x0 + s + 4.5, my - 0.12, z0 + 6.8),
                    new Vec3(0, -0.6, 0.8), 0.25f, 14f, 0xFFB85C, 0.42f, SceneLights.Mobility.STATIC, true, true)));
            activeSceneHandles.add(SceneLights.add(level, SceneLights.Spec.strip(
                    new Vec3(x0 + s, my - 0.12, z0 + d - 6.8), new Vec3(x0 + s + 4.5, my - 0.12, z0 + d - 6.8),
                    new Vec3(0, -0.6, -0.8), 0.25f, 14f, 0xFFB85C, 0.42f, SceneLights.Mobility.STATIC, true, true)));
            activeSceneHandles.add(SceneLights.add(level, SceneLights.Spec.strip(
                    new Vec3(x0 + 6.8, my - 0.12, z0 + s), new Vec3(x0 + 6.8, my - 0.12, z0 + s + 4.5),
                    new Vec3(0.8, -0.6, 0), 0.25f, 14f, 0xFFB85C, 0.42f, SceneLights.Mobility.STATIC, true, true)));
            activeSceneHandles.add(SceneLights.add(level, SceneLights.Spec.strip(
                    new Vec3(x0 + w - 6.8, my - 0.12, z0 + s), new Vec3(x0 + w - 6.8, my - 0.12, z0 + s + 4.5),
                    new Vec3(-0.8, -0.6, 0), 0.25f, 14f, 0xFFB85C, 0.42f, SceneLights.Mobility.STATIC, true, true)));
            // Upper roof cornice cool architectural cove strips
            activeSceneHandles.add(SceneLights.add(level, SceneLights.Spec.strip(
                    new Vec3(x0 + s, y0 + h - 0.2, z0 + 1.3), new Vec3(x0 + s + 4.5, y0 + h - 0.2, z0 + 1.3),
                    new Vec3(0, -0.7, 0.7), 0.25f, 14f, 0x90C8FF, 0.38f, SceneLights.Mobility.STATIC, true, true)));
            activeSceneHandles.add(SceneLights.add(level, SceneLights.Spec.strip(
                    new Vec3(x0 + s, y0 + h - 0.2, z0 + d - 1.3), new Vec3(x0 + s + 4.5, y0 + h - 0.2, z0 + d - 1.3),
                    new Vec3(0, -0.7, -0.7), 0.25f, 14f, 0x90C8FF, 0.38f, SceneLights.Mobility.STATIC, true, true)));
            activeSceneHandles.add(SceneLights.add(level, SceneLights.Spec.strip(
                    new Vec3(x0 + 1.3, y0 + h - 0.2, z0 + s), new Vec3(x0 + 1.3, y0 + h - 0.2, z0 + s + 4.5),
                    new Vec3(0.7, -0.7, 0), 0.25f, 14f, 0x90C8FF, 0.38f, SceneLights.Mobility.STATIC, true, true)));
            activeSceneHandles.add(SceneLights.add(level, SceneLights.Spec.strip(
                    new Vec3(x0 + w - 1.3, y0 + h - 0.2, z0 + s), new Vec3(x0 + w - 1.3, y0 + h - 0.2, z0 + s + 4.5),
                    new Vec3(-0.7, -0.7, 0), 0.25f, 14f, 0x90C8FF, 0.38f, SceneLights.Mobility.STATIC, true, true)));
        }

        // +20 architectural wall sconce & column accent POINT lights (12 ground-floor + 8 mezzanine)
        int[][] groundSconces = {
                {2, 8}, {2, 16}, {2, 24},
                {32, 8}, {32, 16}, {32, 24},
                {9, 2}, {17, 2}, {25, 2},
                {9, 32}, {17, 32}, {25, 32}
        };
        for (int[] sc : groundSconces) {
            activeSceneHandles.add(SceneLights.add(level, SceneLights.Spec.point(
                    new Vec3(x0 + sc[0] + 0.5, y0 + 3.2, z0 + sc[1] + 0.5),
                    12f, 0xFFBB70, 0.35f, SceneLights.Mobility.STATIC, true, true)));
        }
        int[][] mezzSconces = {
                {7, 7}, {27, 7}, {7, 27}, {27, 27},
                {14, 7}, {20, 7}, {14, 27}, {20, 27}
        };
        for (int[] sc : mezzSconces) {
            activeSceneHandles.add(SceneLights.add(level, SceneLights.Spec.point(
                    new Vec3(x0 + sc[0] + 0.5, my + 2.6, z0 + sc[1] + 0.5),
                    12f, 0xB8DCFF, 0.30f, SceneLights.Mobility.STATIC, true, true)));
        }

        // +8 central atrium skylight AREA_RECT panels above the reflecting pool
        for (int sx = 0; sx < 2; sx++) {
            for (int sz = 0; sz < 4; sz++) {
                activeSceneHandles.add(SceneLights.add(level, SceneLights.Spec.areaRect(
                        new Vec3(x0 + 13.5 + sx * 4.5, y0 + h - 0.08, z0 + 10.5 + sz * 3.5),
                        new Vec3(1, 0, 0), new Vec3(0, 0, 1), new Vec3(0, -1, 0),
                        2.5f, 2.2f, 0xA8D8FF, 0.40f, 18f, SceneLights.Mobility.STATIC, true, true)));
            }
        }
    }

    // ==================== WORLD BUILDER ====================

    private static void buildBenchmarkWorld(MinecraftServer server) {
        ServerLevel level = server.overworld();
        level.getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_WEATHER_CYCLE).set(false, server);
        level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, server);
        level.setDayTime(18000L);
        level.setWeatherParameters(1_000_000, 0, false, false);

        cinemaDisplays.clear();
        atriumDisplays.clear();
        outdoorDisplays.clear();

        buildStageHall(level, 0, 20, 0);
        buildCinemaGallery(level, 160, 20, 0);
        buildArchitecturalAtrium(level, 320, 20, 0, true);
        buildArchitecturalAtrium(level, 480, 20, 0, false);
        buildOutdoorConcertVenue(level, 640, -61, 20);
        LOG.info("[CMS-BENCH] Built all 5 benchmark buildings cleanly.");
    }

    /**
     * Building 5: Open outdoor superflat concert screen reproducing the user's real-world front-on FPS drop:
     * 28x12 main DisplayBlock (range 64!) facing West (-X) + 10x6 background DisplayBlock + 2 dense rows of
     * dark leaves/bushes, 2 rows of oak stairs, 8 rows of stone slabs, oak fences, cherry doors, and 1 entity.
     */
    private static void buildOutdoorConcertVenue(ServerLevel level, int x0, int groundY, int z0) {
        // Main 28x12 DisplayBlock at x = x0, facing WEST (-X), spanning z = z0 .. z0+28, y = groundY+1 .. groundY+13
        BlockPos mainAnchor = new BlockPos(x0, groundY + 1, z0);
        level.setBlock(mainAnchor, DisplayFeature.DISPLAY.get().defaultBlockState()
                .setValue(DisplayBlock.FACING, Direction.WEST), Block.UPDATE_ALL);
        if (level.getBlockEntity(mainAnchor) instanceof DisplayBlock.Entity display) {
            display.resize(28 * DisplayBlock.UNIT, 12 * DisplayBlock.UNIT, DisplayBlock.Ratio.FREE);
            display.setLighting(100, 100);
        }
        outdoorDisplays.add(mainAnchor);

        // Secondary 10x6 DisplayBlock in the background left (also facing WEST)
        BlockPos subAnchor = new BlockPos(x0 + 18, groundY + 6, z0 - 22);
        level.setBlock(subAnchor, DisplayFeature.DISPLAY.get().defaultBlockState()
                .setValue(DisplayBlock.FACING, Direction.WEST), Block.UPDATE_ALL);
        if (level.getBlockEntity(subAnchor) instanceof DisplayBlock.Entity display) {
            display.resize(10 * DisplayBlock.UNIT, 6 * DisplayBlock.UNIT, DisplayBlock.Ratio.FREE);
            display.setLighting(100, 100);
        }
        outdoorDisplays.add(subAnchor);

        // Dense front rows directly in front of main screen (x = x0-2 .. x0-20, z = z0+1 .. z0+27)
        for (int z = z0 + 1; z <= z0 + 27; z++) {
            // 2 dense rows of dark bushes/leaves right in front of the screen
            level.setBlock(new BlockPos(x0 - 2, groundY + 1, z), Blocks.SPRUCE_LEAVES.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(new BlockPos(x0 - 3, groundY + 1, z), Blocks.AZALEA.defaultBlockState(), Block.UPDATE_CLIENTS);
            // 2 rows of oak stairs (seating)
            if (z % 2 == 0) {
                level.setBlock(new BlockPos(x0 - 5, groundY + 1, z),
                        Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST), Block.UPDATE_CLIENTS);
                level.setBlock(new BlockPos(x0 - 7, groundY + 1, z),
                        Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST), Block.UPDATE_CLIENTS);
            }
            // 6 rows of stone slabs
            for (int r = 0; r < 6; r++) {
                if ((z + r) % 2 == 0) {
                    level.setBlock(new BlockPos(x0 - 9 - r * 2, groundY + 1, z),
                            Blocks.SMOOTH_STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM), Block.UPDATE_CLIENTS);
                }
            }
            // Row of oak fences
            if (z % 2 == 1) {
                level.setBlock(new BlockPos(x0 - 21, groundY + 1, z), Blocks.OAK_FENCE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            // Row of cherry doors (cutout alpha!) right in front of the camera
            if (z % 2 == 0) {
                BlockPos dp = new BlockPos(x0 - 23, groundY + 1, z);
                level.setBlock(dp, Blocks.CHERRY_DOOR.defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.WEST).setValue(DoorBlock.OPEN, false)
                        .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), Block.UPDATE_CLIENTS);
                level.setBlock(dp.above(), Blocks.CHERRY_DOOR.defaultBlockState()
                        .setValue(DoorBlock.FACING, Direction.WEST).setValue(DoorBlock.OPEN, false)
                        .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_CLIENTS);
            }
        }
        // Stationary villager standing in front of screen (reproduces active BodyCount = 1 like creative player)
        Villager v = EntityType.VILLAGER.create(level);
        if (v != null) {
            v.setPos(x0 - 16.0, groundY + 1.0, z0 + 14.0);
            v.setNoAi(true);
            v.setInvulnerable(true);
            v.setSilent(true);
            level.addFreshEntity(v);
        }
    }

    /** Building 1: 26x10x26 hall + 2 sealed decoy rooms + 24 hanging StageLightBlocks (12 SPOT + 12 WASH). */
    private static void buildStageHall(ServerLevel level, int x0, int y0, int z0) {
        int w = 26, h = 10, d = 26;
        // Main hall shell
        fillBox(level, x0, y0, z0, x0 + w, y0 + h, z0 + d, Blocks.STONE_BRICKS.defaultBlockState());
        fillBox(level, x0 + 1, y0 + 1, z0 + 1, x0 + w - 1, y0 + h - 1, z0 + d - 1, Blocks.AIR.defaultBlockState());
        // Polished deepslate + quartz checkered floor
        for (int x = x0 + 1; x < x0 + w; x++) {
            for (int z = z0 + 1; z < z0 + d; z++) {
                BlockState floor = ((x + z) % 4 == 0)
                        ? Blocks.QUARTZ_BLOCK.defaultBlockState()
                        : Blocks.POLISHED_DEEPSLATE.defaultBlockState();
                level.setBlock(new BlockPos(x, y0, z), floor, Block.UPDATE_CLIENTS);
            }
        }
        // Architectural pillars, stairs, slabs, fences inside hall
        int[] px = {x0 + 7, x0 + 13, x0 + 19};
        int[] pz = {z0 + 7, z0 + 13, z0 + 19};
        for (int cx : px) {
            for (int cz : pz) {
                fillBox(level, cx, y0 + 1, cz, cx, y0 + h - 1, cz, Blocks.QUARTZ_PILLAR.defaultBlockState());
                level.setBlock(new BlockPos(cx + 1, y0 + 1, cz),
                        Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.WEST), Block.UPDATE_CLIENTS);
                level.setBlock(new BlockPos(cx, y0 + 1, cz + 1),
                        Blocks.STONE_BRICK_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM), Block.UPDATE_CLIENTS);
            }
        }
        // Central stage platform with steps & fence rails
        fillBox(level, x0 + 10, y0 + 1, z0 + 10, x0 + 16, y0 + 1, z0 + 16, Blocks.POLISHED_ANDESITE.defaultBlockState());
        for (int x = x0 + 10; x <= x0 + 16; x++) {
            level.setBlock(new BlockPos(x, y0 + 1, z0 + 9),
                    Blocks.POLISHED_ANDESITE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.SOUTH), Block.UPDATE_CLIENTS);
            level.setBlock(new BlockPos(x, y0 + 2, z0 + 16), Blocks.OAK_FENCE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }

        // Two sealed decoy rooms directly behind east & south walls (stress tests BFS vs AABB scan)
        buildSealedDecoyRoom(level, x0 + w + 1, y0, z0, 10, h, d);
        buildSealedDecoyRoom(level, x0, y0, z0 + d + 1, w, h, 10);

        // Lighting console tucked near corner
        BlockPos consolePos = new BlockPos(x0 + 2, y0 + 1, z0 + d - 3);
        ConsoleLayout.place(level, consolePos, Direction.NORTH, Block.UPDATE_ALL);
        LightingConsoleBlock.Entity console = (LightingConsoleBlock.Entity) level.getBlockEntity(consolePos);
        console.updateStructure();
        console.settings.enabled = true;
        console.settings.master = 1.0f;

        int[] palette = {0xFFD490, 0xD8EEFF, 0xFF9448, 0x60D8FF};
        for (int g = 0; g < 4; g++) {
            var grp = console.settings.groups[g];
            grp.brightness = 1.0f;
            grp.range = 28f;
            grp.spread = g % 2 == 0 ? 28f : 42f;
            grp.pattern = g % 2 == 0 ? LightingSettings.Pattern.SPOT : LightingSettings.Pattern.WASH;
            grp.motion = LightingSettings.Motion.FIXED;
            grp.tilt = 60f;
            grp.pan = (g - 1.5f) * 12f;
            grp.colors[0] = palette[g];
            grp.colorCount = 1;
        }

        // 24 hanging stage lights across 4x6 ceiling grid
        int idx = 0;
        for (int gx = 0; gx < 4; gx++) {
            for (int gz = 0; gz < 6; gz++) {
                BlockPos lp = new BlockPos(x0 + 4 + gx * 6, y0 + h - 1, z0 + 3 + gz * 4);
                Direction facing = (gz % 2 == 0) ? Direction.SOUTH : Direction.NORTH;
                level.setBlock(lp, LightingFeature.STAGE_LIGHT.get().defaultBlockState()
                        .setValue(StageLightBlock.HANGING, true)
                        .setValue(StageLightBlock.FACING, facing), Block.UPDATE_ALL);
                if (level.getBlockEntity(lp) instanceof StageLightBlock.Entity lamp) {
                    console.bind(lamp, idx % 4);
                }
                idx++;
            }
        }
        console.changed();
    }

    /** Building 2: 20x10x24 gallery/cinema with large 8x4.5 display, glossy floor, water, sub-block obstacles, 3 zombies, and 3 sealed decoy rooms. */
    private static void buildCinemaGallery(ServerLevel level, int x0, int y0, int z0) {
        int w = 20, h = 10, d = 24;
        fillBox(level, x0, y0, z0, x0 + w, y0 + h, z0 + d, Blocks.DEEPSLATE_BRICKS.defaultBlockState());
        fillBox(level, x0 + 1, y0 + 1, z0 + 1, x0 + w - 1, y0 + h - 1, z0 + d - 1, Blocks.AIR.defaultBlockState());

        // Glossy floor mix: polished quartz, smooth stone, iron strips, blue ice strip, shallow water pool
        for (int x = x0 + 1; x < x0 + w; x++) {
            for (int z = z0 + 1; z < z0 + d; z++) {
                BlockState floor;
                if (x >= x0 + 7 && x <= x0 + 13 && z >= z0 + 11 && z <= z0 + 16) {
                    level.setBlock(new BlockPos(x, y0 - 1, z), Blocks.POLISHED_DEEPSLATE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    floor = Blocks.WATER.defaultBlockState();
                } else if (x == x0 + 4 || x == x0 + 16) {
                    floor = Blocks.IRON_BLOCK.defaultBlockState();
                } else if (z == z0 + 9) {
                    floor = Blocks.BLUE_ICE.defaultBlockState();
                } else if ((x + z) % 2 == 0) {
                    floor = Blocks.QUARTZ_BLOCK.defaultBlockState();
                } else {
                    floor = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
                }
                level.setBlock(new BlockPos(x, y0, z), floor, Block.UPDATE_CLIENTS);
            }
        }

        // Interior architectural obstacles (4x4x4 sub-block shadows + unsure penumbra edges)
        // Two columns casting rich soft penumbras
        fillBox(level, x0 + 5, y0 + 1, z0 + 7, x0 + 5, y0 + h - 1, z0 + 7, Blocks.QUARTZ_PILLAR.defaultBlockState());
        fillBox(level, x0 + 15, y0 + 1, z0 + 7, x0 + 15, y0 + h - 1, z0 + 7, Blocks.QUARTZ_PILLAR.defaultBlockState());
        // Bench of stairs & slabs & fences in middle
        for (int x = x0 + 6; x <= x0 + 14; x += 2) {
            level.setBlock(new BlockPos(x, y0 + 1, z0 + 10), Blocks.OAK_FENCE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (int x = x0 + 3; x <= x0 + 6; x++) {
            level.setBlock(new BlockPos(x, y0 + 1, z0 + 13),
                    Blocks.STONE_BRICK_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH), Block.UPDATE_CLIENTS);
            level.setBlock(new BlockPos(x, y0 + 1, z0 + 15),
                    Blocks.SMOOTH_QUARTZ_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.BOTTOM), Block.UPDATE_CLIENTS);
        }
        // Partially open oak door casting thin shadow
        BlockPos doorPos = new BlockPos(x0 + 14, y0 + 1, z0 + 13);
        level.setBlock(doorPos, Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.SOUTH).setValue(DoorBlock.OPEN, false)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER), Block.UPDATE_CLIENTS);
        level.setBlock(doorPos.above(), Blocks.OAK_DOOR.defaultBlockState()
                .setValue(DoorBlock.FACING, Direction.SOUTH).setValue(DoorBlock.OPEN, false)
                .setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER), Block.UPDATE_CLIENTS);

        // Glass divider pane on right for mirror reflection
        fillBox(level, x0 + 18, y0 + 2, z0 + 5, x0 + 18, y0 + 6, z0 + 14, Blocks.GLASS.defaultBlockState());

        // Three sealed decoy rooms behind East, West, and South walls (inside DisplayLight's 36-block range!)
        buildSealedDecoyRoom(level, x0 + w + 1, y0, z0, 12, h, d);
        buildSealedDecoyRoom(level, x0 - 13, y0, z0, 12, h, d);
        buildSealedDecoyRoom(level, x0, y0, z0 + d + 1, w, h, 12);

        // Large 8 x 4.5 DisplayBlock on North wall facing South (+Z)
        BlockPos displayAnchor = new BlockPos(x0 + 6, y0 + 2, z0 + 1);
        level.setBlock(displayAnchor, DisplayFeature.DISPLAY.get().defaultBlockState()
                .setValue(DisplayBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
        if (level.getBlockEntity(displayAnchor) instanceof DisplayBlock.Entity display) {
            display.resize(8 * DisplayBlock.UNIT, (int) Math.round(4.5 * DisplayBlock.UNIT), DisplayBlock.Ratio.FREE);
            display.setLighting(100, 100);
        }
        cinemaDisplays.add(displayAnchor);

        // 3 stationary villagers standing in front of screen casting model-box shadows (survive PEACEFUL)
        double[][] mobs = {{x0 + 7.5, y0 + 1, z0 + 6.5, 160}, {x0 + 10.5, y0 + 1, z0 + 8.5, 180}, {x0 + 13.0, y0 + 1, z0 + 6.0, -155}};
        for (double[] m : mobs) {
            Villager v = EntityType.VILLAGER.create(level);
            if (v != null) {
                v.setPos(m[0], m[1], m[2]);
                v.setYRot((float) m[3]);
                v.setYHeadRot((float) m[3]);
                v.setYBodyRot((float) m[3]);
                v.setNoAi(true);
                v.setInvulnerable(true);
                v.setSilent(true);
                level.addFreshEntity(v);
            }
        }
    }

    /** Building 3: 34x12x34 2-story architectural atrium with mezzanine, pillars, pool, decoy rooms, 32 downlights + 16 panel lights. */
    private static void buildArchitecturalAtrium(ServerLevel level, int x0, int y0, int z0, boolean placeLegacyFixtures) {
        int w = 34, h = 12, d = 34;
        fillBox(level, x0, y0, z0, x0 + w, y0 + h, z0 + d, Blocks.STONE_BRICKS.defaultBlockState());
        fillBox(level, x0 + 1, y0 + 1, z0 + 1, x0 + w - 1, y0 + h - 1, z0 + d - 1, Blocks.AIR.defaultBlockState());

        // Floor with polished quartz walkways & central reflecting pool
        for (int x = x0 + 1; x < x0 + w; x++) {
            for (int z = z0 + 1; z < z0 + d; z++) {
                if (x >= x0 + 13 && x <= x0 + 21 && z >= z0 + 13 && z <= z0 + 21) {
                    level.setBlock(new BlockPos(x, y0 - 1, z), Blocks.POLISHED_DEEPSLATE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    level.setBlock(new BlockPos(x, y0, z), Blocks.WATER.defaultBlockState(), Block.UPDATE_CLIENTS);
                } else {
                    BlockState floor = ((x % 4 == 0) || (z % 4 == 0))
                            ? Blocks.QUARTZ_BLOCK.defaultBlockState()
                            : Blocks.POLISHED_DEEPSLATE.defaultBlockState();
                    level.setBlock(new BlockPos(x, y0, z), floor, Block.UPDATE_CLIENTS);
                }
            }
        }

        // Second-floor perimeter mezzanine walkway at y = y0 + 6 (depth 6 blocks around all 4 sides)
        int my = y0 + 6;
        for (int x = x0 + 1; x < x0 + w; x++) {
            for (int z = z0 + 1; z < z0 + d; z++) {
                boolean rim = (x <= x0 + 6 || x >= x0 + w - 6 || z <= z0 + 6 || z >= z0 + d - 6);
                if (rim) {
                    level.setBlock(new BlockPos(x, my, z), Blocks.SMOOTH_QUARTZ.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
        // Glass balustrades around mezzanine opening
        for (int x = x0 + 6; x <= x0 + w - 6; x++) {
            level.setBlock(new BlockPos(x, my + 1, z0 + 6), Blocks.GLASS_PANE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(new BlockPos(x, my + 1, z0 + d - 6), Blocks.GLASS_PANE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (int z = z0 + 6; z <= z0 + d - 6; z++) {
            level.setBlock(new BlockPos(x0 + 6, my + 1, z), Blocks.GLASS_PANE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(new BlockPos(x0 + w - 6, my + 1, z), Blocks.GLASS_PANE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        // Grand columns supporting mezzanine & roof
        int[] cols = {x0 + 6, x0 + 14, x0 + 20, x0 + 28};
        int[] rows = {z0 + 6, z0 + 14, z0 + 20, z0 + 28};
        for (int cx : cols) {
            for (int cz : rows) {
                if (cx > x0 + 6 && cx < x0 + 28 && cz > z0 + 6 && cz < z0 + 28) continue;
                fillBox(level, cx, y0 + 1, cz, cx, y0 + h - 1, cz, Blocks.QUARTZ_PILLAR.defaultBlockState());
            }
        }
        // Grand staircase up to mezzanine on North-West side
        for (int step = 0; step < 6; step++) {
            for (int sx = x0 + 15; sx <= x0 + 19; sx++) {
                level.setBlock(new BlockPos(sx, y0 + 1 + step, z0 + 12 - step),
                        Blocks.QUARTZ_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.NORTH), Block.UPDATE_CLIENTS);
            }
        }
        // Sealed outer decoy rooms (realistic multi-room architectural surroundings)
        buildSealedDecoyRoom(level, x0 + w + 1, y0, z0, 10, h, d);
        buildSealedDecoyRoom(level, x0, y0, z0 - 11, w, h, 10);

        if (!placeLegacyFixtures) return;

        // Legacy lighting console driving 32 recessed StageLightBlock ceiling downlights
        BlockPos consolePos = new BlockPos(x0 + 2, y0 + 1, z0 + 2);
        ConsoleLayout.place(level, consolePos, Direction.SOUTH, Block.UPDATE_ALL);
        LightingConsoleBlock.Entity console = (LightingConsoleBlock.Entity) level.getBlockEntity(consolePos);
        console.updateStructure();
        console.settings.enabled = true;
        console.settings.master = 0.85f;

        int[] archColors = {0xFFE4B8, 0xFFF2DC, 0xDCEEFF, 0xFFD29A};
        for (int g = 0; g < 4; g++) {
            var grp = console.settings.groups[g];
            grp.brightness = 0.9f;
            grp.range = 18f;
            grp.spread = g < 2 ? 38f : 48f;
            grp.pattern = g < 2 ? LightingSettings.Pattern.SPOT : LightingSettings.Pattern.WASH;
            grp.motion = LightingSettings.Motion.FIXED;
            grp.tilt = 82f; // Straight architectural downlights
            grp.pan = 0f;
            grp.colors[0] = archColors[g];
            grp.colorCount = 1;
        }

        // 32 hanging downlights (16 high ceiling + 16 under-mezzanine)
        int lightIdx = 0;
        for (int gx = 0; gx < 4; gx++) {
            for (int gz = 0; gz < 4; gz++) {
                BlockPos high = new BlockPos(x0 + 5 + gx * 8, y0 + h - 1, z0 + 5 + gz * 8);
                level.setBlock(high, LightingFeature.STAGE_LIGHT.get().defaultBlockState()
                        .setValue(StageLightBlock.HANGING, true)
                        .setValue(StageLightBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
                if (level.getBlockEntity(high) instanceof StageLightBlock.Entity lamp) {
                    console.bind(lamp, lightIdx % 2);
                }
                lightIdx++;
            }
        }
        int[][] underMezz = {
                {3, 4}, {3, 12}, {3, 20}, {3, 28},
                {31, 4}, {31, 12}, {31, 20}, {31, 28},
                {10, 3}, {18, 3}, {26, 3}, {10, 31},
                {18, 31}, {26, 31}, {14, 3}, {22, 31}
        };
        for (int[] uv : underMezz) {
            BlockPos low = new BlockPos(x0 + uv[0], my - 1, z0 + uv[1]);
            level.setBlock(low, LightingFeature.STAGE_LIGHT.get().defaultBlockState()
                    .setValue(StageLightBlock.HANGING, true)
                    .setValue(StageLightBlock.FACING, Direction.SOUTH), Block.UPDATE_ALL);
            if (level.getBlockEntity(low) instanceof StageLightBlock.Entity lamp) {
                console.bind(lamp, 2 + (lightIdx % 2));
            }
            lightIdx++;
        }
        console.changed();

        // 16 architectural wall panel DisplayBlocks (4 on each wall)
        int[] offsets = {5, 12, 19, 26};
        for (int off : offsets) {
            placeArchPanel(level, new BlockPos(x0 + off, y0 + 8, z0 + 1), Direction.SOUTH, 3, 2);
            placeArchPanel(level, new BlockPos(x0 + off + 2, y0 + 8, z0 + d - 1), Direction.NORTH, 3, 2);
            placeArchPanel(level, new BlockPos(x0 + 1, y0 + 8, z0 + off + 2), Direction.EAST, 3, 2);
            placeArchPanel(level, new BlockPos(x0 + w - 1, y0 + 8, z0 + off), Direction.WEST, 3, 2);
        }
    }

    private static void placeArchPanel(ServerLevel level, BlockPos anchor, Direction facing, int w, int h) {
        level.setBlock(anchor, DisplayFeature.DISPLAY.get().defaultBlockState()
                .setValue(DisplayBlock.FACING, facing), Block.UPDATE_ALL);
        if (level.getBlockEntity(anchor) instanceof DisplayBlock.Entity display) {
            display.resize(w * DisplayBlock.UNIT, h * DisplayBlock.UNIT, DisplayBlock.Ratio.FREE);
            display.setLighting(0, 75);
        }
        atriumDisplays.add(anchor);
    }

    /** A sealed neighboring room full of complex geometry (stairs/slabs/pillars) to test BFS occlusion culling. */
    private static void buildSealedDecoyRoom(ServerLevel level, int x0, int y0, int z0, int w, int h, int d) {
        fillBox(level, x0, y0, z0, x0 + w, y0 + h, z0 + d, Blocks.COBBLESTONE.defaultBlockState());
        fillBox(level, x0 + 1, y0 + 1, z0 + 1, x0 + w - 1, y0 + h - 1, z0 + d - 1, Blocks.AIR.defaultBlockState());
        for (int x = x0 + 2; x < x0 + w - 1; x += 2) {
            for (int z = z0 + 2; z < z0 + d - 1; z += 2) {
                level.setBlock(new BlockPos(x, y0 + 1, z),
                        Blocks.OAK_STAIRS.defaultBlockState().setValue(StairBlock.HALF, Half.BOTTOM), Block.UPDATE_CLIENTS);
                level.setBlock(new BlockPos(x, y0 + 3, z),
                        Blocks.STONE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP), Block.UPDATE_CLIENTS);
                if ((x + z) % 4 == 0) {
                    fillBox(level, x, y0 + 1, z, x, y0 + h - 2, z, Blocks.OAK_FENCE.defaultBlockState());
                }
            }
        }
    }

    private static void fillBox(ServerLevel level, int x0, int y0, int z0, int x1, int y1, int z1, BlockState state) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    pos.set(x, y, z);
                    level.setBlock(pos, state, Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    // ==================== STATS & JSON HELPERS ====================

    private static void addStats(Map<String, Object> out, String key, List<Double> samples) {
        if (samples.isEmpty()) return;
        out.put(key + "_avg", round3(mean(samples)));
        out.put(key + "_p50", round3(percentile(samples, 50)));
        out.put(key + "_p95", round3(percentile(samples, 95)));
        out.put(key + "_p99", round3(percentile(samples, 99)));
    }

    private static double mean(List<Double> values) {
        double sum = 0;
        for (double v : values) sum += v;
        return sum / values.size();
    }

    private static double percentile(List<Double> values, double pct) {
        double[] sorted = values.stream().mapToDouble(Double::doubleValue).sorted().toArray();
        int idx = Math.min(sorted.length - 1, Math.max(0, (int) Math.ceil(pct / 100.0 * sorted.length) - 1));
        return sorted[idx];
    }

    private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }
    private static double round3(double v) { return Math.round(v * 1000.0) / 1000.0; }

    @SuppressWarnings("unchecked")
    private static String toJson(Object value) {
        if (value == null) return "null";
        if (value instanceof Number || value instanceof Boolean) return value.toString();
        if (value instanceof String s) {
            return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        }
        if (value instanceof Map<?, ?> map) {
            StringBuilder sb = new StringBuilder("{\n");
            int i = 0;
            for (var e : map.entrySet()) {
                if (i++ > 0) sb.append(",\n");
                sb.append("  \"").append(e.getKey()).append("\": ").append(toJson(e.getValue()));
            }
            return sb.append("\n}").toString();
        }
        return "\"" + value + "\"";
    }
}
