package org.thinkingstudio.forgematica.network;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public class ServerStorageScopeEvents
{
    @SubscribeEvent
    public static void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event)
    {
        if (event.getPlayer() instanceof ServerPlayerEntity player)
        {
            MinecraftServer server = player.getServer();

            if (server != null && server.isDedicated())
            {
                ServerScopeNetworking.sendServerScope(player);
            }
        }
    }
}
