package org.haruyq.createmediasystems.blocks.speaker.model301v;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.blocks.audio.AudioFeature;
import org.haruyq.createmediasystems.blocks.audio.SpeakerBlock;
import org.haruyq.createmediasystems.stream.Streams;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The BOZE 301V: how it is placed, what a wrench does to it, and its shape against its model. */
@GameTestHolder(CreateMediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public class Speaker301vGameTests {
    private static final BlockPos FLOOR = new BlockPos(2, 1, 2);

    private static Speaker301vBlock block() {
        return Speaker301vFeature.BLOCK.get();
    }

    private static UseOnContext click(Player player, BlockPos pos, Direction face) {
        return new UseOnContext(player, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos).relative(face, 0.5), face, pos, false));
    }

    /** Placed against the block above it hangs; placed on a floor or against a wall it stands. It faces its player. */
    @GameTest(template = "empty")
    public static void itHangsOnlyUnderTheBlockItIsPlacedAgainst(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos floor = helper.absolutePos(FLOOR), ceiling = floor.above(3), wall = floor.above().east(2);
        level.setBlockAndUpdate(floor, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(ceiling, Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(wall, Blocks.STONE.defaultBlockState());
        // A mock player looks south.
        Player player = helper.makeMockPlayer(GameType.CREATIVE);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Speaker301vFeature.ITEM.get(), 3));
        player.getMainHandItem().useOn(click(player, ceiling, Direction.DOWN));
        player.getMainHandItem().useOn(click(player, floor, Direction.UP));
        player.getMainHandItem().useOn(click(player, wall, Direction.WEST));
        BlockState standing = block().defaultBlockState();
        helper.assertTrue(level.getBlockState(ceiling.below()) == standing.setValue(Speaker301vBlock.HANGING, true),
                "Under a ceiling: " + level.getBlockState(ceiling.below()));
        helper.assertTrue(level.getBlockState(floor.above()) == standing, "On a floor: " + level.getBlockState(floor.above()));
        helper.assertTrue(level.getBlockState(wall.west()) == standing, "Against a wall: " + level.getBlockState(wall.west()));
        // What a range quill takes for a speaker (see RangeQuillHandler).
        helper.assertTrue(level.getBlockEntity(floor.above()) instanceof SpeakerBlock.Entity
                && AudioFeature.SPEAKER_ENTITY.get().isValid(standing), "It is no speaker");
        helper.succeed();
    }

    /**
     * A wrench on its front or back makes it the other one of its pair; on any other side it turns it a quarter,
     * level. The speaker stays the one it was. A mirror image of it is the other one of its pair.
     */
    @GameTest(template = "empty")
    public static void aWrenchSwapsItsEndsOrTurnsIt(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos at = helper.absolutePos(FLOOR);
        BlockState placed = block().defaultBlockState().setValue(Speaker301vBlock.HANGING, true);
        level.setBlockAndUpdate(at, placed);
        SpeakerBlock.Entity speaker = (SpeakerBlock.Entity) level.getBlockEntity(at);
        speaker.configure(level, null, 0.5f, Streams.Channel.RIGHT);
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);

        block().onWrenched(level.getBlockState(at), click(player, at, Direction.NORTH));
        helper.assertTrue(level.getBlockState(at) == placed.setValue(Speaker301vBlock.MIRRORED, true),
                "A wrench on its front: " + level.getBlockState(at));
        block().onWrenched(level.getBlockState(at), click(player, at, Direction.SOUTH));
        helper.assertTrue(level.getBlockState(at) == placed, "A wrench on its back: " + level.getBlockState(at));
        block().onWrenched(level.getBlockState(at), click(player, at, Direction.NORTH));

        Direction facing = Direction.NORTH;
        for (int turn = 0; turn < 8; turn++) {
            // Its top, its bottom, and the sides that are not its front or back.
            Direction side = switch (turn % 4) {
                case 0 -> Direction.UP;
                case 1 -> Direction.DOWN;
                case 2 -> facing.getClockWise();
                default -> facing.getCounterClockWise();
            };
            block().onWrenched(level.getBlockState(at), click(player, at, side));
            facing = facing.getClockWise();
            helper.assertTrue(level.getBlockState(at) == placed.setValue(Speaker301vBlock.MIRRORED, true)
                    .setValue(SpeakerBlock.FACING, facing), "A wrench on its " + side + ": " + level.getBlockState(at));
        }
        helper.assertTrue(level.getBlockEntity(at) == speaker && speaker.volume() == 0.5f
                && speaker.channel() == Streams.Channel.RIGHT, "The wrench changed the speaker");

        for (BlockState state : block().getStateDefinition().getPossibleStates()) {
            for (Mirror mirror : new Mirror[] {Mirror.LEFT_RIGHT, Mirror.FRONT_BACK}) {
                helper.assertTrue(state.mirror(mirror).getValue(Speaker301vBlock.MIRRORED) != state.getValue(Speaker301vBlock.MIRRORED),
                        mirror + " left " + state + " the same one of its pair");
            }
            helper.assertTrue(state.rotate(Rotation.CLOCKWISE_90).getValue(Speaker301vBlock.MIRRORED)
                    == state.getValue(Speaker301vBlock.MIRRORED), "A turn changed " + state);
        }
        helper.succeed();
    }

    /**
     * Its shape is the box its model fills, standing and hanging and whichever way it faces, and it sounds from the
     * middle of its front, the way it faces.
     */
    @GameTest(template = "empty")
    public static void itsShapeIsItsModels(GameTestHelper helper) throws IOException {
        BlockPos at = helper.absolutePos(FLOOR);
        for (boolean hanging : new boolean[] {false, true}) {
            AABB model = bounds(hanging ? "hanging" : "standing");
            BlockState north = block().defaultBlockState().setValue(Speaker301vBlock.HANGING, hanging);
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                BlockState state = north.setValue(SpeakerBlock.FACING, facing);
                AABB shape = state.getShape(helper.getLevel(), at).bounds();
                // The model is drawn facing north and turned about the block's middle.
                boolean alongX = facing.getAxis() == Direction.Axis.X;
                AABB turned = alongX ? new AABB(model.minZ, model.minY, model.minX, model.maxZ, model.maxY, model.maxX) : model;
                helper.assertTrue(near(shape.minX, turned.minX) && near(shape.maxX, turned.maxX) && near(shape.minY, turned.minY)
                        && near(shape.maxY, turned.maxY) && near(shape.minZ, turned.minZ) && near(shape.maxZ, turned.maxZ),
                        state + " is shaped " + shape + ", drawn " + turned);

                Vec3 mouth = block().mouth(at, state).subtract(Vec3.atLowerCornerOf(at));
                Vec3 front = new Vec3(0.5, (hanging ? Speaker301vBlock.HUNG : 0) / 16 + Speaker301vBlock.HEIGHT / 32, 0.5)
                        .relative(facing, 0.5 - model.minZ);
                helper.assertTrue(mouth.distanceTo(front) < 1e-4, state + " sounds from " + mouth + ", its front is at " + front);
                helper.assertTrue(block().aim(state).distanceTo(Vec3.atLowerCornerOf(facing.getNormal())) < 1e-4,
                        state + " is loudest towards " + block().aim(state));
            }
        }
        helper.succeed();
    }

    private static boolean near(double a, double b) {
        return Math.abs(a - b) < 1e-4;
    }

    /** The box round every corner of the OBJ model {@code name}. */
    private static AABB bounds(String name) throws IOException {
        String path = "/assets/" + CreateMediaSystems.MOD_ID + "/models/block/speaker/301v/" + name + ".obj";
        double[] min = {1, 1, 1}, max = {0, 0, 0};
        try (InputStream in = Speaker301vBlock.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("No " + path);
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                if (line.startsWith("v ")) {
                    String[] parts = line.split(" ");
                    for (int axis = 0; axis < 3; axis++) {
                        double value = Double.parseDouble(parts[axis + 1]);
                        min[axis] = Math.min(min[axis], value);
                        max[axis] = Math.max(max[axis], value);
                    }
                }
            }
        }
        return new AABB(min[0], min[1], min[2], max[0], max[1], max[2]);
    }
}
