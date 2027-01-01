package fi.dy.masa.litematica.util;

import fi.dy.masa.malilib.interfaces.IRangeChangeListener;
import fi.dy.masa.malilib.util.IntBoundingBox;
import fi.dy.masa.malilib.util.LayerMode;
import fi.dy.masa.malilib.util.LayerRange;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PositionUtilsClampingTest
{
    private static final IRangeChangeListener NO_OP_LISTENER = new IRangeChangeListener()
    {
        @Override
        public void updateAll()
        {
        }

        @Override
        public void updateBetweenX(int minX, int maxX)
        {
        }

        @Override
        public void updateBetweenY(int minY, int maxY)
        {
        }

        @Override
        public void updateBetweenZ(int minZ, int maxZ)
        {
        }
    };

    private static LayerRange createRange(LayerMode mode, Direction.Axis targetAxis, int min, int max)
    {
        return new LayerRange(NO_OP_LISTENER)
        {
            {
                this.layerMode = mode;
                this.axis = targetAxis;
                this.layerSingle = min;
                this.layerAbove = min;
                this.layerBelow = max;
                this.layerRangeMin = min;
                this.layerRangeMax = max;
            }
        };
    }

    @Test
    void blockPosComparatorInstancesKeepIndependentState()
    {
        PositionUtils.BlockPosComparator closestFromOrigin = new PositionUtils.BlockPosComparator();
        closestFromOrigin.setReferencePosition(new BlockPos(0, 0, 0));
        closestFromOrigin.setClosestFirst(true);

        PositionUtils.BlockPosComparator furthestFromTen = new PositionUtils.BlockPosComparator();
        furthestFromTen.setReferencePosition(new BlockPos(10, 0, 0));
        furthestFromTen.setClosestFirst(false);

        BlockPos p0 = new BlockPos(1, 0, 0);
        BlockPos p5 = new BlockPos(5, 0, 0);
        BlockPos p9 = new BlockPos(9, 0, 0);

        List<BlockPos> asc = new ArrayList<>(List.of(p9, p0, p5));
        asc.sort(closestFromOrigin);
        assertEquals(List.of(p0, p5, p9), asc);

        List<BlockPos> descFromTen = new ArrayList<>(List.of(p9, p0, p5));
        descFromTen.sort(furthestFromTen);
        assertEquals(List.of(p0, p5, p9), descFromTen);

        assertEquals(0, closestFromOrigin.compare(new BlockPos(3, 4, 0), new BlockPos(4, 3, 0)));
    }

    @Test
    void chunkPosComparatorInstancesKeepIndependentState()
    {
        PositionUtils.ChunkPosComparator closestFromOrigin = new PositionUtils.ChunkPosComparator()
                .setReferencePosition(new BlockPos(0, 0, 0))
                .setClosestFirst(true);

        PositionUtils.ChunkPosComparator furthestFromOrigin = new PositionUtils.ChunkPosComparator()
                .setReferencePosition(new BlockPos(0, 0, 0))
                .setClosestFirst(false);

        ChunkPos c0 = new ChunkPos(0, 0);
        ChunkPos c2 = new ChunkPos(2, 0);
        ChunkPos c5 = new ChunkPos(5, 0);

        List<ChunkPos> asc = new ArrayList<>(List.of(c5, c0, c2));
        asc.sort(closestFromOrigin);
        assertEquals(List.of(c0, c2, c5), asc);

        List<ChunkPos> desc = new ArrayList<>(List.of(c0, c5, c2));
        desc.sort(furthestFromOrigin);
        assertEquals(List.of(c5, c2, c0), desc);

        assertEquals(0, closestFromOrigin.compare(new ChunkPos(1, 2), new ChunkPos(2, 1)));
    }

    private static void assertBoxEquals(IntBoundingBox expected, IntBoundingBox actual)
    {
        assertNotNull(actual, "Expected non-null IntBoundingBox");
        String ctx = String.format("expected=[%d,%d,%d..%d,%d,%d] actual=[%d,%d,%d..%d,%d,%d]",
                expected.minX, expected.minY, expected.minZ, expected.maxX, expected.maxY, expected.maxZ,
                actual.minX, actual.minY, actual.minZ, actual.maxX, actual.maxY, actual.maxZ);
        assertEquals(expected.minX, actual.minX, "minX mismatch " + ctx);
        assertEquals(expected.minY, actual.minY, "minY mismatch " + ctx);
        assertEquals(expected.minZ, actual.minZ, "minZ mismatch " + ctx);
        assertEquals(expected.maxX, actual.maxX, "maxX mismatch " + ctx);
        assertEquals(expected.maxY, actual.maxY, "maxY mismatch " + ctx);
        assertEquals(expected.maxZ, actual.maxZ, "maxZ mismatch " + ctx);
    }

    @Test
    void getClampedAreaClampsAcrossAxesAndModes()
    {
        LayerRange all = createRange(LayerMode.ALL, Direction.Axis.Y, 0, 0);
        assertBoxEquals(new IntBoundingBox(0, -10, 2, 15, 20, 18),
                PositionUtils.getClampedArea(0, -10, 2, 15, 20, 18, all));

        LayerRange singleY = createRange(LayerMode.SINGLE_LAYER, Direction.Axis.Y, 64, 64);
        assertBoxEquals(new IntBoundingBox(0, 64, 0, 15, 64, 15),
                PositionUtils.getClampedArea(0, 50, 0, 15, 100, 15, singleY));
        assertNull(PositionUtils.getClampedArea(0, 50, 0, 15, 63, 15, singleY));

        LayerRange rangeX = createRange(LayerMode.LAYER_RANGE, Direction.Axis.X, 4, 9);
        assertBoxEquals(new IntBoundingBox(4, 0, 0, 9, 10, 15),
                PositionUtils.getClampedArea(0, 0, 0, 15, 10, 15, rangeX));
        assertBoxEquals(new IntBoundingBox(5, 0, 0, 8, 10, 15),
                PositionUtils.getClampedArea(5, 0, 0, 8, 10, 15, rangeX));
        assertNull(PositionUtils.getClampedArea(10, 0, 0, 15, 10, 15, rangeX));

        LayerRange belowY = createRange(LayerMode.ALL_BELOW, Direction.Axis.Y, -64, 12);
        assertBoxEquals(new IntBoundingBox(0, 5, 0, 15, 12, 15),
                PositionUtils.getClampedArea(0, 5, 0, 15, 30, 15, belowY));
        assertNull(PositionUtils.getClampedArea(0, 13, 0, 15, 30, 15, belowY));

        LayerRange aboveZ = createRange(LayerMode.ALL_ABOVE, Direction.Axis.Z, 7, 30000000);
        assertBoxEquals(new IntBoundingBox(0, 0, 7, 15, 10, 15),
                PositionUtils.getClampedArea(0, 0, 0, 15, 10, 15, aboveZ));
        assertNull(PositionUtils.getClampedArea(0, 0, 0, 15, 10, 6, aboveZ));
    }

    @Test
    void getClampedBoxMatchesClampedArea()
    {
        IntBoundingBox box = new IntBoundingBox(-5, 0, -3, 12, 20, 9);
        LayerRange rangeZ = createRange(LayerMode.LAYER_RANGE, Direction.Axis.Z, 0, 4);

        IntBoundingBox clamped = PositionUtils.getClampedBox(box, rangeZ);
        assertNotNull(clamped);
        assertBoxEquals(new IntBoundingBox(-5, 0, 0, 12, 20, 4), clamped);

        LayerRange disjoint = createRange(LayerMode.SINGLE_LAYER, Direction.Axis.Z, 10, 10);
        assertNull(PositionUtils.getClampedBox(box, disjoint));
    }

    @Test
    void deprecatedStaticComparatorsRemainPresentForBinaryCompatibility() throws NoSuchFieldException
    {
        for (String name : List.of("BLOCK_POS_COMPARATOR", "CHUNK_POS_COMPARATOR"))
        {
            Field field = PositionUtils.class.getField(name);
            int mods = field.getModifiers();
            assertTrue(Modifier.isPublic(mods) && Modifier.isStatic(mods) && Modifier.isFinal(mods),
                    name + " must remain public static final");
            assertNotNull(field.getAnnotation(Deprecated.class),
                    name + " must be annotated with @Deprecated");
        }
    }
}
