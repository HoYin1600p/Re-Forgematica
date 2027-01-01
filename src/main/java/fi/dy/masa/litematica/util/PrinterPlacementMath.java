package fi.dy.masa.litematica.util;

public final class PrinterPlacementMath
{
    public static final double MIN_PLAYER_CLEARANCE_SQUARED = 1.0D;

    private PrinterPlacementMath()
    {
    }

    public enum Axis
    {
        X,
        Y,
        Z
    }

    public enum WallMountMode
    {
        FLOOR,
        WALL,
        CEILING
    }

    public enum DoubleBlockAction
    {
        PLACE_SELF,
        SKIP_UPPER_OR_HEAD
    }

    public enum Facing
    {
        DOWN(0, -1, 0, false),
        UP(0, 1, 0, false),
        NORTH(0, 0, -1, true),
        SOUTH(0, 0, 1, true),
        WEST(-1, 0, 0, true),
        EAST(1, 0, 0, true);

        private final int offsetX;
        private final int offsetY;
        private final int offsetZ;
        private final boolean horizontal;

        Facing(int offsetX, int offsetY, int offsetZ, boolean horizontal)
        {
            this.offsetX = offsetX;
            this.offsetY = offsetY;
            this.offsetZ = offsetZ;
            this.horizontal = horizontal;
        }

        public int getOffsetX()
        {
            return this.offsetX;
        }

        public int getOffsetY()
        {
            return this.offsetY;
        }

        public int getOffsetZ()
        {
            return this.offsetZ;
        }

        public boolean isHorizontal()
        {
            return this.horizontal;
        }

        public Facing getOpposite()
        {
            return switch (this)
            {
                case DOWN -> UP;
                case UP -> DOWN;
                case NORTH -> SOUTH;
                case SOUTH -> NORTH;
                case WEST -> EAST;
                case EAST -> WEST;
            };
        }

        public static Facing fromYaw(float yaw)
        {
            int index = (int) Math.floor(yaw / 90.0D + 0.5D) & 3;
            return switch (index)
            {
                case 0 -> SOUTH;
                case 1 -> WEST;
                case 2 -> NORTH;
                default -> EAST;
            };
        }
    }

    public record LookAngles(float yaw, float pitch)
    {
    }

    public static float normalizeYaw(float yaw)
    {
        float value = yaw % 360.0F;

        if (value >= 180.0F)
        {
            value -= 360.0F;
        }

        if (value < -180.0F)
        {
            value += 360.0F;
        }

        return value == -0.0F ? 0.0F : value;
    }

    public static float clampPitch(float pitch)
    {
        if (pitch < -90.0F)
        {
            return -90.0F;
        }

        if (pitch > 90.0F)
        {
            return 90.0F;
        }

        return pitch;
    }

    public static float angleDeltaDegrees(float from, float to)
    {
        return normalizeYaw(to - from);
    }

    public static float absAngleDeltaDegrees(float from, float to)
    {
        return Math.abs(angleDeltaDegrees(from, to));
    }

    public static boolean anglesWithinTolerance(float currentYaw, float currentPitch,
                                                float targetYaw, float targetPitch,
                                                float yawTolerance, float pitchTolerance)
    {
        if (yawTolerance < 0.0F || pitchTolerance < 0.0F)
        {
            return false;
        }

        float yawDiff = absAngleDeltaDegrees(currentYaw, targetYaw);
        float pitchDiff = Math.abs(clampPitch(currentPitch) - clampPitch(targetPitch));
        return yawDiff <= yawTolerance && pitchDiff <= pitchTolerance;
    }

    public static boolean isHorizontalDominant(float yaw, float pitch)
    {
        double pitchRad = Math.toRadians(clampPitch(pitch));
        double yawRad = Math.toRadians(normalizeYaw(yaw));
        double maxHorizontal = Math.max(Math.abs(Math.sin(yawRad)), Math.abs(Math.cos(yawRad)));
        return Math.abs(Math.sin(pitchRad)) <= maxHorizontal * Math.cos(pitchRad);
    }

