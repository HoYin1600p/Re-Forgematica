package fi.dy.masa.litematica.util;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Pure-Java geometry and tick-rebasing helpers for schematic placement operations.
 * Must remain free of Minecraft and MaLiLib imports so unit tests can run hermetically.
 */
public final class SchematicPlacementBounds
{
    private SchematicPlacementBounds()
    {
    }

    public enum Axis
    {
        X,
        Y,
        Z
    }

    public enum PasteOperationMode
    {
        EXPORT_MCFUNCTION,
        DIRECT_PASTE,
        COMMAND_PASTE
    }

    /**
     * Immutable snapshot of a layer filter range taken at task construction time so
     * mid-task render layer changes never alter the placement write footprint.
     */
    public static final class LayerBoundsSnapshot
    {
        public static final LayerBoundsSnapshot UNRESTRICTED =
                new LayerBoundsSnapshot(Axis.Y, Integer.MIN_VALUE, Integer.MAX_VALUE, "ALL", true);

        private final Axis axis;
        private final int min;
        private final int max;
        private final String mode;
        private final boolean unrestricted;

        private LayerBoundsSnapshot(Axis axis, int min, int max, String mode, boolean unrestricted)
        {
            this.axis = Objects.requireNonNull(axis, "axis");
            this.min = min;
            this.max = max;
            this.mode = mode != null ? mode : (unrestricted ? "ALL" : "RANGE");
            this.unrestricted = unrestricted;
        }

        public static LayerBoundsSnapshot unrestricted()
        {
            return UNRESTRICTED;
        }

        public static LayerBoundsSnapshot restricted(Axis axis, int min, int max, @Nullable String mode)
        {
            return new LayerBoundsSnapshot(axis, min, max, mode, false);
        }

        public Axis getAxis()
        {
            return this.axis;
        }

        public int getMin()
        {
            return this.min;
        }

        public int getMax()
        {
            return this.max;
        }

        public String getMode()
        {
            return this.mode;
        }

        public boolean isUnrestricted()
        {
            return this.unrestricted;
        }

        @Override
        public boolean equals(Object obj)
        {
            if (this == obj)
            {
                return true;
            }
            if (!(obj instanceof LayerBoundsSnapshot))
            {
                return false;
            }
            LayerBoundsSnapshot other = (LayerBoundsSnapshot) obj;
            return this.min == other.min &&
                   this.max == other.max &&
                   this.unrestricted == other.unrestricted &&
                   this.axis == other.axis &&
                   this.mode.equals(other.mode);
        }

        @Override
        public int hashCode()
        {
            return Objects.hash(this.axis, this.min, this.max, this.mode, this.unrestricted);
        }

        @Override
        public String toString()
        {
            if (this.unrestricted)
            {
                return "LayerBoundsSnapshot[UNRESTRICTED]";
            }
            return "LayerBoundsSnapshot[axis=" + this.axis + ", min=" + this.min +
                   ", max=" + this.max + ", mode=" + this.mode + "]";
        }
    }

    /**
     * Immutable inclusive block bounding box. {@link #EMPTY} explicitly represents an empty
     * intersection and is distinct from {@code null} (which denotes an unrestricted filter).
     */
    public static final class ClampedBox
    {
        public static final ClampedBox EMPTY = new ClampedBox(0, 0, 0, -1, -1, -1, true);

        public final int minX;
        public final int minY;
        public final int minZ;
        public final int maxX;
        public final int maxY;
        public final int maxZ;
        private final boolean empty;

        private ClampedBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, boolean empty)
        {
            this.minX = minX;
            this.minY = minY;
            this.minZ = minZ;
            this.maxX = maxX;
            this.maxY = maxY;
            this.maxZ = maxZ;
            this.empty = empty;
        }

        public static ClampedBox of(int minX, int minY, int minZ, int maxX, int maxY, int maxZ)
        {
            if (minX > maxX || minY > maxY || minZ > maxZ)
            {
                return EMPTY;
            }
            return new ClampedBox(minX, minY, minZ, maxX, maxY, maxZ, false);
        }

        public boolean isEmpty()
        {
            return this.empty;
        }

        public boolean containsBlock(int x, int y, int z)
        {
            return !this.empty &&
                   x >= this.minX && x <= this.maxX &&
                   y >= this.minY && y <= this.maxY &&
                   z >= this.minZ && z <= this.maxZ;
        }

