package fi.dy.masa.litematica.util;

import fi.dy.masa.malilib.config.IConfigOptionListEntry;

/**
 * Shared cycling and string lookup helpers for {@link IConfigOptionListEntry} enums.
 */
public final class ConfigOptionListHelper
{
    private ConfigOptionListHelper()
    {
    }

    public static <T extends Enum<T> & IConfigOptionListEntry> T cycle(T[] values, int ordinal, boolean forward)
    {
        int id = ordinal + (forward ? 1 : -1);

        if (id >= values.length)
        {
            id = 0;
        }
        else if (id < 0)
        {
            id = values.length - 1;
        }

        return values[id];
    }

    public static <T extends Enum<T> & IConfigOptionListEntry> T fromString(T[] values, String name, T fallback)
    {
        for (T entry : values)
        {
            if (entry.getStringValue().equalsIgnoreCase(name))
            {
                return entry;
            }
        }

        return fallback;
    }
}
