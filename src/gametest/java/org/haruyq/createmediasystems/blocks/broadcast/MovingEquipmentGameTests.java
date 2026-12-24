package org.haruyq.createmediasystems.blocks.broadcast;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.contraptions.bearing.MechanicalBearingBlockEntity;
import com.simibubi.create.content.contraptions.glue.SuperGlueEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.items.launcher.DiscProjectile;

@GameTestHolder(CreateMediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public final class MovingEquipmentGameTests {
    private static MechanicalBearingBlockEntity bearing(GameTestHelper h, BlockPos base) {
        var level = h.getLevel();
        var at = base.below();
        level.setBlockAndUpdate(at, AllBlocks.MECHANICAL_BEARING.getDefaultState().setValue(DirectionalBlock.FACING, Direction.UP));
        return (MechanicalBearingBlockEntity) level.getBlockEntity(at);
    }

    @GameTest(batch = "launcher", template = "empty")
    public static void discStaysOnARotatingCreateSurfaceAndCleansUpOnRemoval(GameTestHelper h) {
        var level = h.getLevel();
        BlockPos base = h.absolutePos(new BlockPos(4, 2, 4));
        var bearing = bearing(h, base);
        level.setBlockAndUpdate(base, Blocks.IRON_BLOCK.defaultBlockState());
        level.setBlockAndUpdate(base.east(), Blocks.IRON_BLOCK.defaultBlockState());
        level.addFreshEntity(new SuperGlueEntity(level, new AABB(base).minmax(new AABB(base.east()))));
        bearing.assemble();
        var carrier = bearing.getMovedContraption();
        h.assertTrue(carrier != null, "The surface assembled");
        var disc = new DiscProjectile(level, h.makeMockPlayer(GameType.SURVIVAL), new ItemStack(Items.MUSIC_DISC_CAT));
        disc.setPos(base.east().getCenter().add(0, 2, 0));
        disc.setDeltaMovement(0, -2, 0);
        disc.tick();
        CompoundTag tag = new CompoundTag();
        disc.addAdditionalSaveData(tag);
        h.assertTrue(disc.embedded() && !disc.isRemoved() && tag.contains("CmsDiscMovingSurface"),
                "The swept disc hits the block inside Create's virtual world: " + disc.position());
        Vec3 first = disc.position();
        carrier.setAngle(90);
        disc.tick();
        h.assertTrue(!disc.isRemoved() && disc.position().distanceTo(first) > .8,
                "The same disc follows the rotated surface from " + first + " to " + disc.position()
                + ", alive " + !disc.isRemoved() + ", carrier " + level.getEntity(carrier.getUUID()));
        bearing.disassemble();
        disc.tick();
        h.assertTrue(disc.isRemoved(), "An absent carrier cannot leave a floating emitter");
        h.succeed();
    }
}
