package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.util.PrinterPlacementMath.Axis;
import fi.dy.masa.litematica.util.PrinterPlacementMath.DoubleBlockAction;
import fi.dy.masa.litematica.util.PrinterPlacementMath.Facing;
import fi.dy.masa.litematica.util.PrinterPlacementMath.LookAngles;
import fi.dy.masa.litematica.util.PrinterPlacementMath.WallMountMode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrinterPlacementMathTest
{
    @Test
    void yawPitchNormalizationAndDeltas()
    {
        assertEquals(0.0F, PrinterPlacementMath.normalizeYaw(0.0F));
        assertEquals(0.0F, PrinterPlacementMath.normalizeYaw(360.0F));
        assertEquals(-180.0F, PrinterPlacementMath.normalizeYaw(180.0F));
        assertEquals(-180.0F, PrinterPlacementMath.normalizeYaw(-180.0F));
        assertEquals(90.0F, PrinterPlacementMath.normalizeYaw(-270.0F));
        assertEquals(-90.0F, PrinterPlacementMath.normalizeYaw(270.0F));

        assertEquals(-90.0F, PrinterPlacementMath.clampPitch(-120.0F));
        assertEquals(90.0F, PrinterPlacementMath.clampPitch(120.0F));
        assertEquals(25.5F, PrinterPlacementMath.clampPitch(25.5F));

        assertEquals(2.0F, PrinterPlacementMath.absAngleDeltaDegrees(179.0F, -179.0F), 1e-4F);
        assertEquals(180.0F, PrinterPlacementMath.absAngleDeltaDegrees(0.0F, 180.0F), 1e-4F);
        assertEquals(-10.0F, PrinterPlacementMath.angleDeltaDegrees(5.0F, -5.0F), 1e-4F);
    }

    @Test
    void lookAnglesForCardinalAndVerticalFacings()
    {
        assertEquals(new LookAngles(-180.0F, 0.0F), PrinterPlacementMath.lookAnglesForFacing(Facing.NORTH));
        assertEquals(new LookAngles(0.0F, 0.0F), PrinterPlacementMath.lookAnglesForFacing(Facing.SOUTH));
        assertEquals(new LookAngles(90.0F, 0.0F), PrinterPlacementMath.lookAnglesForFacing(Facing.WEST));
        assertEquals(new LookAngles(-90.0F, 0.0F), PrinterPlacementMath.lookAnglesForFacing(Facing.EAST));
        assertEquals(new LookAngles(0.0F, -90.0F), PrinterPlacementMath.lookAnglesForFacing(Facing.UP));
        assertEquals(new LookAngles(0.0F, 90.0F), PrinterPlacementMath.lookAnglesForFacing(Facing.DOWN));

        assertEquals(Facing.EAST, PrinterPlacementMath.lookDirectionForAxis(Axis.X));
        assertEquals(Facing.UP, PrinterPlacementMath.lookDirectionForAxis(Axis.Y));
        assertEquals(Facing.SOUTH, PrinterPlacementMath.lookDirectionForAxis(Axis.Z));
    }

    @Test
    void rotationPropertyYawExactSteps()
    {
        assertEquals(0.0F, PrinterPlacementMath.yawForRotationProperty(0, false), 1e-4F);
        assertEquals(22.5F, PrinterPlacementMath.yawForRotationProperty(1, false), 1e-4F);
        assertEquals(90.0F, PrinterPlacementMath.yawForRotationProperty(4, false), 1e-4F);
        assertEquals(-180.0F, PrinterPlacementMath.yawForRotationProperty(8, false), 1e-4F);
        assertEquals(-90.0F, PrinterPlacementMath.yawForRotationProperty(12, false), 1e-4F);
        assertEquals(-22.5F, PrinterPlacementMath.yawForRotationProperty(15, false), 1e-4F);

        assertEquals(-180.0F, PrinterPlacementMath.yawForRotationProperty(0, true), 1e-4F);
        assertEquals(0.0F, PrinterPlacementMath.yawForRotationProperty(8, true), 1e-4F);
        assertEquals(-90.0F, PrinterPlacementMath.yawForRotationProperty(4, true), 1e-4F);
        assertEquals(90.0F, PrinterPlacementMath.yawForRotationProperty(12, true), 1e-4F);
    }

    @Test
    void currentLookFirstToleranceMatching()
    {
        assertTrue(PrinterPlacementMath.anglesWithinTolerance(179.0F, 0.0F, -179.0F, 0.0F, 5.0F, 5.0F));
        assertFalse(PrinterPlacementMath.anglesWithinTolerance(170.0F, 0.0F, -179.0F, 0.0F, 5.0F, 5.0F));
        assertFalse(PrinterPlacementMath.anglesWithinTolerance(0.0F, 10.0F, 0.0F, 0.0F, 5.0F, 5.0F));
        assertFalse(PrinterPlacementMath.anglesWithinTolerance(0.0F, 0.0F, 0.0F, 0.0F, -1.0F, 5.0F));

        assertTrue(PrinterPlacementMath.anglesMatchFacing(179.0F, 0.0F, Facing.NORTH, false));
        assertTrue(PrinterPlacementMath.anglesMatchFacing(-179.0F, 60.0F, Facing.NORTH, true));
        assertFalse(PrinterPlacementMath.anglesMatchFacing(-179.0F, 60.0F, Facing.NORTH, false));

        assertTrue(PrinterPlacementMath.anglesMatchFacing(0.0F, 0.0F, Facing.SOUTH, false));
        assertTrue(PrinterPlacementMath.anglesMatchFacing(44.0F, -20.0F, Facing.SOUTH, false));
        assertTrue(PrinterPlacementMath.anglesMatchFacing(90.0F, 10.0F, Facing.WEST, false));
        assertTrue(PrinterPlacementMath.anglesMatchFacing(-90.0F, -10.0F, Facing.EAST, false));

        assertTrue(PrinterPlacementMath.anglesMatchFacing(123.0F, -50.0F, Facing.UP, false));
        assertTrue(PrinterPlacementMath.anglesMatchFacing(123.0F, -40.0F, Facing.UP, false));
        assertFalse(PrinterPlacementMath.anglesMatchFacing(123.0F, -35.0F, Facing.UP, false));
        assertTrue(PrinterPlacementMath.anglesMatchFacing(-75.0F, 50.0F, Facing.DOWN, false));
        assertTrue(PrinterPlacementMath.anglesMatchFacing(-75.0F, 45.0F, Facing.DOWN, false));
        assertFalse(PrinterPlacementMath.anglesMatchFacing(0.0F, 45.0F, Facing.DOWN, false));
        assertFalse(PrinterPlacementMath.anglesMatchFacing(0.0F, 0.0F, null, false));

        // Exact vanilla 1.18.2 Direction.getEntityFacingOrder dominance regression tests:
        // At diagonal yaw 40° / 44° and pitch 40°, vertical dominates over horizontal.
        assertFalse(PrinterPlacementMath.isHorizontalDominant(40.0F, 40.0F));
        assertFalse(PrinterPlacementMath.isHorizontalDominant(44.0F, 40.0F));
        assertFalse(PrinterPlacementMath.anglesMatchFacing(40.0F, 40.0F, Facing.SOUTH, false));
        assertFalse(PrinterPlacementMath.anglesMatchFacing(44.0F, 40.0F, Facing.SOUTH, false));
        assertTrue(PrinterPlacementMath.anglesMatchFacing(40.0F, 40.0F, Facing.DOWN, false));
        assertTrue(PrinterPlacementMath.anglesMatchFacing(44.0F, -40.0F, Facing.UP, false));

        // Cardinal yaw 0° at pitch 40° remains horizontal dominant.
        assertTrue(PrinterPlacementMath.isHorizontalDominant(0.0F, 40.0F));
        assertTrue(PrinterPlacementMath.anglesMatchFacing(0.0F, 40.0F, Facing.SOUTH, false));

        // Horizontal 6-direction observer with steep pitch must NOT match when horizontalOnly=false.
        assertFalse(PrinterPlacementMath.anglesMatchFacing(0.0F, 60.0F, Facing.SOUTH, false));
        assertFalse(PrinterPlacementMath.anglesMatchFacing(180.0F, -60.0F, Facing.NORTH, false));
        assertTrue(PrinterPlacementMath.anglesMatchFacing(0.0F, 60.0F, Facing.SOUTH, true));
    }

    @Test
    void reachDistanceInsideBoundaryAndOutside()
    {
        assertTrue(PrinterPlacementMath.isWithinReach(0.0D, 0.0D, 0.0D, 3.0D, 0.0D, 0.0D, 4.5D));
        assertTrue(PrinterPlacementMath.isWithinReach(0.0D, 0.0D, 0.0D, 4.5D, 0.0D, 0.0D, 4.5D));
        assertFalse(PrinterPlacementMath.isWithinReach(0.0D, 0.0D, 0.0D, 4.5001D, 0.0D, 0.0D, 4.5D));

        assertTrue(PrinterPlacementMath.isWithinReach(1.0D, 2.0D, 3.0D, 4.0D, 6.0D, 3.0D, 5.0D));
        assertFalse(PrinterPlacementMath.isWithinReach(1.0D, 2.0D, 3.0D, 4.0D, 6.01D, 3.0D, 5.0D));

        assertFalse(PrinterPlacementMath.isWithinReach(0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D));
        assertFalse(PrinterPlacementMath.isWithinReach(0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, -4.5D));
        assertFalse(PrinterPlacementMath.isWithinReach(0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, Double.NaN));
        assertFalse(PrinterPlacementMath.isWithinReach(0.0D, 0.0D, 0.0D, 0.0D, 0.0D, 0.0D, Double.POSITIVE_INFINITY));

        assertEquals(0.0D, PrinterPlacementMath.squaredDistanceEyeToBlockBox(0.5D, 0.5D, 0.5D, 0, 0, 0), 1e-9D);
        assertEquals(4.0D, PrinterPlacementMath.squaredDistanceEyeToBlockBox(3.0D, 0.5D, 0.5D, 0, 0, 0), 1e-9D);
        assertTrue(PrinterPlacementMath.isBlockCenterWithinReach(0.5D, 1.62D, 0.5D, 4, 1, 0, 4.5D));
        assertFalse(PrinterPlacementMath.isBlockCenterWithinReach(0.5D, 1.62D, 0.5D, 6, 1, 0, 4.5D));

        assertTrue(PrinterPlacementMath.isTooCloseToPlayer(0.5D, 0.0D, 0.5D, 0.5D, 1.62D, 0.5D, 0, 0, 0));
        assertFalse(PrinterPlacementMath.isTooCloseToPlayer(0.5D, 0.0D, 0.5D, 0.5D, 1.62D, 0.5D, 3, 1, 0));
    }

    @Test
    void wallMountAllModesAndAllFourFacings()
    {
        Facing[] horizontals = { Facing.NORTH, Facing.SOUTH, Facing.WEST, Facing.EAST };

        for (Facing facing : horizontals)
        {
            float expectedYaw = PrinterPlacementMath.yawForHorizontalFacing(facing);

            LookAngles floorAngles = PrinterPlacementMath.lookAnglesForWallMount(WallMountMode.FLOOR, facing);
            assertNotNull(floorAngles);
            assertEquals(expectedYaw, floorAngles.yaw(), 1e-4F);
            assertEquals(90.0F, floorAngles.pitch(), 1e-4F);
            assertEquals(Facing.UP, PrinterPlacementMath.supportFaceForWallMount(WallMountMode.FLOOR, facing));
            assertTrue(PrinterPlacementMath.matchesWallMountLook(floorAngles.yaw(), floorAngles.pitch(), WallMountMode.FLOOR, facing));
            assertFalse(PrinterPlacementMath.matchesWallMountLook(floorAngles.yaw(), 0.0F, WallMountMode.FLOOR, facing));

            LookAngles ceilingAngles = PrinterPlacementMath.lookAnglesForWallMount(WallMountMode.CEILING, facing);
            assertNotNull(ceilingAngles);
            assertEquals(expectedYaw, ceilingAngles.yaw(), 1e-4F);
            assertEquals(-90.0F, ceilingAngles.pitch(), 1e-4F);
            assertEquals(Facing.DOWN, PrinterPlacementMath.supportFaceForWallMount(WallMountMode.CEILING, facing));
            assertTrue(PrinterPlacementMath.matchesWallMountLook(ceilingAngles.yaw(), ceilingAngles.pitch(), WallMountMode.CEILING, facing));
            assertFalse(PrinterPlacementMath.matchesWallMountLook(ceilingAngles.yaw(), 0.0F, WallMountMode.CEILING, facing));

            float expectedWallYaw = PrinterPlacementMath.yawForHorizontalFacing(facing.getOpposite());
            LookAngles wallAngles = PrinterPlacementMath.lookAnglesForWallMount(WallMountMode.WALL, facing);
            assertNotNull(wallAngles);
            assertEquals(expectedWallYaw, wallAngles.yaw(), 1e-4F);
            assertEquals(0.0F, wallAngles.pitch(), 1e-4F);
            assertEquals(facing, PrinterPlacementMath.supportFaceForWallMount(WallMountMode.WALL, facing));
            assertTrue(PrinterPlacementMath.matchesWallMountLook(wallAngles.yaw(), wallAngles.pitch(), WallMountMode.WALL, facing));
            assertFalse(PrinterPlacementMath.matchesWallMountLook(expectedYaw, 0.0F, WallMountMode.WALL, facing));
        }

        assertNull(PrinterPlacementMath.lookAnglesForWallMount(WallMountMode.FLOOR, Facing.UP));
        assertNull(PrinterPlacementMath.lookAnglesForWallMount(WallMountMode.WALL, Facing.DOWN));
        assertNull(PrinterPlacementMath.lookAnglesForWallMount(null, Facing.NORTH));
        assertFalse(PrinterPlacementMath.matchesWallMountLook(0.0F, 90.0F, WallMountMode.FLOOR, Facing.UP));
    }

    @Test
    void doubleBlockBottomOnlyAndBedFootOnly()
    {
        assertEquals(DoubleBlockAction.PLACE_SELF, PrinterPlacementMath.resolveDoubleBlockAction(false));
        assertEquals(DoubleBlockAction.SKIP_UPPER_OR_HEAD, PrinterPlacementMath.resolveDoubleBlockAction(true));

        assertEquals(DoubleBlockAction.PLACE_SELF, PrinterPlacementMath.resolveBedAction(false));
        assertEquals(DoubleBlockAction.SKIP_UPPER_OR_HEAD, PrinterPlacementMath.resolveBedAction(true));
    }

    @Test
    void failureBackoffAndPositionCacheLifecycle()
    {
        assertEquals(6, PrinterPositionCache.computeBaseFailureBackoffTicks(0));
        assertEquals(6, PrinterPositionCache.computeBaseFailureBackoffTicks(1));
        assertEquals(6, PrinterPositionCache.computeBaseFailureBackoffTicks(4));
        assertEquals(8, PrinterPositionCache.computeBaseFailureBackoffTicks(6));
        assertEquals(22, PrinterPositionCache.computeBaseFailureBackoffTicks(20));

        assertEquals(6, PrinterPlacementMath.computeFailureBackoffTicks(1, 1));
        assertEquals(12, PrinterPlacementMath.computeFailureBackoffTicks(1, 2));
        assertEquals(18, PrinterPlacementMath.computeFailureBackoffTicks(1, 3));
        assertEquals(24, PrinterPlacementMath.computeFailureBackoffTicks(1, 4));
        assertEquals(24, PrinterPlacementMath.computeFailureBackoffTicks(1, 10));
        assertEquals(32, PrinterPlacementMath.computeFailureBackoffTicks(6, 5));

        PrinterPositionCache cache = new PrinterPositionCache();
        assertFalse(cache.isOnCooldown(10, 64, -5, 100L));

        int backoff1 = cache.recordFailure(10, 64, -5, 100L, 1);
        assertEquals(6, backoff1);
        assertEquals(1, cache.getFailureCount(10, 64, -5));
        assertTrue(cache.isOnCooldown(10, 64, -5, 100L));
        assertTrue(cache.isOnCooldown(10, 64, -5, 105L));
        assertFalse(cache.isOnCooldown(10, 64, -5, 106L));

        int backoff2 = cache.recordFailure(10, 64, -5, 106L, 1);
        assertEquals(12, backoff2);
        assertEquals(2, cache.getFailureCount(10, 64, -5));
        assertTrue(cache.isOnCooldown(10, 64, -5, 117L));
        assertFalse(cache.isOnCooldown(10, 64, -5, 118L));

        cache.recordPlaced(10, 64, -5, 200L, 6);
        assertEquals(0, cache.getFailureCount(10, 64, -5));
        assertTrue(cache.isOnCooldown(10, 64, -5, 205L));
        assertFalse(cache.isOnCooldown(10, 64, -5, 206L));

        cache.recordAttempt(5, 5, 5, 300L, 3);
        assertEquals(1, cache.size());

        cache.reset();
        assertEquals(0, cache.size());
        assertFalse(cache.isOnCooldown(5, 5, 5, 300L));
    }

    @Test
    void eyeCenteredOverheadEnumerationBounds()
    {
        double eyeY = 66.12D;
        double maxReach = 4.5D;
        int minY = PrinterPositionCache.minReachableBlockCoord(eyeY, maxReach);
        int maxY = PrinterPositionCache.maxReachableBlockCoord(eyeY, maxReach);

        assertTrue(minY <= 62);
        assertTrue(maxY >= 70);
        assertTrue(PrinterPlacementMath.isBlockCenterWithinReach(0.5D, eyeY, 0.5D, 0, 70, 0, maxReach));
        assertFalse(PrinterPlacementMath.isBlockCenterWithinReach(0.5D, eyeY, 0.5D, 0, 71, 0, maxReach));
    }

    @Test
    void failureRecordingIsAmortizedWithoutPruningEveryCall()
    {
        PrinterPositionCache cache = new PrinterPositionCache();
        cache.recordAttempt(1, 64, 1, 10L, 2);
        assertEquals(1, cache.size());

        // Advance well past expiry; recordFailure must NOT prune unrelated expired entries.
        cache.recordFailure(2, 64, 2, 100L, 4);
        assertEquals(2, cache.size());

        // Explicit once-per-scan prune removes expired entries.
        cache.pruneExpired(100L);
        assertEquals(1, cache.size());
    }

    @Test
    void fairBackpackCursorWrapAround()
    {
        PrinterPositionCache cache = new PrinterPositionCache();
        assertEquals(0, cache.getBackpackScanCursor(0));
        assertEquals(0, cache.getBackpackScanCursor(3));

        cache.advanceBackpackScanCursor(1, 3);
        assertEquals(1, cache.getBackpackScanCursor(3));

        cache.advanceBackpackScanCursor(1, 3);
        assertEquals(2, cache.getBackpackScanCursor(3));

        cache.advanceBackpackScanCursor(1, 3);
        assertEquals(0, cache.getBackpackScanCursor(3));

        cache.advanceBackpackScanCursor(5, 3);
        assertEquals(2, cache.getBackpackScanCursor(3));

        cache.reset();
        assertEquals(0, cache.getBackpackScanCursor(3));
    }
}
