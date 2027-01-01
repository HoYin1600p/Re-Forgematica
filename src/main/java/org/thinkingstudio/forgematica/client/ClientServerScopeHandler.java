package org.thinkingstudio.forgematica.client;

import fi.dy.masa.litematica.util.NetworkServerStorageScope;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.ClientConnection;

import javax.annotation.Nullable;

public class ClientServerScopeHandler
{
    public static void handle(String scope, @Nullable ClientConnection sourceConnection)
    {
        MinecraftClient mc = MinecraftClient.getInstance();

        if (mc.isIntegratedServerRunning() || mc.isInSingleplayer())
        {
            return;
        }

        if (sourceConnection != null &&
            (mc.getNetworkHandler() == null ||
             mc.getNetworkHandler().getConnection() != sourceConnection ||
             !sourceConnection.isOpen()))
        {
            return;
        }

        NetworkServerStorageScope.setServerProvidedScope(scope);
    }
}
