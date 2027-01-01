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

    @Test
    void sectionIndexFromYHandlesLegacyZeroTo255Range()
    {
        int bottomY = 0;
        int height = 256;
        int sectionCount = ChunkSectionMath.sectionCountForHeight(height);

        assertEquals(16, sectionCount);
        assertEquals(-1, ChunkSectionMath.sectionIndexFromY(-64, bottomY, height));
        assertEquals(-1, ChunkSectionMath.sectionIndexFromY(-1, bottomY, height));
        assertEquals(0, ChunkSectionMath.sectionIndexFromY(0, bottomY, height));
        assertEquals(0, ChunkSectionMath.sectionIndexFromY(15, bottomY, height));
        assertEquals(1, ChunkSectionMath.sectionIndexFromY(16, bottomY, height));
        assertEquals(15, ChunkSectionMath.sectionIndexFromY(240, bottomY, height));
        assertEquals(15, ChunkSectionMath.sectionIndexFromY(255, bottomY, height));
        assertEquals(-1, ChunkSectionMath.sectionIndexFromY(256, bottomY, height));
        assertEquals(-1, ChunkSectionMath.sectionIndexFromY(319, bottomY, height));

        for (int y = bottomY; y < bottomY + height; ++y)
        {
            int index = ChunkSectionMath.sectionIndexFromY(y, bottomY, height);
            assertTrue(ChunkSectionMath.isInSectionBounds(index, sectionCount));
        }
    }

    @Test
    void sectionIndexFromYHandlesModernNegative64To319Range()
    {
        int bottomY = -64;
        int height = 384;
        int sectionCount = ChunkSectionMath.sectionCountForHeight(height);

        assertEquals(24, sectionCount);
        assertEquals(-1, ChunkSectionMath.sectionIndexFromY(-65, bottomY, height));
        assertEquals(0, ChunkSectionMath.sectionIndexFromY(-64, bottomY, height));
        assertEquals(0, ChunkSectionMath.sectionIndexFromY(-49, bottomY, height));
        assertEquals(1, ChunkSectionMath.sectionIndexFromY(-48, bottomY, height));
        assertEquals(3, ChunkSectionMath.sectionIndexFromY(-1, bottomY, height));
        assertEquals(4, ChunkSectionMath.sectionIndexFromY(0, bottomY, height));
        assertEquals(23, ChunkSectionMath.sectionIndexFromY(304, bottomY, height));
        assertEquals(23, ChunkSectionMath.sectionIndexFromY(319, bottomY, height));
        assertEquals(-1, ChunkSectionMath.sectionIndexFromY(320, bottomY, height));

        for (int y = bottomY; y < bottomY + height; ++y)
        {
            int index = ChunkSectionMath.sectionIndexFromY(y, bottomY, height);
            assertTrue(ChunkSectionMath.isInSectionBounds(index, sectionCount));
        }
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
