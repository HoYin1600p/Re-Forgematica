package org.thinkingstudio.forgematica.network;

import io.netty.handler.codec.DecoderException;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.PacketByteBuf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;

import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

public class ServerScopePacket
{
    public static final int MAX_SCOPE_CHARS = 128;
    public static final int MAX_SCOPE_UTF8_BYTES = 128;

    private final String scope;

    public ServerScopePacket(String scope)
    {
        this.scope = scope;
    }

    public String getScope()
    {
        return this.scope;
    }

    public static boolean isValidScopeLength(String scope)
    {
        return scope != null
                && !scope.isBlank()
                && scope.length() <= MAX_SCOPE_CHARS
                && scope.getBytes(StandardCharsets.UTF_8).length <= MAX_SCOPE_UTF8_BYTES;
    }

    public static void encode(ServerScopePacket packet, PacketByteBuf buf)
    {
        if (!isValidScopeLength(packet.scope))
        {
            throw new IllegalArgumentException(
                    "Server storage scope must be 1.." + MAX_SCOPE_CHARS
                            + " chars and at most " + MAX_SCOPE_UTF8_BYTES + " UTF-8 bytes");
        }

        buf.writeString(packet.scope, MAX_SCOPE_CHARS);
    }

    public static ServerScopePacket decode(PacketByteBuf buf)
    {
        String scope = buf.readString(MAX_SCOPE_CHARS);

        if (!isValidScopeLength(scope))
        {
            throw new DecoderException(
                    "Server storage scope must be 1.." + MAX_SCOPE_CHARS
                            + " chars and at most " + MAX_SCOPE_UTF8_BYTES + " UTF-8 bytes");
        }

        return new ServerScopePacket(scope);
    }

    public static void handle(ServerScopePacket packet, Supplier<NetworkEvent.Context> contextSupplier)
    {
        NetworkEvent.Context context = contextSupplier.get();

        if (context.getDirection() != NetworkDirection.PLAY_TO_CLIENT)
        {
            context.setPacketHandled(true);
            return;
        }

        ClientConnection sourceConnection = context.getNetworkManager();
        context.enqueueWork(() ->
                DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () ->
                        org.thinkingstudio.forgematica.client.ClientServerScopeHandler.handle(packet.scope, sourceConnection)));
        context.setPacketHandled(true);
    }
}
