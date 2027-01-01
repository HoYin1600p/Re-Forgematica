package fi.dy.masa.litematica.util;

import javax.annotation.Nullable;
import java.util.Locale;

/**
 * Pure-Java direction and half mapping matching Quark 1.18.2's LockRotationModule.
 *
 * Quark's fixBlockRotation passes profile.facing.getOpposite() to getRotatedState, which:
 * - writes FACING and HORIZONTAL_FACING directly,
 * - inverts StairsBlock horizontally, and
 * - for HOPPER_FACING writes DOWN directly and inverts horizontal directions (rejecting UP).
 */
public final class QuarkRotationMapping
{
    public static final int HALF_NONE = -1;
    public static final int HALF_BOTTOM = 0;
    public static final int HALF_TOP = 1;

    private QuarkRotationMapping()
    {
    }

    /**
     * Maps a raw block facing name to the target rotation direction name expected by Quark's
     * getRotatedState before the final LockProfile inversion.
     */
    @Nullable
    public static String mapRotationDirection(@Nullable String directionName, boolean isStairs, boolean isHopper)
    {
        String normalized = normalizeDirectionName(directionName);

        if (normalized == null)
        {
            return null;
        }

        if (isHopper)
        {
            if ("up".equals(normalized))
            {
                return null;
            }

            return "down".equals(normalized) ? "down" : oppositeDirection(normalized);
        }

        if (isStairs)
        {
            return isHorizontal(normalized) ? oppositeDirection(normalized) : null;
        }

        return normalized;
    }

    /**
     * Maps a block facing name and optional half value to Quark's LockProfile direction and half.
     * Because Quark passes profile.facing.getOpposite() into getRotatedState, the returned
     * profileFacing is the opposite of the mapped rotation direction.
     */
    @Nullable
    public static MappedLockProfile mapLockProfile(@Nullable String directionName, int half, boolean isStairs, boolean isHopper)
    {
        int normalizedHalf = normalizeHalf(half);
        String rotationDirection;

        if (directionName == null)
        {
            rotationDirection = normalizedHalf != HALF_NONE ? "down" : null;
        }
        else
        {
            rotationDirection = mapRotationDirection(directionName, isStairs, isHopper);
        }

        if (rotationDirection == null)
        {
            return null;
        }

        String profileFacing = oppositeDirection(rotationDirection);
        return profileFacing != null ? new MappedLockProfile(profileFacing, normalizedHalf) : null;
    }

    @Nullable
    public static String mapAxisToDirection(@Nullable String axisName)
    {
        if (axisName == null)
        {
            return null;
        }

        return switch (axisName.trim().toLowerCase(Locale.ROOT))
        {
            case "x" -> "east";
            case "y" -> "up";
            case "z" -> "south";
            default -> null;
        };
    }

    public static int mapSlabTypeToHalf(@Nullable String slabTypeName)
    {
        if (slabTypeName == null)
        {
            return HALF_NONE;
        }

        return switch (slabTypeName.trim().toLowerCase(Locale.ROOT))
        {
            case "bottom" -> HALF_BOTTOM;
            case "top" -> HALF_TOP;
            default -> HALF_NONE;
        };
    }

    public static int mapBlockHalfToHalf(@Nullable String blockHalfName)
    {
        if (blockHalfName == null)
        {
            return HALF_NONE;
        }

        return switch (blockHalfName.trim().toLowerCase(Locale.ROOT))
        {
            case "bottom" -> HALF_BOTTOM;
            case "top" -> HALF_TOP;
            default -> HALF_NONE;
        };
    }

    private static final java.util.Map<String, String> OPPOSITE_DIRECTIONS = java.util.Map.of(
            "down", "up",
            "up", "down",
            "north", "south",
            "south", "north",
            "west", "east",
            "east", "west");

    @Nullable
    public static String normalizeDirectionName(@Nullable String directionName)
    {
        if (directionName == null)
        {
            return null;
        }

        String normalized = directionName.trim().toLowerCase(Locale.ROOT);
        return OPPOSITE_DIRECTIONS.containsKey(normalized) ? normalized : null;
    }

    @Nullable
    public static String oppositeDirection(@Nullable String directionName)
    {
        String normalized = normalizeDirectionName(directionName);
        return normalized != null ? OPPOSITE_DIRECTIONS.get(normalized) : null;
    }

    public static boolean isHorizontal(@Nullable String directionName)
    {
        String normalized = normalizeDirectionName(directionName);
        return "north".equals(normalized) ||
               "south".equals(normalized) ||
               "east".equals(normalized) ||
               "west".equals(normalized);
    }

    private static int normalizeHalf(int half)
    {
        return (half == HALF_BOTTOM || half == HALF_TOP) ? half : HALF_NONE;
    }

    public static final class MappedLockProfile
    {
        private final String profileFacing;
        private final int half;

        public MappedLockProfile(String profileFacing, int half)
        {
            this.profileFacing = profileFacing;
            this.half = half;
        }

        public String getProfileFacing()
        {
            return this.profileFacing;
        }

        public int getHalf()
        {
            return this.half;
        }
    }
}
