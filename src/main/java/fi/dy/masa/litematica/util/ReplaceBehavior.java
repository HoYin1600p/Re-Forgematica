package fi.dy.masa.litematica.util;

import fi.dy.masa.malilib.config.IConfigOptionListEntry;
import fi.dy.masa.malilib.util.StringUtils;

public enum ReplaceBehavior implements IConfigOptionListEntry
{
    NONE            ("none",            "litematica.gui.label.replace_behavior.none"),
    ALL             ("all",             "litematica.gui.label.replace_behavior.all"),
    WITH_NON_AIR    ("with_non_air",    "litematica.gui.label.replace_behavior.with_non_air");

    private final String configString;
    private final String translationKey;

    private ReplaceBehavior(String configString, String translationKey)
    {
        this.configString = configString;
        this.translationKey = translationKey;
    }

    @Override
    public String getStringValue()
    {
        return this.configString;
    }

    @Override
    public String getDisplayName()
    {
        return StringUtils.translate(this.translationKey);
    }

    @Override
    public IConfigOptionListEntry cycle(boolean forward)
    {
        return ConfigOptionListHelper.cycle(values(), this.ordinal(), forward);
    }

    @Override
    public ReplaceBehavior fromString(String name)
    {
        return fromStringStatic(name);
    }

    public static ReplaceBehavior fromStringStatic(String name)
    {
        return ConfigOptionListHelper.fromString(values(), name, NONE);
    }
}
