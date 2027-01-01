package fi.dy.masa.litematica.world;

public final class ChunkSectionMath
{
    private static final int SECTION_SHIFT = 4;

    private ChunkSectionMath()
    {
    }

    public static int sectionCountForHeight(int height)
    {
        if (height <= 0)
        {
            return 0;
        }

        return ((height - 1) >>> SECTION_SHIFT) + 1;
    }

    public static int sectionIndexFromY(int y, int bottomY, int height)
    {
        if (height <= 0)
        {
            return -1;
        }

        long topY = (long) bottomY + (long) height;

        if (y < bottomY || y >= topY)
        {
            return -1;
        }

        return (y >> SECTION_SHIFT) - (bottomY >> SECTION_SHIFT);
    }

    public static boolean isInSectionBounds(int index, int sectionCount)
    {
        return sectionCount > 0 && index >= 0 && index < sectionCount;
    }
}
