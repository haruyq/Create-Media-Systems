package org.haruyq.createmediasystems.blocks.audio;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.VideoPlayerGameTests;
import org.haruyq.createmediasystems.stream.StreamPackets;
import org.haruyq.createmediasystems.stream.Streams;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.simibubi.create.content.contraptions.StructureTransform;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The speakers that fill part of a block: layers, half layers and slopes. */
@GameTestHolder(CreateMediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public class SpeakerShapeGameTests {
    private static final BlockPos FLOOR = new BlockPos(2, 1, 2);

    private static List<SpeakerShapeBlock> shapes() {
        return List.of(AudioFeature.SPEAKER_LAYER.get(), AudioFeature.SPEAKER_HALF_LAYER.get(), AudioFeature.SPEAKER_SLOPE.get());
    }

    /** The states a shape is ever in: a half layer's halves never lie along the way it faces, and a slope faces level. */
    private static List<BlockState> states(Block block) {
        return block.getStateDefinition().getPossibleStates().stream().filter(state -> {
            Direction.Axis facing = state.getValue(SpeakerBlock.FACING).getAxis();
            return state.hasProperty(SpeakerHalfLayerBlock.SPLIT) ? state.getValue(SpeakerHalfLayerBlock.SPLIT) != facing
                    : !state.hasProperty(SpeakerSlopeBlock.HALF) || facing.isHorizontal();
        }).toList();
    }

    private static VoxelShape shape(GameTestHelper helper, BlockState state) {
        return state.getShape(helper.getLevel(), helper.absolutePos(FLOOR));
    }

    /** A box between two corners given in sixteenths, wherever turning left each. */
    private static VoxelShape box(double ax, double ay, double az, double bx, double by, double bz) {
        return Block.box(Math.round(Math.min(ax, bx)), Math.round(Math.min(ay, by)), Math.round(Math.min(az, bz)),
                Math.round(Math.max(ax, bx)), Math.round(Math.max(ay, by)), Math.round(Math.max(az, bz)));
    }

    private static JsonObject json(String path) throws IOException {
        try (InputStream in = SpeakerBlock.class.getResourceAsStream("/assets/" + CreateMediaSystems.MOD_ID + "/" + path)) {
            if (in == null) {
                throw new IOException("No " + path);
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static <T extends Comparable<T>> String value(BlockState state, Property<T> property) {
        return property.getName(state.getValue(property));
    }

    private static boolean has(BlockState state, String name, String value) {
        Property<?> property = state.getBlock().getStateDefinition().getProperty(name);
        return property != null && value(state, property).equals(value);
    }

    /** What the blockstate file {@code blockstate} draws {@code state} with: models, each turned. */
    private static List<JsonObject> drawnWith(JsonObject blockstate, BlockState state) {
        List<JsonObject> models = new ArrayList<>();
        if (blockstate.has("variants")) {
            for (Map.Entry<String, JsonElement> variant : blockstate.getAsJsonObject("variants").entrySet()) {
                boolean all = true;
                for (String pair : variant.getKey().split(",")) {
                    all &= has(state, pair.split("=")[0], pair.split("=")[1]);
                }
                if (all) {
                    models.add(variant.getValue().getAsJsonObject());
                }
            }
        } else {
            for (JsonElement part : blockstate.getAsJsonArray("multipart")) {
                if (part.getAsJsonObject().getAsJsonObject("when").entrySet().stream()
                        .allMatch(when -> has(state, when.getKey(), when.getValue().getAsString()))) {
                    models.add(part.getAsJsonObject().getAsJsonObject("apply"));
                }
            }
        }
        return models;
    }

    /** A layer and a half layer are drawn where they are solid, whichever way they face and however deep they are. */
    @GameTest(template = "empty")
    public static void aStackIsDrawnWhereItIsSolid(GameTestHelper helper) throws IOException {
        for (Block block : List.of(AudioFeature.SPEAKER_LAYER.get(), AudioFeature.SPEAKER_HALF_LAYER.get())) {
            JsonObject blockstate = json("blockstates/" + BuiltInRegistries.BLOCK.getKey(block).getPath() + ".json");
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                VoxelShape drawn = Shapes.empty();
                for (JsonObject variant : drawnWith(blockstate, state)) {
                    // As the game turns a blockstate's model (BlockModelRotation).
                    Quaternionf turn = new Quaternionf().rotateYXZ(
                            (float) Math.toRadians(variant.has("y") ? -variant.get("y").getAsInt() : 0),
                            (float) Math.toRadians(variant.has("x") ? -variant.get("x").getAsInt() : 0), 0);
                    String model = variant.get("model").getAsString();
                    for (JsonElement element : json("models/" + model.substring(model.indexOf(':') + 1) + ".json")
                            .getAsJsonArray("elements")) {
                        Vector3f[] corners = new Vector3f[2];
                        for (int i = 0; i < 2; i++) {
                            var corner = element.getAsJsonObject().getAsJsonArray(i == 0 ? "from" : "to");
                            corners[i] = turn.transform(new Vector3f(corner.get(0).getAsFloat(), corner.get(1).getAsFloat(),
                                    corner.get(2).getAsFloat()).sub(8, 8, 8)).add(8, 8, 8);
                        }
                        drawn = Shapes.or(drawn, box(corners[0].x, corners[0].y, corners[0].z,
                                corners[1].x, corners[1].y, corners[1].z));
                    }
                }
                helper.assertTrue(!Shapes.joinIsNotEmpty(drawn, shape(helper, state), BooleanOp.NOT_SAME),
                        state + " is drawn at " + drawn.toAabbs() + " and solid at " + shape(helper, state).toAabbs());
            }
        }
        helper.succeed();
    }

    /**
     * Turned by a contraption about any axis and mirrored, every shape is solid, and sounds, where that puts it. A
     * slope that would stand upright stays as it was: there is none.
     */
    @GameTest(template = "empty")
    public static void aShapeTurnsWithItsContraption(GameTestHelper helper) {
        for (SpeakerShapeBlock block : shapes()) {
            for (BlockState state : states(block)) {
                for (Direction.Axis axis : Direction.Axis.values()) {
                    for (Rotation rotation : Rotation.values()) {
                        for (Mirror mirror : Mirror.values()) {
                            StructureTransform transform = new StructureTransform(BlockPos.ZERO, axis, rotation, mirror);
                            BlockState turned = transform.apply(state);
                            VoxelShape moved = Shapes.empty();
                            for (AABB part : shape(helper, state).toAabbs()) {
                                Vec3 a = transform.applyWithoutOffsetUncentered(new Vec3(part.minX, part.minY, part.minZ)
                                        .subtract(.5, .5, .5)).add(.5, .5, .5).scale(16);
                                Vec3 b = transform.applyWithoutOffsetUncentered(new Vec3(part.maxX, part.maxY, part.maxZ)
                                        .subtract(.5, .5, .5)).add(.5, .5, .5).scale(16);
                                moved = Shapes.or(moved, box(a.x, a.y, a.z, b.x, b.y, b.z));
                            }
                            String what = state + " turned " + rotation + " about " + axis + ", mirrored " + mirror;
                            if (!Shapes.joinIsNotEmpty(moved, shape(helper, turned), BooleanOp.NOT_SAME)) {
                                helper.assertTrue(block.aim(turned).distanceTo(
                                        transform.applyWithoutOffsetUncentered(block.aim(state))) < 1e-6,
                                        what + " sounds towards " + block.aim(turned));
                            } else {
                                helper.assertTrue(block instanceof SpeakerSlopeBlock && turned == state && axis.isHorizontal()
                                                && (rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90),
                                        what + " became " + turned);
                            }
                            if (axis == Direction.Axis.Y && mirror == Mirror.NONE) {
                                helper.assertTrue(state.rotate(rotation) == turned, what + " is not as the game turns it");
                            }
                            if (rotation == Rotation.NONE) {
                                helper.assertTrue(state.mirror(mirror) == turned, what + " is not as the game mirrors it");
                            }
                        }
                    }
                }
            }
        }
        helper.succeed();
    }

    private static UseOnContext click(Player player, BlockPos pos, Direction face, double x, double y, double z) {
        return new UseOnContext(player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atLowerCornerOf(pos).add(x, y, z), face, pos, false));
    }

    /** A player looking down, holding sixteen of {@code item}. */
    private static Player holding(GameTestHelper helper, GameType mode, Item item) {
        Player player = helper.makeMockPlayer(mode);
        player.setXRot(90);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(item, 16));
        return player;
    }

    private static int dropped(ServerLevel level, BlockPos pos) {
        return Block.getDrops(level.getBlockState(pos), level, pos, level.getBlockEntity(pos)).stream()
                .mapToInt(ItemStack::getCount).sum();
    }

    /**
     * Layers put on a layer's front fill the same block: one speaker still, linked and as loud as it was, that drops
     * every layer. On a full block the next is a block of its own, which plays what the one it was put against plays.
     * A sneaking wrench takes one layer back.
     */
    @GameTest(template = "empty")
    public static void layersPutOnALayerAreOneSpeaker(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.setBlock(FLOOR, Blocks.STONE);
        BlockPos floor = helper.absolutePos(FLOOR), at = floor.above(), source = helper.absolutePos(new BlockPos(0, 2, 0));
        LineMixerGameTests.playing(level, source);
        Player player = holding(helper, GameType.CREATIVE, AudioFeature.SPEAKER_LAYER_ITEM.get());
        player.getMainHandItem().useOn(click(player, floor, Direction.UP, .5, 1, .5));
        BlockState placed = level.getBlockState(at);
        helper.assertTrue(placed.is(AudioFeature.SPEAKER_LAYER.get()) && placed.getValue(SpeakerBlock.FACING) == Direction.UP
                && placed.getValue(SpeakerLayerBlock.LAYERS) == 1, "Put on a floor looking down: " + placed);
        SpeakerBlock.Entity speaker = (SpeakerBlock.Entity) level.getBlockEntity(at);
        try {
            speaker.configure(level, source, 0.5f, Streams.Channel.LEFT);
            for (int layers = 2; layers <= 8; layers++) {
                player.getMainHandItem().useOn(click(player, at, Direction.UP, .5, (layers - 1) / 8.0, .5));
                helper.assertTrue(level.getBlockState(at).getValue(SpeakerLayerBlock.LAYERS) == layers,
                        "A layer on " + (layers - 1) + ": " + level.getBlockState(at));
                helper.assertTrue(level.getBlockEntity(at) == speaker, "Another speaker at " + layers + " layers");
            }
            helper.assertTrue(speaker.source().filter(source::equals).isPresent() && speaker.volume() == 0.5f
                    && speaker.channel() == Streams.Channel.LEFT, "Its link, volume or channel changed with its layers");
            helper.assertTrue(dropped(level, at) == 8, "Eight layers drop " + dropped(level, at));

            player.getMainHandItem().useOn(click(player, at, Direction.UP, .5, 1, .5));
            helper.assertTrue(level.getBlockState(at).getValue(SpeakerLayerBlock.LAYERS) == 8
                    && level.getBlockState(at.above()).is(AudioFeature.SPEAKER_LAYER.get())
                    && level.getBlockEntity(at.above()) instanceof SpeakerBlock.Entity next
                    && next.source().filter(source::equals).isPresent() && next.volume() == 0.5f
                    && next.channel() == Streams.Channel.LEFT, "A ninth layer: " + level.getBlockState(at.above()));

            Player wrencher = helper.makeMockPlayer(GameType.SURVIVAL);
            AudioFeature.SPEAKER_LAYER.get().onSneakWrenched(level.getBlockState(at), click(wrencher, at, Direction.NORTH, .5, .5, 0));
            helper.assertTrue(level.getBlockState(at).getValue(SpeakerLayerBlock.LAYERS) == 7
                    && wrencher.getInventory().countItem(AudioFeature.SPEAKER_LAYER_ITEM.get()) == 1
                    && level.getBlockEntity(at) == speaker, "A wrench took: " + level.getBlockState(at));
        } finally {
            Streams.stop(speaker);
            if (level.getBlockEntity(at.above()) instanceof SpeakerBlock.Entity next) {
                Streams.stop(next);
            }
        }
        helper.succeed();
    }

    /**
     * A half layer's item adds to the half clicked: on its front, on the block behind an empty half, and on the step
     * between its halves. Any other side takes a block beside it.
     */
    @GameTest(template = "empty")
    public static void aHalfLayerGrowsOnTheHalfClicked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.setBlock(FLOOR, Blocks.STONE);
        BlockPos floor = helper.absolutePos(FLOOR), at = floor.above();
        SpeakerHalfLayerBlock block = AudioFeature.SPEAKER_HALF_LAYER.get();
        Player player = holding(helper, GameType.CREATIVE, AudioFeature.SPEAKER_HALF_LAYER_ITEM.get());
        BlockState expected = block.defaultBlockState().setValue(SpeakerBlock.FACING, Direction.UP)
                .setValue(SpeakerHalfLayerBlock.SPLIT, Direction.Axis.X).setValue(SpeakerHalfLayerBlock.NEGATIVE, 1)
                .setValue(SpeakerHalfLayerBlock.POSITIVE, 0);

        player.getMainHandItem().useOn(click(player, floor, Direction.UP, .25, 1, .5));
        helper.assertTrue(level.getBlockState(at) == expected, "Put on the west of a floor: " + level.getBlockState(at));
        var speaker = level.getBlockEntity(at);

        player.getMainHandItem().useOn(click(player, floor, Direction.UP, .75, 1, .5));
        expected = expected.setValue(SpeakerHalfLayerBlock.POSITIVE, 1);
        helper.assertTrue(level.getBlockState(at) == expected, "On the floor behind its empty half: " + level.getBlockState(at));

        player.getMainHandItem().useOn(click(player, at, Direction.UP, .25, 1 / 8.0, .5));
        expected = expected.setValue(SpeakerHalfLayerBlock.NEGATIVE, 2);
        helper.assertTrue(level.getBlockState(at) == expected, "On its front: " + level.getBlockState(at));

        player.getMainHandItem().useOn(click(player, at, Direction.EAST, .5, 3 / 16.0, .5));
        expected = expected.setValue(SpeakerHalfLayerBlock.POSITIVE, 2);
        helper.assertTrue(level.getBlockState(at) == expected, "On the step between its halves: " + level.getBlockState(at));

        player.getMainHandItem().useOn(click(player, at, Direction.WEST, 0, 1 / 16.0, .5));
        helper.assertTrue(level.getBlockState(at) == expected && level.getBlockState(at.west()).is(block),
                "On its side: " + level.getBlockState(at) + " beside " + level.getBlockState(at.west()));
        helper.assertTrue(level.getBlockEntity(at) == speaker, "Another speaker once it grew");
        helper.assertTrue(dropped(level, at) == 4, "Two layers and two drop " + dropped(level, at));

        Player wrencher = helper.makeMockPlayer(GameType.SURVIVAL);
        block.onSneakWrenched(level.getBlockState(at), click(wrencher, at, Direction.UP, .75, 2 / 8.0, .5));
        helper.assertTrue(level.getBlockState(at) == expected.setValue(SpeakerHalfLayerBlock.POSITIVE, 1)
                && wrencher.getInventory().countItem(AudioFeature.SPEAKER_HALF_LAYER_ITEM.get()) == 1,
                "A wrench on its east half took: " + level.getBlockState(at));
        helper.succeed();
    }

    /** A slope under a ceiling, its front to the east, is heard loudest down and to the east of it. */
    @GameTest(template = "empty")
    public static void aSlopeSoundsTheWayItSlopes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos source = helper.absolutePos(new BlockPos(1, 2, 1)), at = helper.absolutePos(new BlockPos(3, 3, 3));
        LineMixerGameTests.playing(level, source);
        level.setBlockAndUpdate(at, AudioFeature.SPEAKER_SLOPE.get().defaultBlockState()
                .setValue(SpeakerBlock.FACING, Direction.EAST).setValue(SpeakerSlopeBlock.HALF, Half.TOP));
        SpeakerBlock.Entity speaker = (SpeakerBlock.Entity) level.getBlockEntity(at);
        List<CustomPacketPayload> received = new ArrayList<>();
        ServerPlayer listener = VideoPlayerGameTests.listener(level, at, received);
        try {
            speaker.configure(level, source, 1, Streams.Channel.MIX);
            Streams.Sound sound = received.stream().filter(p -> p instanceof StreamPackets.PlayAtBlock play && play.pos().equals(at))
                    .map(p -> ((StreamPackets.PlayAtBlock) p).sound()).findFirst().orElse(null);
            helper.assertTrue(sound != null && sound.aim().filter(aim -> aim.distanceTo(new Vec3(1, -1, 0).normalize()) < 1e-6)
                    .isPresent(), "The slope sounds " + sound);
            double before = sound.directivity(sound.origin().add(5, -5, 0)), level5 = sound.directivity(sound.origin().add(5, 0, 0)),
                    behind = sound.directivity(sound.origin().add(-5, 5, 0));
            helper.assertTrue(Math.abs(before - 1) < 1e-6 && before > level5 && level5 > behind,
                    "Heard " + before + " before its slope, " + level5 + " level with it, " + behind + " behind");
        } finally {
            Streams.stop(speaker);
            level.removePlayerImmediately(listener, Entity.RemovalReason.DISCARDED);
        }
        helper.succeed();
    }
}
