package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.util.QuarkRotationMapping.MappedLockProfile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuarkRotationMappingTest
{
    @ParameterizedTest
    @CsvSource({
            "north, south, north",
            "south, north, south",
            "east, west, east",
            "west, east, west"
    })
    void stairsInvertHorizontalFacingAndTripleOppositeMatchesQuark(String blockFacing, String expectedRotated, String expectedProfileFacing)
    {
        assertEquals(expectedRotated, QuarkRotationMapping.mapRotationDirection(blockFacing, true, false));

        MappedLockProfile profile = QuarkRotationMapping.mapLockProfile(blockFacing, QuarkRotationMapping.HALF_TOP, true, false);
        assertNotNull(profile);
        assertEquals(expectedProfileFacing, profile.getProfileFacing());
        assertEquals(QuarkRotationMapping.HALF_TOP, profile.getHalf());

        assertEquals(blockFacing, simulateQuarkFixBlockRotation(profile.getProfileFacing(), true, false));
    }

    @Test
    void stairsRejectVerticalDirections()
    {
        assertNull(QuarkRotationMapping.mapRotationDirection("up", true, false));
        assertNull(QuarkRotationMapping.mapRotationDirection("down", true, false));
        assertNull(QuarkRotationMapping.mapLockProfile("up", QuarkRotationMapping.HALF_TOP, true, false));
        assertNull(QuarkRotationMapping.mapLockProfile("down", QuarkRotationMapping.HALF_BOTTOM, true, false));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "observer",
            "door",
            "fence_gate",
            "bed",
            "anvil",
            "dispenser",
            "piston",
            "chest",
            "furnace"
    })
    void nonStairsBlocksUseDirectFacingWithoutPlayerConventionInversion(String blockKind)
    {
        for (String facing : new String[] { "north", "south", "east", "west" })
        {
            assertEquals(facing, QuarkRotationMapping.mapRotationDirection(facing, false, false), blockKind);

            MappedLockProfile profile = QuarkRotationMapping.mapLockProfile(facing, QuarkRotationMapping.HALF_NONE, false, false);
            assertNotNull(profile, blockKind);
            assertEquals(QuarkRotationMapping.oppositeDirection(facing), profile.getProfileFacing(), blockKind);
            assertEquals(QuarkRotationMapping.HALF_NONE, profile.getHalf(), blockKind);

            assertEquals(facing, simulateQuarkFixBlockRotation(profile.getProfileFacing(), false, false), blockKind);
        }
    }

    @ParameterizedTest
    @CsvSource({
            "up, up, down",
            "down, down, up"
    })
    void directionalNonStairsSupportVerticalFacings(String blockFacing, String expectedRotated, String expectedProfileFacing)
    {
        assertEquals(expectedRotated, QuarkRotationMapping.mapRotationDirection(blockFacing, false, false));

        MappedLockProfile profile = QuarkRotationMapping.mapLockProfile(blockFacing, QuarkRotationMapping.HALF_NONE, false, false);
        assertNotNull(profile);
        assertEquals(expectedProfileFacing, profile.getProfileFacing());
        assertEquals(blockFacing, QuarkRotationMapping.oppositeDirection(profile.getProfileFacing()));
    }

    @ParameterizedTest
    @CsvSource({
            "down, down, up",
            "north, south, north",
            "south, north, south",
            "east, west, east",
            "west, east, west"
    })
    void hopperFacingKeepsDownAndInvertsHorizontalDirectionsMatchingQuarkBytecode(String hopperFacing, String expectedRotated, String expectedProfileFacing)
    {
        assertEquals(expectedRotated, QuarkRotationMapping.mapRotationDirection(hopperFacing, false, true));

        MappedLockProfile profile = QuarkRotationMapping.mapLockProfile(hopperFacing, QuarkRotationMapping.HALF_NONE, false, true);
        assertNotNull(profile);
        assertEquals(expectedProfileFacing, profile.getProfileFacing());
        assertEquals(QuarkRotationMapping.HALF_NONE, profile.getHalf());
        assertEquals(hopperFacing, simulateQuarkFixBlockRotation(profile.getProfileFacing(), false, true));
    }

    @Test
    void hopperRejectsUpEvenIfHalfIsProvided()
    {
        assertNull(QuarkRotationMapping.mapRotationDirection("up", false, true));
        assertNull(QuarkRotationMapping.mapRotationDirection("UP", false, true));
        assertNull(QuarkRotationMapping.mapLockProfile("up", QuarkRotationMapping.HALF_NONE, false, true));
        assertNull(QuarkRotationMapping.mapLockProfile("up", QuarkRotationMapping.HALF_BOTTOM, false, true));
    }

    @Test
    void halfOnlySlabDefaultsToDownRotationAndUpProfileFacing()
    {
        MappedLockProfile topSlab = QuarkRotationMapping.mapLockProfile(null, QuarkRotationMapping.HALF_TOP, false, false);
        assertNotNull(topSlab);
        assertEquals("up", topSlab.getProfileFacing());
        assertEquals(QuarkRotationMapping.HALF_TOP, topSlab.getHalf());

        MappedLockProfile bottomSlab = QuarkRotationMapping.mapLockProfile(null, QuarkRotationMapping.HALF_BOTTOM, false, false);
        assertNotNull(bottomSlab);
        assertEquals("up", bottomSlab.getProfileFacing());
        assertEquals(QuarkRotationMapping.HALF_BOTTOM, bottomSlab.getHalf());

        assertNull(QuarkRotationMapping.mapLockProfile(null, QuarkRotationMapping.HALF_NONE, false, false));
    }

    @Test
    void handlesNullBlankAndUnsupportedInputsSafely()
    {
        assertNull(QuarkRotationMapping.mapRotationDirection(null, false, false));
        assertNull(QuarkRotationMapping.mapRotationDirection(null, true, false));
        assertNull(QuarkRotationMapping.mapRotationDirection(null, false, true));
        assertNull(QuarkRotationMapping.mapRotationDirection("", false, false));
        assertNull(QuarkRotationMapping.mapRotationDirection("double", false, false));
        assertNull(QuarkRotationMapping.normalizeDirectionName("diagonal"));
        assertNull(QuarkRotationMapping.oppositeDirection(null));
        assertNull(QuarkRotationMapping.oppositeDirection("invalid"));

        assertEquals("north", QuarkRotationMapping.normalizeDirectionName("  NoRtH "));
        assertTrue(QuarkRotationMapping.isHorizontal("WEST"));
        assertFalse(QuarkRotationMapping.isHorizontal("up"));
        assertFalse(QuarkRotationMapping.isHorizontal("down"));
        assertFalse(QuarkRotationMapping.isHorizontal(null));
    }

    @Test
    void mapsAxesSlabTypesAndBlockHalves()
    {
        assertEquals("east", QuarkRotationMapping.mapAxisToDirection("x"));
        assertEquals("up", QuarkRotationMapping.mapAxisToDirection("Y"));
        assertEquals("south", QuarkRotationMapping.mapAxisToDirection(" z "));
        assertNull(QuarkRotationMapping.mapAxisToDirection("w"));
        assertNull(QuarkRotationMapping.mapAxisToDirection(null));

        assertEquals(QuarkRotationMapping.HALF_BOTTOM, QuarkRotationMapping.mapSlabTypeToHalf("bottom"));
        assertEquals(QuarkRotationMapping.HALF_TOP, QuarkRotationMapping.mapSlabTypeToHalf("TOP"));
        assertEquals(QuarkRotationMapping.HALF_NONE, QuarkRotationMapping.mapSlabTypeToHalf("double"));
        assertEquals(QuarkRotationMapping.HALF_NONE, QuarkRotationMapping.mapSlabTypeToHalf(null));

        assertEquals(QuarkRotationMapping.HALF_BOTTOM, QuarkRotationMapping.mapBlockHalfToHalf("bottom"));
        assertEquals(QuarkRotationMapping.HALF_TOP, QuarkRotationMapping.mapBlockHalfToHalf("top"));
        assertEquals(QuarkRotationMapping.HALF_NONE, QuarkRotationMapping.mapBlockHalfToHalf("other"));
        assertEquals(QuarkRotationMapping.HALF_NONE, QuarkRotationMapping.mapBlockHalfToHalf(null));
    }

    @Test
    void invalidHalfIsNormalizedToNone()
    {
        MappedLockProfile profile = QuarkRotationMapping.mapLockProfile("north", 42, false, false);
        assertNotNull(profile);
        assertEquals("south", profile.getProfileFacing());
        assertEquals(QuarkRotationMapping.HALF_NONE, profile.getHalf());
    }

    @Test
    void clearRetryStatePerformsExactlyThreeDelayedRetriesAndPreservesConfirmationClear()
    {
        // Case 1: immediate clear fails -> at most 3 delayed retries before stopping
        QuarkRotationCompat.ClearRetryState failedState = new QuarkRotationCompat.ClearRetryState();
        failedState.scheduleAfterImmediateSend(false, 7L, 2, QuarkRotationCompat.MAX_CLEAR_RETRIES);
        assertEquals(7L, failedState.getJoinGeneration());

        int attempts = 0;

        for (int tick = 0; tick < 20; ++tick)
        {
            if (failedState.onTickShouldSend())
            {
                ++attempts;
                failedState.onSendResult(false, 2);
            }
        }

        assertEquals(3, attempts);
        assertFalse(failedState.isPending());

        // Case 2: immediate clear fails, second delayed retry succeeds -> stops cleanly after 2 retries
        QuarkRotationCompat.ClearRetryState recoveredState = new QuarkRotationCompat.ClearRetryState();
        recoveredState.scheduleAfterImmediateSend(false, 8L, 2, QuarkRotationCompat.MAX_CLEAR_RETRIES);
        int recoveredAttempts = 0;

        for (int tick = 0; tick < 20; ++tick)
        {
            if (recoveredState.onTickShouldSend())
            {
                ++recoveredAttempts;
                recoveredState.onSendResult(recoveredAttempts == 2, 2);
            }
        }

        assertEquals(2, recoveredAttempts);
        assertFalse(recoveredState.isPending());

        // Case 3: immediate clear succeeds -> sends exactly 1 intentional delayed confirmation clear
        QuarkRotationCompat.ClearRetryState confirmState = new QuarkRotationCompat.ClearRetryState();
        confirmState.scheduleAfterImmediateSend(true, 9L, 2, QuarkRotationCompat.MAX_CLEAR_RETRIES);
        int confirmAttempts = 0;

        for (int tick = 0; tick < 20; ++tick)
        {
            if (confirmState.onTickShouldSend())
            {
                ++confirmAttempts;
                confirmState.onSendResult(false, 2);
            }
        }

        assertEquals(1, confirmAttempts);
        assertFalse(confirmState.isPending());
    }

    @ParameterizedTest
    @CsvSource({
            "AUTO, true, true, false, V3",
            "AUTO, true, false, false, SLAB_ONLY",
            "V3, true, false, false, NONE",
            "V2, true, false, false, NONE",
            "SLAB_ONLY, true, false, false, SLAB_ONLY",
            "NONE, true, false, false, NONE",
            "V3, true, true, false, V3",
            "V2, true, true, false, V2",
            "AUTO, false, false, true, V2",
            "AUTO, false, false, false, SLAB_ONLY",
            "V3, false, false, false, V3"
    })
    void protocolDowngradePreservesSlabOnlyAndDowngradesAutoV2V3InSingleplayer(
            String configured, boolean singleplayer, boolean spHandlingEnabled, boolean carpetServer, String expected)
    {
        PlacementProtocolRules.ProtocolKind resolved = PlacementProtocolRules.resolveEffectiveProtocol(
                PlacementProtocolRules.ProtocolKind.valueOf(configured), singleplayer, spHandlingEnabled, carpetServer);
        assertEquals(PlacementProtocolRules.ProtocolKind.valueOf(expected), resolved);
    }

    @Test
    void nullConfiguredProtocolDefaultsToAutoRules()
    {
        assertEquals(PlacementProtocolRules.ProtocolKind.V3,
                PlacementProtocolRules.resolveEffectiveProtocol(null, true, true, false));
        assertEquals(PlacementProtocolRules.ProtocolKind.SLAB_ONLY,
                PlacementProtocolRules.resolveEffectiveProtocol(null, true, false, false));
    }

    /**
     * Models Quark 1.18.2 LockRotationModule.fixBlockRotation -> getRotatedState(state, profile.facing.getOpposite(), half):
     * - FACING_HOPPER: dir == DOWN ? dir : dir.getOpposite()
     * - StairsBlock:   dir.getOpposite()
     * - FACING / HORIZONTAL_FACING: dir directly
     */
    private static String simulateQuarkFixBlockRotation(String profileFacing, boolean isStairs, boolean isHopper)
    {
        String dir = QuarkRotationMapping.oppositeDirection(profileFacing);

        if (isHopper)
        {
            return "down".equals(dir) ? dir : QuarkRotationMapping.oppositeDirection(dir);
        }

        if (isStairs)
        {
            return QuarkRotationMapping.oppositeDirection(dir);
        }

        return dir;
    }
}