    public static boolean anglesMatchFacing(float currentYaw, float currentPitch,
                                            Facing desiredFacing, boolean horizontalOnly)
    {
        if (desiredFacing == null)
        {
            return false;
        }

        float pitch = clampPitch(currentPitch);

        if (desiredFacing == Facing.UP)
        {
            return pitch < 0.0F && isHorizontalDominant(currentYaw, pitch) == false;
        }

        if (desiredFacing == Facing.DOWN)
        {
            return pitch > 0.0F && isHorizontalDominant(currentYaw, pitch) == false;
        }

        if (horizontalOnly == false && isHorizontalDominant(currentYaw, pitch) == false)
        {
            return false;
        }

        return Facing.fromYaw(currentYaw) == desiredFacing;
    }

    public static boolean matchesWallMountLook(float currentYaw, float currentPitch,
                                               WallMountMode mode, Facing horizontalFacing)
    {
        if (mode == null || horizontalFacing == null || horizontalFacing.isHorizontal() == false)
        {
            return false;
        }

        float pitch = clampPitch(currentPitch);

        return switch (mode)
        {
            case FLOOR -> pitch > 0.0F && isHorizontalDominant(currentYaw, pitch) == false && Facing.fromYaw(currentYaw) == horizontalFacing;
            case CEILING -> pitch < 0.0F && isHorizontalDominant(currentYaw, pitch) == false && Facing.fromYaw(currentYaw) == horizontalFacing;
            case WALL -> isHorizontalDominant(currentYaw, pitch) && Facing.fromYaw(currentYaw) == horizontalFacing.getOpposite();
        };
    }

    public static float yawForHorizontalFacing(Facing facing)
    {
        if (facing == null)
        {
            return 0.0F;
        }

        return switch (facing)
        {
            case NORTH -> -180.0F;
            case SOUTH -> 0.0F;
            case WEST -> 90.0F;
            case EAST -> -90.0F;
            case UP, DOWN -> 0.0F;
        };
    }

    public static LookAngles lookAnglesForFacing(Facing direction)
    {
        if (direction == null)
        {
            return new LookAngles(0.0F, 0.0F);
        }

        return switch (direction)
        {
            case DOWN -> new LookAngles(0.0F, 90.0F);
            case UP -> new LookAngles(0.0F, -90.0F);
            case NORTH -> new LookAngles(-180.0F, 0.0F);
            case SOUTH -> new LookAngles(0.0F, 0.0F);
            case WEST -> new LookAngles(90.0F, 0.0F);
            case EAST -> new LookAngles(-90.0F, 0.0F);
        };
    }

    public static LookAngles lookAnglesForYaw(float yaw)
    {
        return new LookAngles(normalizeYaw(yaw), 0.0F);
    }

    public static float yawForRotationProperty(int rotation, boolean invertHalfTurn)
    {
        int adjusted = invertHalfTurn ? (rotation + 8) & 15 : rotation & 15;
        return normalizeYaw(adjusted * 22.5F);
    }

    public static LookAngles lookAnglesForWallMount(WallMountMode mode, Facing horizontalFacing)
    {
        if (mode == null || horizontalFacing == null || horizontalFacing.isHorizontal() == false)
        {
            return null;
        }

        return switch (mode)
        {
            case FLOOR -> new LookAngles(yawForHorizontalFacing(horizontalFacing), 90.0F);
            case CEILING -> new LookAngles(yawForHorizontalFacing(horizontalFacing), -90.0F);
            case WALL -> new LookAngles(yawForHorizontalFacing(horizontalFacing.getOpposite()), 0.0F);
        };
    }

    public static Facing supportFaceForWallMount(WallMountMode mode, Facing horizontalFacing)
    {
        if (mode == null)
        {
            return null;
        }

        return switch (mode)
        {
            case FLOOR -> Facing.UP;
            case CEILING -> Facing.DOWN;
            case WALL -> (horizontalFacing != null && horizontalFacing.isHorizontal()) ? horizontalFacing : null;
        };
    }

