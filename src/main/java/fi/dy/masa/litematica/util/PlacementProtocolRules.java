package fi.dy.masa.litematica.util;

import javax.annotation.Nullable;

/**
 * Pure-Java effective placement protocol resolution rules (zero Minecraft or MaLiLib dependencies).
 */
public final class PlacementProtocolRules
{
    public enum ProtocolKind
    {
        AUTO,
        V3,
        V2,
        SLAB_ONLY,
        NONE
    }

    private PlacementProtocolRules()
    {
    }

    public static ProtocolKind resolveEffectiveProtocol(@Nullable ProtocolKind configured, boolean singleplayer,
                                                        boolean spHandlingEnabled, boolean carpetServer)
    {
        ProtocolKind kind = configured != null ? configured : ProtocolKind.AUTO;

        if (kind == ProtocolKind.AUTO)
        {
            if (singleplayer)
            {
                return spHandlingEnabled ? ProtocolKind.V3 : ProtocolKind.SLAB_ONLY;
            }

            return carpetServer ? ProtocolKind.V2 : ProtocolKind.SLAB_ONLY;
        }

        if (singleplayer && spHandlingEnabled == false &&
            (kind == ProtocolKind.V2 || kind == ProtocolKind.V3))
        {
            return ProtocolKind.NONE;
        }

        return kind;
    }
}
