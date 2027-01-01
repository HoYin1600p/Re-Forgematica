package fi.dy.masa.litematica.util;

import fi.dy.masa.malilib.config.IConfigOptionListEntry;
import fi.dy.masa.malilib.util.StringUtils;

public enum BlockInfoListType implements IConfigOptionListEntry
{
    ALL             ("all",             "litematica.gui.label.block_info_list_type.all"),
    RENDER_LAYERS   ("render_layers",   "litematica.gui.label.block_info_list_type.render_layers");

    private final String configString;
    private final String translationKey;

    private BlockInfoListType(String configString, String translationKey)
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
    public BlockInfoListType fromString(String name)
    {
        return fromStringStatic(name);
    }

    public static BlockInfoListType fromStringStatic(String name)
    {
        return ConfigOptionListHelper.fromString(values(), name, ALL);
    }
}
