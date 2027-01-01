package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.scheduler.tasks.FillStripMath;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AreaMovePreflightTest
{
    @Test
    void replaceNoneFlagsNonOverlappingOccupiedDestinationOnly()
    {
        assertTrue(AreaMovePreflight.isDestinationConflict(false, false, false, false, false));
        assertFalse(AreaMovePreflight.isDestinationConflict(false, false, false, true, false));
        assertFalse(AreaMovePreflight.isDestinationConflict(false, false, true, false, false));
        assertFalse(AreaMovePreflight.isDestinationConflict(false, false, false, false, true));
        assertFalse(AreaMovePreflight.isDestinationConflict(true, false, false, false, false));
        assertFalse(AreaMovePreflight.isDestinationConflict(false, true, false, false, false));
    }

    @Test
    void boxTranslationAndContainmentMatchExpectedCoordinates()
    {
        AreaMovePreflight.IntBox src = AreaMovePreflight.IntBox.proper(10, 64, 5, 2, 60, -3);
        assertEquals(2, src.minX());
        assertEquals(10, src.maxX());
        assertEquals(60, src.minY());
        assertEquals(64, src.maxY());
        assertEquals(-3, src.minZ());
        assertEquals(5, src.maxZ());

        AreaMovePreflight.IntBox dst = src.translated(4, 2, 3);
        assertEquals(new AreaMovePreflight.IntBox(6, 62, 0, 14, 66, 8), dst);

        assertTrue(AreaMovePreflight.isInsideAnyBox(6, 62, 0, List.of(src)));
        assertFalse(AreaMovePreflight.isInsideAnyBox(14, 66, 8, List.of(src)));
    }

    @Test
    void overlappingMovePasteTreatsLaggedSourceBlocksAsAirUnderReplaceNone()
    {
        AreaMovePreflight.IntBox src = AreaMovePreflight.IntBox.proper(0, 64, 0, 4, 64, 4);
        List<AreaMovePreflight.IntBox> cleared = List.of(src);

        // Inside source box: lagged non-air client state is treated as cleared (air) so non-air schematic block is placed
        boolean insideCleared = AreaMovePreflight.isInsideAnyBox(2, 64, 2, cleared);
        assertTrue(insideCleared);
        assertTrue(FillStripMath.isStripBlockEligible(false, insideCleared, false, false, false, false, true, false, false));

        // Inside source box: air schematic block stays skipped (already deleted to air)
        assertFalse(FillStripMath.isStripBlockEligible(true, insideCleared, false, false, false, false, true, false, false));

        // Outside source box: occupied client state remains protected under ReplaceBehavior.NONE
        boolean outsideCleared = AreaMovePreflight.isInsideAnyBox(5, 64, 2, cleared);
        assertFalse(outsideCleared);
        assertFalse(FillStripMath.isStripBlockEligible(false, outsideCleared, false, false, false, false, true, false, false));
    }
}