        public boolean containsPoint(double x, double y, double z)
        {
            return !this.empty &&
                   x >= (double) this.minX && x < (double) this.maxX + 1.0D &&
                   y >= (double) this.minY && y < (double) this.maxY + 1.0D &&
                   z >= (double) this.minZ && z < (double) this.maxZ + 1.0D;
        }

        @Override
        public boolean equals(Object obj)
        {
            if (this == obj)
            {
                return true;
            }
            if (!(obj instanceof ClampedBox))
            {
                return false;
            }
            ClampedBox other = (ClampedBox) obj;
            if (this.empty && other.empty)
            {
                return true;
            }
            return this.empty == other.empty &&
                   this.minX == other.minX &&
                   this.minY == other.minY &&
                   this.minZ == other.minZ &&
                   this.maxX == other.maxX &&
                   this.maxY == other.maxY &&
                   this.maxZ == other.maxZ;
        }

        @Override
        public int hashCode()
        {
            if (this.empty)
            {
                return 0;
            }
            return Objects.hash(this.minX, this.minY, this.minZ, this.maxX, this.maxY, this.maxZ);
        }

        @Override
        public String toString()
        {
            if (this.empty)
            {
                return "ClampedBox[EMPTY]";
            }
            return "ClampedBox[(" + this.minX + "," + this.minY + "," + this.minZ + ")->(" +
                   this.maxX + "," + this.maxY + "," + this.maxZ + ")]";
        }
    }

    /**
     * Intersects the given box (normalizing inverted min/max corners) with the inclusive world
     * Y range and optional layer bounds snapshot. Returns {@link ClampedBox#EMPTY} when the
     * intersection is empty (never {@code null}).
     */
    public static ClampedBox intersect(int bMinX, int bMinY, int bMinZ,
                                       int bMaxX, int bMaxY, int bMaxZ,
                                       int worldMinY, int worldMaxY,
                                       @Nullable LayerBoundsSnapshot layerBounds)
    {
        if (worldMinY > worldMaxY)
        {
            return ClampedBox.EMPTY;
        }

        int minX = Math.min(bMinX, bMaxX);
        int maxX = Math.max(bMinX, bMaxX);
        int minY = Math.max(Math.min(bMinY, bMaxY), worldMinY);
        int maxY = Math.min(Math.max(bMinY, bMaxY), worldMaxY);
        int minZ = Math.min(bMinZ, bMaxZ);
        int maxZ = Math.max(bMinZ, bMaxZ);

        if (layerBounds != null && !layerBounds.isUnrestricted())
        {
            if (layerBounds.getMin() > layerBounds.getMax())
            {
                return ClampedBox.EMPTY;
            }

            switch (layerBounds.getAxis())
            {
                case X:
                    minX = Math.max(minX, layerBounds.getMin());
                    maxX = Math.min(maxX, layerBounds.getMax());
                    break;
                case Y:
                    minY = Math.max(minY, layerBounds.getMin());
                    maxY = Math.min(maxY, layerBounds.getMax());
                    break;
                case Z:
                    minZ = Math.max(minZ, layerBounds.getMin());
                    maxZ = Math.min(maxZ, layerBounds.getMax());
                    break;
                default:
                    return ClampedBox.EMPTY;
            }
        }

        return ClampedBox.of(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * Rebases a schematic-stored relative tick delay onto the destination world time,
     * clamping negative delays to zero and saturating at {@link Long#MAX_VALUE}.
     */
    public static long rebaseScheduledTickTime(long destinationWorldTime, long storedRelativeDelay)
    {
        long delay = Math.max(0L, storedRelativeDelay);
        if (destinationWorldTime > 0L && delay > Long.MAX_VALUE - destinationWorldTime)
        {
            return Long.MAX_VALUE;
        }
        return destinationWorldTime + delay;
    }

    /**
     * Returns whether the continuous world point {@code (x, y, z)} lies within chunk
     * {@code (chunkX, chunkZ)} and, when {@code box} is non-null, strictly within {@code box}.
     * Always returns {@code false} for {@link ClampedBox#EMPTY} or NaN coordinates.
     */
    public static boolean isPointWithinChunkAndBox(double x, double y, double z,
                                                   int chunkX, int chunkZ,
                                                   @Nullable ClampedBox box)
    {
        final double chunkMinX = ((long) chunkX) << 4;
        final double chunkMinZ = ((long) chunkZ) << 4;

        if (!(x >= chunkMinX && x < chunkMinX + 16.0D && z >= chunkMinZ && z < chunkMinZ + 16.0D))
        {
            return false;
        }

        if (box != null)
        {
            return !box.isEmpty() && box.containsPoint(x, y, z);
        }

        return true;
    }

    /**
     * Resolves the paste execution mode from configuration and server topology before any
     * destructive project-paste deletion is scheduled.
     */
    public static PasteOperationMode resolvePasteMode(boolean pasteToMcfunction, boolean integratedServerRunning)
    {
        if (pasteToMcfunction)
        {
            return PasteOperationMode.EXPORT_MCFUNCTION;
        }
        return integratedServerRunning ? PasteOperationMode.DIRECT_PASTE : PasteOperationMode.COMMAND_PASTE;
    }

    /**
     * Returns whether a project paste in the given mode should delete the previous area before pasting.
     */
    public static boolean shouldDeleteBeforeProjectPaste(PasteOperationMode mode)
    {
        return mode != PasteOperationMode.EXPORT_MCFUNCTION;
    }

    /**
     * Returns whether {@code layerBounds} represents a restricted range with {@code min > max}.
     */
    public static boolean hasEmptyLayerRange(@Nullable LayerBoundsSnapshot layerBounds)
    {
        return layerBounds != null && !layerBounds.isUnrestricted() && layerBounds.getMin() > layerBounds.getMax();
    }

    /**
     * Returns whether a block placement may be skipped under {@code changedBlocksOnly}.
     * Blocks carrying block-entity NBT are never skipped solely because the block state matches.
     */
    public static boolean shouldSkipUnchangedBlock(boolean changedBlocksOnly, boolean sameState, boolean hasBlockEntityNbt)
    {
        return changedBlocksOnly && sameState && !hasBlockEntityNbt;
    }

    /**
     * Filters a transformed entity root position against the owning chunk ({@code floor(coord) >> 4})
     * and the active layer-axis range only, without clipping against sub-region block box extents.
     */
    public static boolean isEntityWithinChunkAndLayer(double x, double y, double z,
                                                      int chunkX, int chunkZ,
                                                      @Nullable LayerBoundsSnapshot layerBounds)
    {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
        {
            return false;
        }

        double fx = Math.floor(x);
        double fy = Math.floor(y);
        double fz = Math.floor(z);

        if (fx < Integer.MIN_VALUE || fx > Integer.MAX_VALUE ||
            fy < Integer.MIN_VALUE || fy > Integer.MAX_VALUE ||
            fz < Integer.MIN_VALUE || fz > Integer.MAX_VALUE)
        {
            return false;
        }

        int bx = (int) fx;
        int bz = (int) fz;

        if ((bx >> 4) != chunkX || (bz >> 4) != chunkZ)
        {
            return false;
        }

        if (layerBounds == null || layerBounds.isUnrestricted())
        {
            return true;
        }

        if (layerBounds.getMin() > layerBounds.getMax())
        {
            return false;
        }

        int axisCoord;
        switch (layerBounds.getAxis())
        {
            case X:
                axisCoord = bx;
                break;
            case Z:
                axisCoord = bz;
                break;
            case Y:
            default:
                axisCoord = (int) fy;
                break;
        }

        return axisCoord >= layerBounds.getMin() && axisCoord <= layerBounds.getMax();
    }

    /**
     * Returns whether an entity's floored coordinate on the active layer axis lies within
     * {@code [layerMin, layerMax]}. Returns {@code true} when unrestricted, and ignores the
     * other two axes so bounding-box intersection checks can compose cleanly with layer filtering.
     */
    public static boolean isEntityInLayerAxis(double x, double y, double z,
                                              @Nullable LayerBoundsSnapshot layerBounds)
    {
        if (layerBounds == null || layerBounds.isUnrestricted())
        {
            return true;
        }

        if (layerBounds.getMin() > layerBounds.getMax())
        {
            return false;
        }

        double rawCoord;
        switch (layerBounds.getAxis())
        {
            case X:
                rawCoord = x;
                break;
            case Z:
                rawCoord = z;
                break;
            case Y:
            default:
                rawCoord = y;
                break;
        }

        if (!Double.isFinite(rawCoord))
        {
            return false;
        }

        double floored = Math.floor(rawCoord);

        if (floored < Integer.MIN_VALUE || floored > Integer.MAX_VALUE)
        {
            return false;
        }

        int coord = (int) floored;
        return coord >= layerBounds.getMin() && coord <= layerBounds.getMax();
    }

    /**
     * Checks whether a {@code setBlockState} call should be treated as a failure.
     * Treats matching resulting states (e.g., barrier over cleared chest) and in-bounds
     * air-to-air writes (e.g., MC 1.18.2 empty-section {@code cave_air}/{@code void_air}
     * writes returning {@code null}) as non-failures.
     */
    public static boolean isBlockWriteFailure(boolean setOk,
                                              boolean targetIsAir,
                                              boolean resultingIsAir,
                                              boolean inWorldHeight,
                                              boolean resultingMatchesTarget)
    {
        return !setOk && !resultingMatchesTarget && !(targetIsAir && resultingIsAir && inWorldHeight);
    }

    public static final int MAX_SPLIT_SUB_BOXES = 65536;

    /**
     * Splits {@code box} into non-overlapping sub-boxes whose individual volumes do not exceed
     * {@code maxVolume}, splitting horizontally (X/Z) as well as vertically (Y) using
     * overflow-safe {@code long} arithmetic. Returns an empty list for invalid inputs or
     * when the resulting split count exceeds {@link #MAX_SPLIT_SUB_BOXES}.
     */
    public static List<ClampedBox> splitBoxToMaxVolume(@Nullable ClampedBox box, int maxVolume)
    {
        if (box == null || box.isEmpty() || maxVolume <= 0)
        {
            return Collections.emptyList();
        }

        long sizeX = (long) box.maxX - (long) box.minX + 1L;
        long sizeY = (long) box.maxY - (long) box.minY + 1L;
        long sizeZ = (long) box.maxZ - (long) box.minZ + 1L;
        long maxVol = maxVolume;

        if (sizeX <= 0L || sizeY <= 0L || sizeZ <= 0L)
        {
            return Collections.emptyList();
        }

        if (sizeX <= maxVol / sizeZ)
        {
            long tileXZ = sizeX * sizeZ;
            if (sizeY <= maxVol / tileXZ)
            {
                return Collections.singletonList(box);
            }
        }

        long sliceX = Math.min(sizeX, maxVol);
        long sliceZ = Math.max(1L, Math.min(sizeZ, maxVol / sliceX));
        long sliceXZ = sliceX * sliceZ;
        long sliceY = Math.max(1L, Math.min(sizeY, maxVol / sliceXZ));

        long countX = (sizeX - 1L) / sliceX + 1L;
        long countY = (sizeY - 1L) / sliceY + 1L;
        long countZ = (sizeZ - 1L) / sliceZ + 1L;

        try
        {
            long totalBoxes = Math.multiplyExact(Math.multiplyExact(countX, countY), countZ);
            if (totalBoxes > MAX_SPLIT_SUB_BOXES)
            {
                return Collections.emptyList();
            }
        }
        catch (ArithmeticException e)
        {
            return Collections.emptyList();
        }

        List<ClampedBox> result = new ArrayList<>();

        for (long z = box.minZ; z <= box.maxZ; z += sliceZ)
        {
            int zMax = (int) Math.min((long) box.maxZ, z + sliceZ - 1L);

            for (long x = box.minX; x <= box.maxX; x += sliceX)
            {
                int xMax = (int) Math.min((long) box.maxX, x + sliceX - 1L);

                for (long y = box.minY; y <= box.maxY; y += sliceY)
                {
                    int yMax = (int) Math.min((long) box.maxY, y + sliceY - 1L);
                    result.add(ClampedBox.of((int) x, (int) y, (int) z, xMax, yMax, zMax));
                }
            }
        }

        return result;
    }

    /**
     * Returns the inclusive-to-selector delta ({@code max - min}) for vanilla Minecraft
     * {@code @e[x,y,z,dx,dy,dz]} selectors, which add {@code +1} internally.
     */
    public static int selectorDelta(int min, int max)
    {
        return Math.max(0, max - min);
    }
}
