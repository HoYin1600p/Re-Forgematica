package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.util.SchematicPlacementBounds.Axis;
import fi.dy.masa.litematica.util.SchematicPlacementBounds.ClampedBox;
import fi.dy.masa.litematica.util.SchematicPlacementBounds.LayerBoundsSnapshot;
import fi.dy.masa.litematica.util.SchematicPlacementBounds.PasteOperationMode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchematicPlacementBoundsTest
{
    @Test
    void singleLayerYClamping()
    {
        LayerBoundsSnapshot layer = LayerBoundsSnapshot.restricted(Axis.Y, 64, 64, "SINGLE_LAYER");

        ClampedBox clamped = SchematicPlacementBounds.intersect(0, 50, 0, 15, 100, 15, -64, 319, layer);
        assertNotNull(clamped);
        assertFalse(clamped.isEmpty());
        assertEquals(64, clamped.minY);
        assertEquals(64, clamped.maxY);
        assertTrue(clamped.containsBlock(5, 64, 5));
        assertFalse(clamped.containsBlock(5, 63, 5));
        assertFalse(clamped.containsBlock(5, 65, 5));
        assertTrue(clamped.containsPoint(5.0D, 64.99D, 5.0D));
        assertFalse(clamped.containsPoint(5.0D, 65.0D, 5.0D));

        ClampedBox disjoint = SchematicPlacementBounds.intersect(0, 50, 0, 15, 63, 15, -64, 319, layer);
        assertNotNull(disjoint);
        assertSame(ClampedBox.EMPTY, disjoint);
        assertTrue(disjoint.isEmpty());
    }

    @Test
    void xAndZAxisClamping()
    {
        LayerBoundsSnapshot xLayer = LayerBoundsSnapshot.restricted(Axis.X, 4, 9, "LAYER_RANGE");
        ClampedBox clampedX = SchematicPlacementBounds.intersect(0, 0, 0, 15, 10, 15, -64, 319, xLayer);
        assertEquals(4, clampedX.minX);
        assertEquals(9, clampedX.maxX);
        assertEquals(0, clampedX.minY);
        assertEquals(10, clampedX.maxY);
        assertTrue(clampedX.containsBlock(4, 5, 0));
        assertTrue(clampedX.containsBlock(9, 5, 15));
        assertFalse(clampedX.containsBlock(3, 5, 5));
        assertFalse(clampedX.containsBlock(10, 5, 5));

        LayerBoundsSnapshot zLayer = LayerBoundsSnapshot.restricted(Axis.Z, 2, 7, "ALL_BELOW");
        ClampedBox clampedZ = SchematicPlacementBounds.intersect(0, 0, 5, 15, 10, 15, -64, 319, zLayer);
        assertEquals(5, clampedZ.minZ);
        assertEquals(7, clampedZ.maxZ);
        assertFalse(clampedZ.containsBlock(0, 0, 4));
        assertTrue(clampedZ.containsBlock(0, 0, 7));
        assertFalse(clampedZ.containsBlock(0, 0, 8));

        ClampedBox disjointZ = SchematicPlacementBounds.intersect(0, 0, 8, 15, 10, 15, -64, 319, zLayer);
        assertSame(ClampedBox.EMPTY, disjointZ);
    }

    @Test
    void unrestrictedVersusEmptyIntersection()
    {
        ClampedBox withNull = SchematicPlacementBounds.intersect(0, -100, 0, 15, 400, 15, -64, 319, null);
        ClampedBox withUnrestricted = SchematicPlacementBounds.intersect(
                0, -100, 0, 15, 400, 15, -64, 319, LayerBoundsSnapshot.UNRESTRICTED);

        assertFalse(withNull.isEmpty());
        assertEquals(-64, withNull.minY);
        assertEquals(319, withNull.maxY);
        assertEquals(withNull, withUnrestricted);

        LayerBoundsSnapshot invertedLayer = LayerBoundsSnapshot.restricted(Axis.Y, 70, 60, "LAYER_RANGE");
        assertSame(ClampedBox.EMPTY,
                   SchematicPlacementBounds.intersect(0, 0, 0, 15, 100, 15, -64, 319, invertedLayer));

        assertSame(ClampedBox.EMPTY,
                   SchematicPlacementBounds.intersect(0, 0, 0, 15, 100, 15, 10, 5, null));
    }

    @Test
    void negativeSizeRegionBoundsAreNormalized()
    {
        LayerBoundsSnapshot yLayer = LayerBoundsSnapshot.restricted(Axis.Y, 10, 20, "LAYER_RANGE");
        ClampedBox clamped = SchematicPlacementBounds.intersect(15, 30, 12, 0, 5, -4, -64, 319, yLayer);

        assertFalse(clamped.isEmpty());
        assertEquals(0, clamped.minX);
        assertEquals(15, clamped.maxX);
        assertEquals(10, clamped.minY);
        assertEquals(20, clamped.maxY);
        assertEquals(-4, clamped.minZ);
        assertEquals(12, clamped.maxZ);
        assertTrue(clamped.containsBlock(0, 10, -4));
        assertTrue(clamped.containsBlock(15, 20, 12));
    }

    @Test
    void rebaseScheduledTickTime()
    {
        assertEquals(50_020L, SchematicPlacementBounds.rebaseScheduledTickTime(50_000L, 20L));
        assertEquals(50_000L, SchematicPlacementBounds.rebaseScheduledTickTime(50_000L, 0L));
        assertEquals(50_000L, SchematicPlacementBounds.rebaseScheduledTickTime(50_000L, -15L));
        assertEquals(Long.MAX_VALUE, SchematicPlacementBounds.rebaseScheduledTickTime(Long.MAX_VALUE - 5L, 20L));
    }

    @Test
    void isPointWithinChunkAndBox()
    {
        ClampedBox singleY = ClampedBox.of(0, 64, 0, 15, 64, 15);

        // Chunk edge: 15.99 is in chunk 0, 16.0 is in chunk 1
        assertTrue(SchematicPlacementBounds.isPointWithinChunkAndBox(15.99D, 64.5D, 15.99D, 0, 0, singleY));
        assertFalse(SchematicPlacementBounds.isPointWithinChunkAndBox(16.0D, 64.5D, 8.0D, 0, 0, singleY));
        assertFalse(SchematicPlacementBounds.isPointWithinChunkAndBox(8.0D, 64.5D, 16.0D, 0, 0, singleY));
        assertFalse(SchematicPlacementBounds.isPointWithinChunkAndBox(-0.01D, 64.5D, 8.0D, 0, 0, singleY));

        // Out-of-layer Y excluded
        assertFalse(SchematicPlacementBounds.isPointWithinChunkAndBox(8.0D, 63.99D, 8.0D, 0, 0, singleY));
        assertFalse(SchematicPlacementBounds.isPointWithinChunkAndBox(8.0D, 65.0D, 8.0D, 0, 0, singleY));

        // EMPTY always returns false even when inside the chunk
        assertFalse(SchematicPlacementBounds.isPointWithinChunkAndBox(8.0D, 64.5D, 8.0D, 0, 0, ClampedBox.EMPTY));

        // null box means unrestricted layer filter, but still enforces chunk X/Z bounds
        assertTrue(SchematicPlacementBounds.isPointWithinChunkAndBox(15.99D, 120.0D, 0.0D, 0, 0, null));
        assertFalse(SchematicPlacementBounds.isPointWithinChunkAndBox(16.0D, 120.0D, 0.0D, 0, 0, null));

        // Negative chunk bounds
        assertTrue(SchematicPlacementBounds.isPointWithinChunkAndBox(-16.0D, 64.0D, -0.01D, -1, -1, null));
        assertFalse(SchematicPlacementBounds.isPointWithinChunkAndBox(-16.01D, 64.0D, -0.01D, -1, -1, null));
        assertFalse(SchematicPlacementBounds.isPointWithinChunkAndBox(-0.01D, 64.0D, 0.0D, -1, -1, null));

        // NaN rejected
        assertFalse(SchematicPlacementBounds.isPointWithinChunkAndBox(Double.NaN, 64.0D, 8.0D, 0, 0, null));
        assertFalse(SchematicPlacementBounds.isPointWithinChunkAndBox(8.0D, Double.NaN, 8.0D, 0, 0, singleY));
    }

    @Test
    void isEntityWithinChunkAndLayerDoesNotClipToRegionBox()
    {
        // Straddling entity outside a small region box (e.g., [4..8]) is still accepted under UNRESTRICTED
        assertTrue(SchematicPlacementBounds.isEntityWithinChunkAndLayer(0.5D, 120.0D, 15.9999D, 0, 0, LayerBoundsSnapshot.UNRESTRICTED));
        assertTrue(SchematicPlacementBounds.isEntityWithinChunkAndLayer(15.0D, -60.0D, 0.0D, 0, 0, null));

        // Exact integer chunk boundaries: floor(coord) >> 4 partitions cleanly without drop or duplication
        assertTrue(SchematicPlacementBounds.isEntityWithinChunkAndLayer(15.9999D, 64.0D, 8.0D, 0, 0, null));
        assertFalse(SchematicPlacementBounds.isEntityWithinChunkAndLayer(16.0D, 64.0D, 8.0D, 0, 0, null));
        assertTrue(SchematicPlacementBounds.isEntityWithinChunkAndLayer(16.0D, 64.0D, 8.0D, 1, 0, null));
        assertTrue(SchematicPlacementBounds.isEntityWithinChunkAndLayer(-0.0001D, 64.0D, -16.0D, -1, -1, null));
        assertFalse(SchematicPlacementBounds.isEntityWithinChunkAndLayer(0.0D, 64.0D, -16.0D, -1, -1, null));
        assertFalse(SchematicPlacementBounds.isEntityWithinChunkAndLayer(-16.0001D, 64.0D, -16.0D, -1, -1, null));
        assertTrue(SchematicPlacementBounds.isEntityWithinChunkAndLayer(-16.0001D, 64.0D, -16.0D, -2, -1, null));

        // Single-layer Y, X, and Z boundaries at exact integer coordinates
        LayerBoundsSnapshot yLayer = LayerBoundsSnapshot.restricted(Axis.Y, 64, 64, "SINGLE_LAYER");
        assertTrue(SchematicPlacementBounds.isEntityWithinChunkAndLayer(1.0D, 64.0D, 1.0D, 0, 0, yLayer));
        assertTrue(SchematicPlacementBounds.isEntityWithinChunkAndLayer(1.0D, 64.999D, 1.0D, 0, 0, yLayer));
        assertFalse(SchematicPlacementBounds.isEntityWithinChunkAndLayer(1.0D, 63.999D, 1.0D, 0, 0, yLayer));
        assertFalse(SchematicPlacementBounds.isEntityWithinChunkAndLayer(1.0D, 65.0D, 1.0D, 0, 0, yLayer));

        LayerBoundsSnapshot xLayer = LayerBoundsSnapshot.restricted(Axis.X, 4, 4, "SINGLE_LAYER");
        assertTrue(SchematicPlacementBounds.isEntityWithinChunkAndLayer(4.0D, 100.0D, 0.0D, 0, 0, xLayer));
        assertFalse(SchematicPlacementBounds.isEntityWithinChunkAndLayer(5.0D, 100.0D, 0.0D, 0, 0, xLayer));
        assertFalse(SchematicPlacementBounds.isEntityWithinChunkAndLayer(3.999D, 100.0D, 0.0D, 0, 0, xLayer));

        LayerBoundsSnapshot zLayer = LayerBoundsSnapshot.restricted(Axis.Z, -5, -3, "LAYER_RANGE");
        assertTrue(SchematicPlacementBounds.isEntityWithinChunkAndLayer(-1.0D, 70.0D, -5.0D, -1, -1, zLayer));
        assertTrue(SchematicPlacementBounds.isEntityWithinChunkAndLayer(-1.0D, 70.0D, -2.001D, -1, -1, zLayer));
        assertFalse(SchematicPlacementBounds.isEntityWithinChunkAndLayer(-1.0D, 70.0D, -2.0D, -1, -1, zLayer));
        assertFalse(SchematicPlacementBounds.isEntityWithinChunkAndLayer(-1.0D, 70.0D, -5.001D, -1, -1, zLayer));

        // Inverted layer range, non-finite values, and out-of-int-range doubles rejected
        LayerBoundsSnapshot inverted = LayerBoundsSnapshot.restricted(Axis.Y, 70, 60, "LAYER_RANGE");
        assertFalse(SchematicPlacementBounds.isEntityWithinChunkAndLayer(8.0D, 65.0D, 8.0D, 0, 0, inverted));
        assertFalse(SchematicPlacementBounds.isEntityWithinChunkAndLayer(Double.NaN, 64.0D, 8.0D, 0, 0, null));
        assertFalse(SchematicPlacementBounds.isEntityWithinChunkAndLayer(Double.POSITIVE_INFINITY, 64.0D, 8.0D, 0, 0, null));
        assertFalse(SchematicPlacementBounds.isEntityWithinChunkAndLayer(1.0E12D, 64.0D, 8.0D, 0, 0, null));
    }

    @Test
    void shouldSkipUnchangedBlockPreservesBlockEntityNbt()
    {
        assertTrue(SchematicPlacementBounds.shouldSkipUnchangedBlock(true, true, false));
        assertFalse(SchematicPlacementBounds.shouldSkipUnchangedBlock(true, true, true));
        assertFalse(SchematicPlacementBounds.shouldSkipUnchangedBlock(true, false, false));
        assertFalse(SchematicPlacementBounds.shouldSkipUnchangedBlock(true, false, true));
        assertFalse(SchematicPlacementBounds.shouldSkipUnchangedBlock(false, true, false));
    }

    @Test
    void pasteModeRoutingAndEmptyLayerRange()
    {
        assertEquals(PasteOperationMode.EXPORT_MCFUNCTION, SchematicPlacementBounds.resolvePasteMode(true, true));
        assertEquals(PasteOperationMode.EXPORT_MCFUNCTION, SchematicPlacementBounds.resolvePasteMode(true, false));
        assertEquals(PasteOperationMode.DIRECT_PASTE, SchematicPlacementBounds.resolvePasteMode(false, true));
        assertEquals(PasteOperationMode.COMMAND_PASTE, SchematicPlacementBounds.resolvePasteMode(false, false));

        assertFalse(SchematicPlacementBounds.shouldDeleteBeforeProjectPaste(PasteOperationMode.EXPORT_MCFUNCTION));
        assertTrue(SchematicPlacementBounds.shouldDeleteBeforeProjectPaste(PasteOperationMode.DIRECT_PASTE));
        assertTrue(SchematicPlacementBounds.shouldDeleteBeforeProjectPaste(PasteOperationMode.COMMAND_PASTE));

        assertFalse(SchematicPlacementBounds.hasEmptyLayerRange(null));
        assertFalse(SchematicPlacementBounds.hasEmptyLayerRange(LayerBoundsSnapshot.UNRESTRICTED));
        assertFalse(SchematicPlacementBounds.hasEmptyLayerRange(LayerBoundsSnapshot.restricted(Axis.Y, 64, 64, "SINGLE_LAYER")));
        assertTrue(SchematicPlacementBounds.hasEmptyLayerRange(LayerBoundsSnapshot.restricted(Axis.Y, 70, 60, "LAYER_RANGE")));
    }

    @Test
    void selectorDeltaAndOversizedBoxSplitting()
    {
        // Vanilla @e[dx,dy,dz] adds +1 internally, so delta is (max - min)
        assertEquals(0, SchematicPlacementBounds.selectorDelta(64, 64));
        assertEquals(5, SchematicPlacementBounds.selectorDelta(10, 15));
        assertEquals(4, SchematicPlacementBounds.selectorDelta(-5, -1));
        assertEquals(0, SchematicPlacementBounds.selectorDelta(20, 10));

        // 183 x 1 x 183 = 33,489 > 32,768 (horizontal split required)
        ClampedBox flat = ClampedBox.of(0, 64, 0, 182, 64, 182);
        List<ClampedBox> flatParts = SchematicPlacementBounds.splitBoxToMaxVolume(flat, 32768);
        assertEquals(2, flatParts.size());
        long coveredFlat = 0L;
        for (ClampedBox part : flatParts)
        {
            long vol = ((long) part.maxX - part.minX + 1L) *
                       ((long) part.maxY - part.minY + 1L) *
                       ((long) part.maxZ - part.minZ + 1L);
            assertTrue(vol > 0L && vol <= 32768L);
            coveredFlat += vol;
        }
        assertEquals(183L * 183L, coveredFlat);

        // 16 x 256 x 16 = 65,536 -> 2 vertical slices of 32,768
        ClampedBox tall = ClampedBox.of(0, 0, 0, 15, 255, 15);
        List<ClampedBox> tallParts = SchematicPlacementBounds.splitBoxToMaxVolume(tall, 32768);
        assertEquals(2, tallParts.size());
        assertEquals(127, tallParts.get(0).maxY);
        assertEquals(128, tallParts.get(1).minY);

        // Extreme box exceeding MAX_SPLIT_SUB_BOXES returns empty immediately without allocating
        ClampedBox huge = ClampedBox.of(0, 0, 0, 4095, 383, 4095);
        assertTrue(SchematicPlacementBounds.splitBoxToMaxVolume(huge, 256).isEmpty());

        // Invalid inputs return empty list
        assertTrue(SchematicPlacementBounds.splitBoxToMaxVolume(null, 32768).isEmpty());
        assertTrue(SchematicPlacementBounds.splitBoxToMaxVolume(ClampedBox.EMPTY, 32768).isEmpty());
        assertTrue(SchematicPlacementBounds.splitBoxToMaxVolume(flat, 0).isEmpty());
        assertTrue(SchematicPlacementBounds.splitBoxToMaxVolume(flat, -10).isEmpty());
    }

    @Test
    void blockWriteFailureTreatsInBoundsAirToAirNoOpAsSuccess()
    {
        // Empty-section cave_air/void_air no-op in 1.18.2 returns null when both target & resulting are air
        assertFalse(SchematicPlacementBounds.isBlockWriteFailure(false, true, true, true, false));
        // Out of world height is still a failure
        assertTrue(SchematicPlacementBounds.isBlockWriteFailure(false, true, true, false, false));
        // Solid into air or air into solid remain failures when setOk=false and states don't match
        assertTrue(SchematicPlacementBounds.isBlockWriteFailure(false, false, true, true, false));
        assertTrue(SchematicPlacementBounds.isBlockWriteFailure(false, true, false, true, false));
        // Barrier-over-chest matching target state succeeds
        assertFalse(SchematicPlacementBounds.isBlockWriteFailure(false, false, false, true, true));
        // setOk=true never fails
        assertFalse(SchematicPlacementBounds.isBlockWriteFailure(true, false, true, false, false));
    }

    @Test
    void isEntityInLayerAxisChecksActiveAxisOnly()
    {
        assertTrue(SchematicPlacementBounds.isEntityInLayerAxis(1000.0D, -500.0D, 9999.0D, null));
        assertTrue(SchematicPlacementBounds.isEntityInLayerAxis(1000.0D, -500.0D, 9999.0D, LayerBoundsSnapshot.UNRESTRICTED));

        LayerBoundsSnapshot yLayer = LayerBoundsSnapshot.restricted(Axis.Y, 64, 66, "LAYER_RANGE");
        assertTrue(SchematicPlacementBounds.isEntityInLayerAxis(-999.0D, 64.0D, 999.0D, yLayer));
        assertTrue(SchematicPlacementBounds.isEntityInLayerAxis(0.0D, 66.999D, 0.0D, yLayer));
        assertFalse(SchematicPlacementBounds.isEntityInLayerAxis(0.0D, 63.999D, 0.0D, yLayer));
        assertFalse(SchematicPlacementBounds.isEntityInLayerAxis(0.0D, 67.0D, 0.0D, yLayer));

        LayerBoundsSnapshot xLayer = LayerBoundsSnapshot.restricted(Axis.X, 4, 4, "SINGLE_LAYER");
        assertTrue(SchematicPlacementBounds.isEntityInLayerAxis(4.5D, 500.0D, -500.0D, xLayer));
        assertFalse(SchematicPlacementBounds.isEntityInLayerAxis(3.999D, 64.0D, 0.0D, xLayer));
        assertFalse(SchematicPlacementBounds.isEntityInLayerAxis(5.0D, 64.0D, 0.0D, xLayer));

        LayerBoundsSnapshot zLayer = LayerBoundsSnapshot.restricted(Axis.Z, -10, -8, "LAYER_RANGE");
        assertTrue(SchematicPlacementBounds.isEntityInLayerAxis(500.0D, -500.0D, -10.0D, zLayer));
        assertTrue(SchematicPlacementBounds.isEntityInLayerAxis(0.0D, 0.0D, -7.001D, zLayer));
        assertFalse(SchematicPlacementBounds.isEntityInLayerAxis(0.0D, 0.0D, -7.0D, zLayer));
        assertFalse(SchematicPlacementBounds.isEntityInLayerAxis(0.0D, 0.0D, -10.001D, zLayer));

        LayerBoundsSnapshot inverted = LayerBoundsSnapshot.restricted(Axis.Y, 70, 60, "LAYER_RANGE");
        assertFalse(SchematicPlacementBounds.isEntityInLayerAxis(0.0D, 65.0D, 0.0D, inverted));
        assertFalse(SchematicPlacementBounds.isEntityInLayerAxis(0.0D, Double.NaN, 0.0D, yLayer));
        assertFalse(SchematicPlacementBounds.isEntityInLayerAxis(Double.POSITIVE_INFINITY, 64.0D, 0.0D, xLayer));
        assertFalse(SchematicPlacementBounds.isEntityInLayerAxis(0.0D, 64.0D, 1.0E12D, zLayer));
    }
}
