package fi.dy.masa.litematica.util;

import fi.dy.masa.malilib.config.IConfigOptionListEntry;
import fi.dy.masa.malilib.util.StringUtils;

public enum BlockInfoAlignment implements IConfigOptionListEntry
{
    CENTER      ("center",      "litematica.label.alignment.center"),
    TOP_CENTER  ("top_center",  "litematica.label.alignment.top_center");

    private final String configString;
    private final String unlocName;

    private BlockInfoAlignment(String configString, String unlocName)
    {
        this.configString = configString;
        this.unlocName = unlocName;
    }

    @Override
    public String getStringValue()
    {
        return this.configString;
    }

    @Override
    public String getDisplayName()
    {
        return StringUtils.translate(this.unlocName);
    }

    @Override
    public IConfigOptionListEntry cycle(boolean forward)
    {
        return ConfigOptionListHelper.cycle(values(), this.ordinal(), forward);
    }

    @Override
    public BlockInfoAlignment fromString(String name)
    {
        return fromStringStatic(name);
    }

    public static BlockInfoAlignment fromStringStatic(String name)
    {
        return ConfigOptionListHelper.fromString(values(), name, CENTER);
    }
}
