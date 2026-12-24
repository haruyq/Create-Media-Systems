package org.haruyq.mediasystems.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;

import org.junit.jupiter.api.Test;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;

/**
 * Verifies every bundled Ponder base-plate schematic is readable and spans its full vertical volume in its
 * {@code blocks} list. Ponder computes {@code PonderLevel.bounds} only from placed blocks, and
 * {@code ReplaceBlocksInstruction} silently ignores any {@code setBlock} outside {@code bounds}.
 */
final class PonderSchematicsTest {
    private record PlateSpec(String resource, int width, int height, int depth) {}

    private static final List<PlateSpec> PLATES = List.of(
            new PlateSpec("assets/media_systems/ponder/plate_5x5.nbt", 5, 5, 5),
            new PlateSpec("assets/media_systems/ponder/plate_5x8.nbt", 5, 8, 5),
            new PlateSpec("assets/media_systems/ponder/plate_7x7.nbt", 7, 5, 7)
    );

    @Test
    void allBasePlateSchematicsCoverFullBounds() throws IOException {
        for (PlateSpec spec : PLATES) {
            try (InputStream in = getClass().getClassLoader().getResourceAsStream(spec.resource())) {
                assertNotNull(in, "Missing Ponder schematic: " + spec.resource());
                CompoundTag root = NbtIo.readCompressed(in, NbtAccounter.create(0x20000000L));

                ListTag size = root.getList("size", Tag.TAG_INT);
                assertEquals(3, size.size(), spec.resource() + " size list length");
                assertEquals(spec.width(), size.getInt(0), spec.resource() + " width");
                assertEquals(spec.height(), size.getInt(1), spec.resource() + " height");
                assertEquals(spec.depth(), size.getInt(2), spec.resource() + " depth");

                ListTag blocks = root.getList("blocks", Tag.TAG_COMPOUND);
                int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
                int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
                int floorBlocks = 0;
                for (int i = 0; i < blocks.size(); i++) {
                    ListTag pos = blocks.getCompound(i).getList("pos", Tag.TAG_INT);
                    int x = pos.getInt(0);
                    int y = pos.getInt(1);
                    int z = pos.getInt(2);
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    minZ = Math.min(minZ, z);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                    maxZ = Math.max(maxZ, z);
                    if (y == 0) floorBlocks++;
                }

                assertEquals(spec.width() * spec.depth(), floorBlocks, spec.resource() + " floor block count");
                assertEquals(0, minX, spec.resource() + " minX");
                assertEquals(0, minY, spec.resource() + " minY");
                assertEquals(0, minZ, spec.resource() + " minZ");
                assertEquals(spec.width() - 1, maxX, spec.resource() + " maxX");
                assertEquals(spec.height() - 1, maxY, spec.resource() + " maxY must span full vertical volume");
                assertEquals(spec.depth() - 1, maxZ, spec.resource() + " maxZ");

                ListTag palette = root.getList("palette", Tag.TAG_COMPOUND);
                assertTrue(palette.size() >= 3, spec.resource() + " palette must include floor blocks and air");
            }
        }
    }
}
