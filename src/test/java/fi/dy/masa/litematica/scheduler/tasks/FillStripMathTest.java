package fi.dy.masa.litematica.scheduler.tasks;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FillStripMathTest
{
    @Test
    void packAndUnpackRoundTripAcrossSignedAndHighY()
    {
        int[] yValues = { -64, -1, 0, 191, 192, 255, 319 };

        for (int y : yValues)
        {
            for (int x : new int[] { 0, 7, 15 })
            {
                for (int z : new int[] { 0, 9, 15 })
                {
                    int packed = FillStripMath.packCoordinate(x, y, z);
                    assertEquals(x, FillStripMath.unpackX(packed), "X mismatch for (" + x + "," + y + "," + z + ")");
                    assertEquals(y, FillStripMath.unpackY(packed), "Y mismatch for (" + x + "," + y + "," + z + ")");
                    assertEquals(z, FillStripMath.unpackZ(packed), "Z mismatch for (" + x + "," + y + "," + z + ")");
                }
            }
        }
    }

    @Test
    void computeBoxArrayIndexFitsHighSliceInZeroTo255World()
    {
        int boxMinY = 192;
        int boxMaxY = 255;
        int height = FillStripMath.requiredArrayHeight(boxMinY, boxMaxY);

        assertEquals(64, height);
        int[][][] workArr = new int[16][height][16];

        for (int y = boxMinY; y <= boxMaxY; ++y)
        {
            int idx = FillStripMath.computeBoxArrayIndex(y, boxMinY);
            assertTrue(idx >= 0 && idx < workArr[0].length, "Index out of bounds for y=" + y + ": " + idx);
            workArr[0][idx][0] = y;
        }

        assertEquals(192, workArr[0][FillStripMath.computeBoxArrayIndex(192, boxMinY)][0]);
        assertEquals(255, workArr[0][FillStripMath.computeBoxArrayIndex(255, boxMinY)][0]);
    }

    @Test
    void computeBoxArrayIndexSupportsNegativeMinY()
    {
        int boxMinY = -64;
        int boxMaxY = 319;
        int height = FillStripMath.requiredArrayHeight(boxMinY, boxMaxY);

        assertEquals(384, height);
        assertEquals(0, FillStripMath.computeBoxArrayIndex(-64, boxMinY));
        assertEquals(63, FillStripMath.computeBoxArrayIndex(-1, boxMinY));
        assertEquals(64, FillStripMath.computeBoxArrayIndex(0, boxMinY));
        assertEquals(383, FillStripMath.computeBoxArrayIndex(319, boxMinY));
    }

    @Test
    void computeBoxArrayIndexRejectsYBelowBoxMinY()
    {
        assertThrows(IndexOutOfBoundsException.class, () -> FillStripMath.computeBoxArrayIndex(191, 192));
        assertThrows(IndexOutOfBoundsException.class, () -> FillStripMath.computeBoxArrayIndex(-65, -64));
    }

    @Test
    void requiredArrayHeightIsAtLeastOne()
    {
        assertEquals(1, FillStripMath.requiredArrayHeight(64, 64));
        assertEquals(1, FillStripMath.requiredArrayHeight(100, 90));
    }

    @Test
    void stripBlockEligibilityMatchesDestinationAndReplaceRules()
    {
        // Both air -> always skip.
        assertTrue(!FillStripMath.isStripBlockEligible(true, true, true, false, false, false, false, false));
        // changedBlockOnly skips identical states.
        assertTrue(!FillStripMath.isStripBlockEligible(false, false, true, false, false, true, false, false));
        assertTrue(FillStripMath.isStripBlockEligible(false, false, false, false, false, true, false, false));
        // replace=NONE skips non-air client positions.
        assertTrue(!FillStripMath.isStripBlockEligible(false, false, false, false, false, false, true, false));
        assertTrue(FillStripMath.isStripBlockEligible(false, true, false, false, false, false, true, false));
        // replace=WITH_NON_AIR skips schematic air.
        assertTrue(!FillStripMath.isStripBlockEligible(true, false, false, false, false, false, false, true));
        assertTrue(FillStripMath.isStripBlockEligible(false, false, false, false, false, false, false, true));
        // ignoreBeEntirely skips block entities.
        assertTrue(!FillStripMath.isStripBlockEligible(false, true, false, true, true, false, false, false));
        assertTrue(FillStripMath.isStripBlockEligible(false, true, false, true, false, false, false, false));
        // replace=ALL replaces non-air client block with schematic air.
        assertTrue(FillStripMath.isStripBlockEligible(true, false, false, false, false, false, false, false));
    }

    @Test
    void sameStateBlockEntityWithRestorableNbtIsEligibleUnderChangedBlockOnly()
    {
        // Same state + changedBlockOnly:
        // Without restorable NBT -> skipped regardless of replace mode.
        assertTrue(!FillStripMath.isStripBlockEligible(false, false, true, true, false, true, true, false, false));
        assertTrue(!FillStripMath.isStripBlockEligible(false, false, true, true, false, true, false, false, false));
        // With restorable NBT + replaceNone=true on non-air client block -> NOT overwritten!
        assertTrue(!FillStripMath.isStripBlockEligible(false, false, true, true, false, true, true, false, true));
        // With restorable NBT + replaceNone=false (ALL / WITH_NON_AIR) -> eligible!
        assertTrue(FillStripMath.isStripBlockEligible(false, false, true, true, false, true, false, false, true));
        assertTrue(FillStripMath.isStripBlockEligible(false, false, true, true, false, true, false, true, true));
        // ignoreBeEntirely still suppresses block entities even if NBT is present and replaceNone=false.
        assertTrue(!FillStripMath.isStripBlockEligible(false, false, true, true, true, true, false, false, true));
    }

    @Test
    void replaceModeMatrixRespectsReplaceNoneAndWithNonAirForBlockEntityNbt()
    {
        boolean[] bools = { false, true };

        for (boolean replaceNone : bools)
        {
            for (boolean isClientAir : bools)
            {
                for (boolean hasBlockEntityNbt : bools)
                {
                    for (boolean replaceWithNonAir : bools)
                    {
                        // Non-air schematic BE block, sameState=true, changedBlockOnly=true, ignoreBeEntirely=false.
                        boolean actual = FillStripMath.isStripBlockEligible(
                                false, isClientAir, true, true, false, true,
                                replaceNone, replaceWithNonAir, hasBlockEntityNbt);
                        boolean expected = hasBlockEntityNbt && (!replaceNone || isClientAir);
                        assertEquals(expected, actual,
                                "replaceNone=" + replaceNone +
                                ", isClientAir=" + isClientAir +
                                ", hasBlockEntityNbt=" + hasBlockEntityNbt +
                                ", replaceWithNonAir=" + replaceWithNonAir);
                    }
                }
            }
        }
    }
}
