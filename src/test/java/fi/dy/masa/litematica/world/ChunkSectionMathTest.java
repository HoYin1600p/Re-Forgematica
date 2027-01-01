package fi.dy.masa.litematica.world;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkSectionMathTest
{
    @Test
    void sectionCountForHeightHandlesStandardAndInvalidHeights()
    {
        assertEquals(0, ChunkSectionMath.sectionCountForHeight(0));
        assertEquals(0, ChunkSectionMath.sectionCountForHeight(-1));
        assertEquals(0, ChunkSectionMath.sectionCountForHeight(-64));
        assertEquals(0, ChunkSectionMath.sectionCountForHeight(Integer.MIN_VALUE));

        assertEquals(1, ChunkSectionMath.sectionCountForHeight(1));
        assertEquals(1, ChunkSectionMath.sectionCountForHeight(15));
        assertEquals(1, ChunkSectionMath.sectionCountForHeight(16));
        assertEquals(2, ChunkSectionMath.sectionCountForHeight(17));
        assertEquals(16, ChunkSectionMath.sectionCountForHeight(256));
        assertEquals(24, ChunkSectionMath.sectionCountForHeight(384));
        assertEquals(134217728, ChunkSectionMath.sectionCountForHeight(Integer.MAX_VALUE));
    }

    private static void assertSectionRange(int bottomY, int height, int expectedSections, int[][] cases)
    {
        int sectionCount = ChunkSectionMath.sectionCountForHeight(height);
        assertEquals(expectedSections, sectionCount);

        for (int[] pair : cases)
        {
            assertEquals(pair[1], ChunkSectionMath.sectionIndexFromY(pair[0], bottomY, height));
        }

        for (int y = bottomY; y < bottomY + height; ++y)
        {
            int index = ChunkSectionMath.sectionIndexFromY(y, bottomY, height);
            assertTrue(ChunkSectionMath.isInSectionBounds(index, sectionCount));
        }
    }

    @Test
    void sectionIndexFromYHandlesLegacyZeroTo255Range()
    {
        assertSectionRange(0, 256, 16, new int[][] {
                { -64, -1 }, { -1, -1 }, { 0, 0 }, { 15, 0 }, { 16, 1 },
                { 240, 15 }, { 255, 15 }, { 256, -1 }, { 319, -1 }
        });
    }

    @Test
    void sectionIndexFromYHandlesModernNegative64To319Range()
    {
        assertSectionRange(-64, 384, 24, new int[][] {
                { -65, -1 }, { -64, 0 }, { -49, 0 }, { -48, 1 }, { -1, 3 },
                { 0, 4 }, { 304, 23 }, { 319, 23 }, { 320, -1 }
        });
    }

    @Test
    void sectionIndexFromYHandlesZeroNegativeHeightAndOverflow()
    {
        assertEquals(-1, ChunkSectionMath.sectionIndexFromY(0, 0, 0));
        assertEquals(-1, ChunkSectionMath.sectionIndexFromY(-64, -64, 0));
        assertEquals(-1, ChunkSectionMath.sectionIndexFromY(0, -64, -384));
        assertEquals(-1, ChunkSectionMath.sectionIndexFromY(64, 0, -16));

        int nearMaxBottom = Integer.MAX_VALUE - 5;
        assertEquals(0, ChunkSectionMath.sectionIndexFromY(Integer.MAX_VALUE, nearMaxBottom, 384));
        assertEquals(-1, ChunkSectionMath.sectionIndexFromY(nearMaxBottom - 1, nearMaxBottom, 384));
    }

    @Test
    void isInSectionBoundsChecksBothEnds()
    {
        assertFalse(ChunkSectionMath.isInSectionBounds(-1, 16));
        assertTrue(ChunkSectionMath.isInSectionBounds(0, 16));
        assertTrue(ChunkSectionMath.isInSectionBounds(15, 16));
        assertFalse(ChunkSectionMath.isInSectionBounds(16, 16));

        assertFalse(ChunkSectionMath.isInSectionBounds(0, 0));
        assertFalse(ChunkSectionMath.isInSectionBounds(0, -4));
        assertFalse(ChunkSectionMath.isInSectionBounds(-1, 0));
    }
}
