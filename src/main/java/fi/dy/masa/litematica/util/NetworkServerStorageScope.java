package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.network.ClientConnection;

import javax.annotation.Nullable;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Predicate;

public class NetworkServerStorageScope
{
    private static final StorageScopeState STATE = new StorageScopeState();
    private static final AtomicLong SERVER_JOIN_GENERATION = new AtomicLong();
    private static final Predicate<Object> CONNECTION_OPEN =
            conn -> conn instanceof ClientConnection clientConnection && clientConnection.isOpen();

    public static long getServerJoinGeneration()
    {
        return SERVER_JOIN_GENERATION.get();
    }

    public static void onClientChatMessage(String message)
    {
        MinecraftClient mc = MinecraftClient.getInstance();

        if (isScopingEnabled() == false || isIntegratedOrSingleplayer(mc))
        {
            return;
        }

        ClientPlayNetworkHandler handler = mc.getNetworkHandler();
        ClientConnection connection = handler != null ? handler.getConnection() : null;

        if (connection == null || connection.isOpen() == false)
        {
            return;
        }

        String commandsCsv = Configs.Generic.SERVER_STORAGE_SCOPE_COMMANDS.getStringValue();
        String target = StorageScopeState.parseTransferCommandTarget(
                message, StorageScopeState.parseConfiguredCommands(commandsCsv));

        if (StorageScopeState.sanitizeScopeName(target) == null)
        {
            return;
        }

        if (mc.world != null)
        {
            DataManager.saveForServerTransfer();
        }

        STATE.recordPendingFromCommand(message, commandsCsv, true, false, connection, mc.world != null);
    }

    public static void onPreGameJoin(@Nullable Object joinToken, @Nullable ClientConnection connection)
    {
        MinecraftClient mc = MinecraftClient.getInstance();
        onPreGameJoin(joinToken, connection, mc.world != null);
    }

    public static void onPreGameJoin(@Nullable Object joinToken, @Nullable ClientConnection connection, boolean hadLoadedWorld)
    {
        MinecraftClient mc = MinecraftClient.getInstance();
        boolean handled = STATE.onPreGameJoin(
                joinToken,
                connection,
                Configs.Generic.SERVER_STORAGE_SCOPE_INITIAL.getStringValue(),
                isScopingEnabled(),
                isIntegratedOrSingleplayer(mc),
                hadLoadedWorld);

        if (handled)
        {
            SERVER_JOIN_GENERATION.incrementAndGet();
        }
    }

    public static void onWorldLoadPost(@Nullable ClientWorld worldAfter)
    {
        MinecraftClient mc = MinecraftClient.getInstance();
        STATE.onWorldLoadPost(
                worldAfter != null,
                CONNECTION_OPEN,
                Configs.Generic.SERVER_STORAGE_SCOPE_INITIAL.getStringValue(),
                isScopingEnabled(),
                isIntegratedOrSingleplayer(mc));
    }

    public static void onPostDisconnected()
    {
        SERVER_JOIN_GENERATION.incrementAndGet();
        STATE.onPostDisconnected();
    }

    public static boolean isKeepingScopeDuringTransfer()
    {
        return STATE.isKeepingScopeDuringTransfer(CONNECTION_OPEN);
    }

    public static boolean isUnscopedMigrationAllowed()
    {
        MinecraftClient mc = MinecraftClient.getInstance();
        return STATE.isUnscopedMigrationAllowed(isScopingEnabled(), isIntegratedOrSingleplayer(mc));
    }

    public static boolean isIntegratedOrSingleplayer(@Nullable MinecraftClient mc)
    {
        return mc == null || mc.isIntegratedServerRunning() || mc.isInSingleplayer();
    }

    @Nullable
    public static String getActiveStorageScope()
    {
        MinecraftClient mc = MinecraftClient.getInstance();
        return STATE.getActiveScope(isScopingEnabled(), isIntegratedOrSingleplayer(mc));
    }

    @Nullable
    public static String getActiveLegacyStorageScope()
    {
        MinecraftClient mc = MinecraftClient.getInstance();
        return STATE.getActiveLegacyScope(isScopingEnabled(), isIntegratedOrSingleplayer(mc));
    }

    public static void setServerProvidedScope(String scope)
    {
        MinecraftClient mc = MinecraftClient.getInstance();

        if (isScopingEnabled() == false || isIntegratedOrSingleplayer(mc))
        {
            return;
        }

        String safeName = STATE.peekChangedServerScope(scope, true, false);

        if (safeName == null)
        {
            return;
        }

        if (mc.world != null)
        {
            DataManager.save();
        }

        STATE.commitServerProvidedScope(safeName, StorageScopeState.sanitizeLegacyScopeName(scope));

        if (mc.world != null)
        {
            SophisticatedBackpacksCompat.resetSessionState();
            QuarkRotationCompat.resetSessionState();
            SchematicPrinter.resetSessionState();
            WorldUtils.clearEasyPlacePositions();
            SchematicWorldHandler.recreateSchematicWorld(false, mc.world);
            DataManager.load();
        }
    }

    private static boolean isScopingEnabled()
    {
        return Configs.Generic.SERVER_STORAGE_SCOPE_FROM_COMMANDS.getBooleanValue();
    }
}
