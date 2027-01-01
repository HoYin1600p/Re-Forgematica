package fi.dy.masa.litematica;

import net.minecraftforge.fml.ModList;

public class Reference
{
    public static final String MOD_ID = "forgematica";
    public static final String MOD_NAME = "Re-Forgematica";
    public static final String MOD_VERSION = resolveModVersion();

    private static String resolveModVersion()
    {
        ModList modList = ModList.get();
        return modList == null
                ? "unknown"
                : modList.getModContainerById(MOD_ID)
                        .map(container -> container.getModInfo().getVersion().toString())
                        .orElse("?");
    }
}