    public static Facing lookDirectionForAxis(Axis axis)
    {
        if (axis == null)
        {
            return Facing.SOUTH;
        }

        return switch (axis)
        {
            case X -> Facing.EAST;
            case Y -> Facing.UP;
            case Z -> Facing.SOUTH;
        };
    }

    public static double squaredDistanceEyeToPoint(double eyeX, double eyeY, double eyeZ,
                                                   double targetX, double targetY, double targetZ)
    {
        double dx = targetX - eyeX;
        double dy = targetY - eyeY;
        double dz = targetZ - eyeZ;
        return dx * dx + dy * dy + dz * dz;
    }

    public static double squaredDistanceEyeToBlockCenter(double eyeX, double eyeY, double eyeZ,
                                                         int blockX, int blockY, int blockZ)
    {
        return squaredDistanceEyeToPoint(eyeX, eyeY, eyeZ, blockX + 0.5D, blockY + 0.5D, blockZ + 0.5D);
    }

    public static double squaredDistanceEyeToBlockBox(double eyeX, double eyeY, double eyeZ,
                                                      int blockX, int blockY, int blockZ)
    {
        double closestX = Math.max(blockX, Math.min(eyeX, blockX + 1.0D));
        double closestY = Math.max(blockY, Math.min(eyeY, blockY + 1.0D));
        double closestZ = Math.max(blockZ, Math.min(eyeZ, blockZ + 1.0D));
        return squaredDistanceEyeToPoint(eyeX, eyeY, eyeZ, closestX, closestY, closestZ);
    }

    public static boolean isWithinReach(double eyeX, double eyeY, double eyeZ,
                                        double targetX, double targetY, double targetZ,
                                        double maxReach)
    {
        if (Double.isFinite(maxReach) == false || maxReach <= 0.0D)
        {
            return false;
        }

        double maxReachSq = maxReach * maxReach;
        return squaredDistanceEyeToPoint(eyeX, eyeY, eyeZ, targetX, targetY, targetZ) <= maxReachSq;
    }

    public static boolean isBlockCenterWithinReach(double eyeX, double eyeY, double eyeZ,
                                                   int blockX, int blockY, int blockZ,
                                                   double maxReach)
    {
        return isWithinReach(eyeX, eyeY, eyeZ, blockX + 0.5D, blockY + 0.5D, blockZ + 0.5D, maxReach);
    }

    public static boolean isTooCloseToPlayer(double playerX, double playerY, double playerZ,
                                             double eyeX, double eyeY, double eyeZ,
                                             int blockX, int blockY, int blockZ)
    {
        double cx = blockX + 0.5D;
        double cy = blockY + 0.5D;
        double cz = blockZ + 0.5D;
        return squaredDistanceEyeToPoint(playerX, playerY, playerZ, cx, cy, cz) <= MIN_PLAYER_CLEARANCE_SQUARED ||
               squaredDistanceEyeToPoint(eyeX, eyeY, eyeZ, cx, cy, cz) <= MIN_PLAYER_CLEARANCE_SQUARED;
    }

    public static DoubleBlockAction resolveDoubleBlockAction(boolean isUpperHalf)
    {
        return isUpperHalf ? DoubleBlockAction.SKIP_UPPER_OR_HEAD : DoubleBlockAction.PLACE_SELF;
    }

    public static DoubleBlockAction resolveBedAction(boolean isHeadPart)
    {
        return isHeadPart ? DoubleBlockAction.SKIP_UPPER_OR_HEAD : DoubleBlockAction.PLACE_SELF;
    }

    public static int computeFailureBackoffTicks(int configuredInterval, int failureCount)
    {
        return PrinterPositionCache.computeFailureBackoffTicks(configuredInterval, failureCount);
    }
}
