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
import org.haruyq.createmediasystems.blocks.speaker.model301v.Speaker301vFeature;
import org.haruyq.createmediasystems.stream.StreamPackets;
import org.haruyq.createmediasystems.stream.Streams;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.google.gson.JsonArray;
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

/**
 * The speakers that fill part of a block: layers, half layers and slopes. With them the cabinet behind their layers,
 * and the grille of the speaker itself.
 */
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

    /** The models a blockstate names may take their boxes from the model they are made from. */
    private static JsonArray elements(String model) throws IOException {
        JsonObject json = json("models/" + model.substring(model.indexOf(':') + 1) + ".json");
        return json.has("elements") ? json.getAsJsonArray("elements") : elements(json.get("parent").getAsString());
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

    /**
     * A layer, a half layer and a cabinet are drawn where they are solid, whichever way they face and however deep
     * they are.
     */
    @GameTest(template = "empty")
    public static void aStackIsDrawnWhereItIsSolid(GameTestHelper helper) throws IOException {
        for (Block block : List.of(AudioFeature.SPEAKER_LAYER.get(), AudioFeature.SPEAKER_HALF_LAYER.get(),
                AudioFeature.SPEAKER_CABINET.get())) {
            JsonObject blockstate = json("blockstates/" + BuiltInRegistries.BLOCK.getKey(block).getPath() + ".json");
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                VoxelShape drawn = Shapes.empty();
                for (JsonObject variant : drawnWith(blockstate, state)) {
                    // As the game turns a blockstate's model (BlockModelRotation).
                    Quaternionf turn = new Quaternionf().rotateYXZ(
                            (float) Math.toRadians(variant.has("y") ? -variant.get("y").getAsInt() : 0),
                            (float) Math.toRadians(variant.has("x") ? -variant.get("x").getAsInt() : 0), 0);
                    for (JsonElement element : elements(variant.get("model").getAsString())) {
                        // A cloth panel stands before the front and is not solid.
                        if (element.getAsJsonObject().getAsJsonObject("faces").entrySet().stream().allMatch(face ->
                                face.getValue().getAsJsonObject().get("texture").getAsString().equals("#panel"))) {
                            continue;
                        }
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
     * A sneaking wrench takes one layer back. A wrench on its front or back changes its grille, which a layer more or
     * less and a turn leave.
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
            for (Direction side : new Direction[] {Direction.UP, Direction.DOWN, Direction.UP}) {
                BlockState before = level.getBlockState(at);
                AudioFeature.SPEAKER_LAYER.get().onWrenched(before, click(player, at, side, .5, .5, .5));
                helper.assertTrue(level.getBlockState(at) == before.cycle(SpeakerLayerBlock.GRILLE)
                        && level.getBlockEntity(at) == speaker, "A wrench on its " + side + ": " + level.getBlockState(at));
            }
            helper.assertTrue(level.getBlockState(at).getValue(SpeakerLayerBlock.GRILLE) == CubeSpeakerBlock.Grille.PANEL,
                    "Three wrenches from the framed cloth: " + level.getBlockState(at));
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
            AudioFeature.SPEAKER_LAYER.get().onWrenched(level.getBlockState(at), click(wrencher, at, Direction.NORTH, .5, .5, 0));
            BlockState turned = level.getBlockState(at);
            helper.assertTrue(turned.getValue(SpeakerBlock.FACING) != Direction.UP
                    && turned.getValue(SpeakerLayerBlock.LAYERS) == 7
                    && turned.getValue(SpeakerLayerBlock.GRILLE) == CubeSpeakerBlock.Grille.PANEL
                    && level.getBlockState(at.above()).getValue(SpeakerLayerBlock.GRILLE) == CubeSpeakerBlock.Grille.FRAMED,
                    "Layers, a wrench on its side and a ninth layer: " + turned + ", " + level.getBlockState(at.above()));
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

    private static BlockState cabinet(Direction facing, Direction.Axis split) {
        return AudioFeature.SPEAKER_CABINET.get().defaultBlockState().setValue(SpeakerBlock.FACING, facing)
                .setValue(SpeakerCabinetBlock.SPLIT, split);
    }

    /**
     * Which ends of the rows of the block at {@code pos} run on: its low row's front and back, then its high row's.
     * A block of one row answers for that row twice.
     */
    private static String joined(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        StringBuilder ends = new StringBuilder();
        for (boolean high : new boolean[] {false, true}) {
            for (boolean front : new boolean[] {true, false}) {
                ends.append(SpeakerCabinetBlock.joins(level, pos, state, high, front) ? '1' : '0');
            }
        }
        return ends.toString();
    }

    /**
     * A row runs on into the block before or behind it where both reach the side between them, face the same way
     * and are split the same way; each half of a block by itself. A cabinet is drawn over all of its block.
     */
    @GameTest(template = "empty")
    public static void rowsRunOnWhereTheyTouch(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // Their fronts to the north: front is the block a cabinet stands behind, back the one behind that.
        BlockPos front = helper.absolutePos(new BlockPos(2, 2, 1)), middle = front.south(), back = middle.south();
        BlockState half = AudioFeature.SPEAKER_HALF_LAYER.get().defaultBlockState()
                .setValue(SpeakerBlock.FACING, Direction.NORTH).setValue(SpeakerHalfLayerBlock.SPLIT, Direction.Axis.Y);
        BlockState layer = AudioFeature.SPEAKER_LAYER.get().defaultBlockState().setValue(SpeakerBlock.FACING, Direction.NORTH);
        BlockState split = cabinet(Direction.NORTH, Direction.Axis.Y), whole = cabinet(Direction.NORTH, Direction.Axis.Z);

        level.setBlockAndUpdate(front, half.setValue(SpeakerHalfLayerBlock.NEGATIVE, 3).setValue(SpeakerHalfLayerBlock.POSITIVE, 0));
        level.setBlockAndUpdate(middle, split);
        level.setBlockAndUpdate(back, split);
        helper.assertTrue(joined(level, front).equals("0100"), "A low stack of three before a cabinet: " + joined(level, front));
        helper.assertTrue(joined(level, middle).equals("1101"), "A cabinet behind it, before another: " + joined(level, middle));
        helper.assertTrue(joined(level, back).equals("1010"), "The last cabinet: " + joined(level, back));

        level.setBlockAndUpdate(middle, half.setValue(SpeakerHalfLayerBlock.NEGATIVE, 8).setValue(SpeakerHalfLayerBlock.POSITIVE, 7));
        helper.assertTrue(joined(level, middle).equals("1101"), "A stack of eight and one of seven between: " + joined(level, middle));
        helper.assertTrue(joined(level, front).equals("0100"), "A low stack of three before them: " + joined(level, front));

        for (BlockState other : List.of(whole, cabinet(Direction.SOUTH, Direction.Axis.Y), cabinet(Direction.NORTH, Direction.Axis.X),
                cabinet(Direction.EAST, Direction.Axis.Y), layer.setValue(SpeakerLayerBlock.LAYERS, 8))) {
            level.setBlockAndUpdate(middle, other);
            helper.assertTrue(joined(level, front).equals("0000") && joined(level, back).equals("0000"),
                    "Before and behind " + other + ": " + joined(level, front) + ", " + joined(level, back));
        }

        level.setBlockAndUpdate(front, layer.setValue(SpeakerLayerBlock.LAYERS, 5));
        level.setBlockAndUpdate(middle, layer.setValue(SpeakerLayerBlock.LAYERS, 8));
        level.setBlockAndUpdate(back, whole);
        helper.assertTrue(joined(level, front).equals("0101") && joined(level, middle).equals("1111")
                        && joined(level, back).equals("1010"),
                "Layers before a one row cabinet: " + joined(level, front) + ", " + joined(level, middle) + ", " + joined(level, back));
        level.setBlockAndUpdate(middle, layer.setValue(SpeakerLayerBlock.LAYERS, 7));
        helper.assertTrue(joined(level, front).equals("0000") && joined(level, middle).equals("0101"),
                "Seven layers reach no front: " + joined(level, front) + ", " + joined(level, middle));
        helper.succeed();
    }

    /**
     * A cabinet is placed as the layers it is put against, or next to, face and are split, and with none is one
     * row. It turns with them, in a contraption too, and a wrench on its front splits it another way.
     */
    @GameTest(template = "empty")
    public static void aCabinetIsPlacedAndTurnedAsItsLayers(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        helper.setBlock(FLOOR, Blocks.STONE);
        BlockPos floor = helper.absolutePos(FLOOR), at = floor.above();
        SpeakerCabinetBlock block = AudioFeature.SPEAKER_CABINET.get();
        Player player = holding(helper, GameType.CREATIVE, AudioFeature.SPEAKER_CABINET_ITEM.get());

        player.getMainHandItem().useOn(click(player, floor, Direction.UP, .5, 1, .5));
        helper.assertTrue(level.getBlockState(at) == cabinet(Direction.UP, Direction.Axis.Y),
                "Put on a floor looking down: " + level.getBlockState(at));
        helper.assertTrue(level.getBlockEntity(at) == null && dropped(level, at) == 1, "A cabinet is no speaker and drops itself");

        BlockState half = AudioFeature.SPEAKER_HALF_LAYER.get().defaultBlockState().setValue(SpeakerBlock.FACING, Direction.WEST)
                .setValue(SpeakerHalfLayerBlock.SPLIT, Direction.Axis.Y).setValue(SpeakerHalfLayerBlock.NEGATIVE, 2);
        level.setBlockAndUpdate(at, half);
        player.getMainHandItem().useOn(click(player, at, Direction.EAST, 1, .5, .5));
        helper.assertTrue(level.getBlockState(at.east()) == cabinet(Direction.WEST, Direction.Axis.Y),
                "Put against the back of a half layer: " + level.getBlockState(at.east()));
        // Against the floor, beside that cabinet: as the cabinet, not as the stone.
        helper.setBlock(FLOOR.east().south(), Blocks.STONE);
        player.getMainHandItem().useOn(click(player, floor.east().south(), Direction.UP, .5, 1, .5));
        helper.assertTrue(level.getBlockState(at.east().south()) == cabinet(Direction.WEST, Direction.Axis.Y),
                "Put on a floor beside a cabinet: " + level.getBlockState(at.east().south()));
        level.setBlockAndUpdate(at, AudioFeature.SPEAKER_LAYER.get().defaultBlockState().setValue(SpeakerBlock.FACING, Direction.SOUTH));
        player.getMainHandItem().useOn(click(player, at, Direction.NORTH, .5, .5, 0));
        helper.assertTrue(level.getBlockState(at.north()) == cabinet(Direction.SOUTH, Direction.Axis.Z),
                "Put against the back of a layer: " + level.getBlockState(at.north()));

        for (Direction facing : Direction.values()) {
            for (Direction.Axis split : Direction.Axis.values()) {
                BlockState state = cabinet(facing, split);
                BlockState layers = split == facing.getAxis() ? null : half.setValue(SpeakerBlock.FACING, facing)
                        .setValue(SpeakerHalfLayerBlock.SPLIT, split);
                for (Direction.Axis axis : Direction.Axis.values()) {
                    for (Rotation rotation : Rotation.values()) {
                        for (Mirror mirror : Mirror.values()) {
                            StructureTransform transform = new StructureTransform(BlockPos.ZERO, axis, rotation, mirror);
                            BlockState turned = transform.apply(state);
                            String what = state + " turned " + rotation + " about " + axis + ", mirrored " + mirror + ": " + turned;
                            if (layers == null) {
                                helper.assertTrue(turned.getValue(SpeakerCabinetBlock.SPLIT)
                                        == turned.getValue(SpeakerBlock.FACING).getAxis(), what);
                            } else {
                                BlockState beside = transform.apply(layers);
                                helper.assertTrue(turned.getValue(SpeakerBlock.FACING) == beside.getValue(SpeakerBlock.FACING)
                                        && turned.getValue(SpeakerCabinetBlock.SPLIT) == beside.getValue(SpeakerHalfLayerBlock.SPLIT),
                                        what + " beside " + beside);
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

        BlockState state = cabinet(Direction.NORTH, Direction.Axis.Z);
        helper.assertTrue(block.getRotatedBlockState(state, Direction.SOUTH).getValue(SpeakerCabinetBlock.SPLIT) != Direction.Axis.Z
                        && block.getRotatedBlockState(state, Direction.SOUTH).getValue(SpeakerBlock.FACING) == Direction.NORTH,
                "A wrench on its back: " + block.getRotatedBlockState(state, Direction.SOUTH));
        helper.assertTrue(block.getRotatedBlockState(state, Direction.UP) == cabinet(Direction.EAST, Direction.Axis.X),
                "A wrench on its top: " + block.getRotatedBlockState(state, Direction.UP));
        helper.succeed();
    }

    /**
     * A wrench on a speaker's front or back changes its grille, through all three; the speaker stays the one it was,
     * linked and as loud. A wrench on another side turns the speaker and leaves its grille.
     */
    @GameTest(template = "empty")
    public static void aGrilleLeavesTheSpeakerAsItWas(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(FLOOR), source = helper.absolutePos(new BlockPos(0, 2, 0));
        LineMixerGameTests.playing(level, source);
        level.setBlockAndUpdate(at, AudioFeature.SPEAKER.get().defaultBlockState().setValue(SpeakerBlock.FACING, Direction.EAST));
        SpeakerBlock.Entity speaker = (SpeakerBlock.Entity) level.getBlockEntity(at);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        try {
            speaker.configure(level, source, 0.5f, Streams.Channel.RIGHT);
            for (CubeSpeakerBlock.Grille grille : new CubeSpeakerBlock.Grille[] {CubeSpeakerBlock.Grille.FRAMED,
                    CubeSpeakerBlock.Grille.PANEL, CubeSpeakerBlock.Grille.NONE, CubeSpeakerBlock.Grille.FRAMED}) {
                // Its front, and once its back.
                Direction side = grille == CubeSpeakerBlock.Grille.PANEL ? Direction.WEST : Direction.EAST;
                AudioFeature.SPEAKER.get().onWrenched(level.getBlockState(at), click(player, at, side, .5, .5, .5));
                BlockState state = level.getBlockState(at);
                helper.assertTrue(state.getValue(CubeSpeakerBlock.GRILLE) == grille
                        && state.getValue(SpeakerBlock.FACING) == Direction.EAST, "A wrench on its " + side + ": " + state);
            }
            AudioFeature.SPEAKER.get().onWrenched(level.getBlockState(at), click(player, at, Direction.UP, .5, .5, .5));
            BlockState turned = level.getBlockState(at);
            helper.assertTrue(turned.getValue(SpeakerBlock.FACING).getAxis() == Direction.Axis.Z
                    && turned.getValue(CubeSpeakerBlock.GRILLE) == CubeSpeakerBlock.Grille.FRAMED, "A wrench on its top: " + turned);
            helper.assertTrue(level.getBlockEntity(at) == speaker && speaker.source().filter(source::equals).isPresent()
                    && speaker.volume() == 0.5f && speaker.channel() == Streams.Channel.RIGHT, "The wrench changed the speaker");
            helper.assertTrue(turned.rotate(Rotation.CLOCKWISE_90).getValue(CubeSpeakerBlock.GRILLE) == CubeSpeakerBlock.Grille.FRAMED,
                    "A turn changed the grille");
        } finally {
            Streams.stop(speaker);
        }
        helper.succeed();
    }

    /** A layer put against the cabinet behind a linked speaker plays what that speaker plays. */
    @GameTest(template = "empty")
    public static void aLayerAgainstACabinetIsLinkedAsItsSpeaker(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(FLOOR).above(), source = helper.absolutePos(new BlockPos(0, 2, 0));
        LineMixerGameTests.playing(level, source);
        level.setBlockAndUpdate(at.north(), AudioFeature.SPEAKER_LAYER.get().defaultBlockState());
        level.setBlockAndUpdate(at, cabinet(Direction.NORTH, Direction.Axis.Z));
        SpeakerBlock.Entity speaker = (SpeakerBlock.Entity) level.getBlockEntity(at.north());
        Player player = holding(helper, GameType.CREATIVE, AudioFeature.SPEAKER_LAYER_ITEM.get());
        try {
            speaker.configure(level, source, 0.5f, Streams.Channel.LEFT);
            player.getMainHandItem().useOn(click(player, at, Direction.SOUTH, .5, .5, 1));
            helper.assertTrue(level.getBlockEntity(at.south()) instanceof SpeakerBlock.Entity placed
                    && placed.source().filter(source::equals).isPresent() && placed.volume() == 0.5f
                    && placed.channel() == Streams.Channel.LEFT, "Put against a cabinet: " + level.getBlockState(at.south()));
        } finally {
            Streams.stop(speaker);
            if (level.getBlockEntity(at.south()) instanceof SpeakerBlock.Entity placed) {
                Streams.stop(placed);
            }
        }
        helper.succeed();
    }

    /** A 301V is a speaker by itself, no part of a built one: a layer put against a linked one is not linked. */
    @GameTest(template = "empty")
    public static void aLayerAgainstA301vIsNotLinked(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(FLOOR).above(), source = helper.absolutePos(new BlockPos(0, 2, 0));
        LineMixerGameTests.playing(level, source);
        level.setBlockAndUpdate(at, Speaker301vFeature.BLOCK.get().defaultBlockState());
        SpeakerBlock.Entity speaker = (SpeakerBlock.Entity) level.getBlockEntity(at);
        Player player = holding(helper, GameType.CREATIVE, AudioFeature.SPEAKER_LAYER_ITEM.get());
        try {
            speaker.configure(level, source, 0.5f, Streams.Channel.LEFT);
            helper.assertTrue(speaker.source().filter(source::equals).isPresent(), "The 301V was not linked");
            player.getMainHandItem().useOn(click(player, at, Direction.SOUTH, .5, .5, 1));
            helper.assertTrue(level.getBlockEntity(at.south()) instanceof SpeakerBlock.Entity placed
                    && placed.source().isEmpty(), "Put against a 301V: " + level.getBlockState(at.south()));
        } finally {
            Streams.stop(speaker);
            if (level.getBlockEntity(at.south()) instanceof SpeakerBlock.Entity placed) {
                Streams.stop(placed);
            }
        }
        helper.succeed();
    }
}
