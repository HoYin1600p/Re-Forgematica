package fi.dy.masa.litematica.materials;

public final class MaterialListCountFormatter
{
    private MaterialListCountFormatter()
    {
    }

    public static String formatCountString(int count, int maxStackSize, String shulkerBoxAbbr)
    {
        if (maxStackSize <= 0)
        {
            return String.format("%d", count);
        }

        int stacks = count / maxStackSize;
        int remainder = count % maxStackSize;
        double boxCount = (double) count / (27D * maxStackSize);

        if (count > maxStackSize)
        {
            if (boxCount >= 1.0)
            {
                return String.format("%d (%.2f %s)", count, boxCount, shulkerBoxAbbr);
            }
            else if (remainder > 0)
            {
                return String.format("%d (%d x %d + %d)", count, stacks, maxStackSize, remainder);
            }
            else
            {
                return String.format("%d (%d x %d)", count, stacks, maxStackSize);
            }
        }
        else
        {
            return String.format("%d", count);
        }
    }
}
