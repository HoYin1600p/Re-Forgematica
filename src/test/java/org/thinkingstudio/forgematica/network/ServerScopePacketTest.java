package org.thinkingstudio.forgematica.network;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.ClientConnection;
import net.minecraft.network.PacketByteBuf;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerScopePacketTest
{
    private static void withPacketBuf(Consumer<PacketByteBuf> action)
    {
        ByteBuf raw = Unpooled.buffer();
        try
        {
            action.accept(new PacketByteBuf(raw));
        }
        finally
        {
            raw.release();
        }
    }

    private static void assertRejectedSymmetrically(String scope)
    {
        assertFalse(ServerScopePacket.isValidScopeLength(scope));
        withPacketBuf(buf ->
        {
            assertThrows(IllegalArgumentException.class, () -> ServerScopePacket.encode(new ServerScopePacket(scope), buf));
            buf.writeString(scope);
            assertThrows(DecoderException.class, () -> ServerScopePacket.decode(buf));
        });
    }

    @Test
    void roundTripValidScopes()
    {
        String[] scopes = {
                "a",
                UUID.randomUUID().toString(),
                "x".repeat(ServerScopePacket.MAX_SCOPE_CHARS),
                // 64 chars of U+00E9 = 128 UTF-8 bytes (exact multibyte boundary).
                "\u00e9".repeat(64)
        };

        for (String scope : scopes)
        {
            assertTrue(ServerScopePacket.isValidScopeLength(scope));
            withPacketBuf(buf ->
            {
                ServerScopePacket.encode(new ServerScopePacket(scope), buf);
                ServerScopePacket decoded = ServerScopePacket.decode(buf);
                assertEquals(scope, decoded.getScope());
            });
        }
    }

    @Test
    void rejectsNullAndEmptyScopes()
    {
        assertFalse(ServerScopePacket.isValidScopeLength(null));
        assertFalse(ServerScopePacket.isValidScopeLength(""));

        withPacketBuf(buf ->
        {
            assertThrows(IllegalArgumentException.class, () -> ServerScopePacket.encode(new ServerScopePacket(null), buf));
            assertThrows(IllegalArgumentException.class, () -> ServerScopePacket.encode(new ServerScopePacket(""), buf));
        });
    }

    @Test
    void rejects129AsciiCharsSymmetrically()
    {
        assertRejectedSymmetrically("a".repeat(ServerScopePacket.MAX_SCOPE_CHARS + 1));
    }

    @Test
    void rejectsWhitespaceOnlyScopes()
    {
        for (String blank : new String[]{" ", "   ", "\t  \n", "\u2003", " \u2003 "})
        {
            assertRejectedSymmetrically(blank);
        }
    }

    @Test
    void handleRejectsWrongDirection() throws Exception
    {
        Constructor<NetworkEvent.Context> ctor = NetworkEvent.Context.class.getDeclaredConstructor(
                ClientConnection.class, NetworkDirection.class, int.class);
        ctor.setAccessible(true);
        NetworkEvent.Context context = ctor.newInstance(null, NetworkDirection.PLAY_TO_SERVER, 0);

        ServerScopePacket.handle(new ServerScopePacket("valid-scope"), () -> context);

        assertTrue(context.getPacketHandled());
    }

    @Test
    void rejectsMultibyteUtf8Exceeding128BytesEvenWhenCharsWithinLimit()
    {
        // 65 chars of U+00E9 = 130 UTF-8 bytes (> 128), while char length is 65 (<= 128).
        String multibyte = "\u00e9".repeat(65);
        assertTrue(multibyte.length() <= ServerScopePacket.MAX_SCOPE_CHARS);
        assertTrue(multibyte.getBytes(StandardCharsets.UTF_8).length > ServerScopePacket.MAX_SCOPE_UTF8_BYTES);
        assertRejectedSymmetrically(multibyte);
    }

    @Test
    void decodeRejectsEmptyString()
    {
        withPacketBuf(buf ->
        {
            buf.writeString("");
            assertThrows(DecoderException.class, () -> ServerScopePacket.decode(buf));
        });
    }
}
