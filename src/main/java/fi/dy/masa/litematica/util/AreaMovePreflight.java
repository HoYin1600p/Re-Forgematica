package fi.dy.masa.litematica.util;

import java.util.List;

/**
 * Pure-Java preflight helpers for area MOVE operations.
 * Keeps conflict detection free of Minecraft class initialization for unit tests.
 */
public final class AreaMovePreflight
{
    public record IntBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ)
    {
        public static IntBox proper(int x1, int y1, int z1, int x2, int y2, int z2)
        {
            return new IntBox(
                    Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                    Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));
        }

        public boolean contains(int x, int y, int z)
        {
            return x >= this.minX && x <= this.maxX &&
                   y >= this.minY && y <= this.maxY &&
                   z >= this.minZ && z <= this.maxZ;
        }

        public IntBox translated(int dx, int dy, int dz)
        {
            return new IntBox(
                    this.minX + dx, this.minY + dy, this.minZ + dz,
                    this.maxX + dx, this.maxY + dy, this.maxZ + dz);
        }
    }

    private AreaMovePreflight()
    {
    }

    /**
     * Determines whether placing a moved non-air source block at a destination position
     * would be silently skipped (causing permanent block loss after source deletion).
     * Overlapping source positions are not conflicts because the source region is cleared
     * before the paste phase executes.
     */
    public static boolean isDestinationConflict(
            boolean replaceAll,
            boolean replaceWithNonAir,
            boolean srcIsAir,
            boolean dstIsAir,
            boolean dstInsideSource)
    {
        if (replaceAll || replaceWithNonAir)
        {
            return false;
        }

        return srcIsAir == false && dstIsAir == false && dstInsideSource == false;
    }

    public static boolean isInsideAnyBox(int x, int y, int z, List<IntBox> boxes)
    {
        for (IntBox box : boxes)
        {
            if (box.contains(x, y, z))
            {
                return true;
            }
        }

        return false;
    }
}
