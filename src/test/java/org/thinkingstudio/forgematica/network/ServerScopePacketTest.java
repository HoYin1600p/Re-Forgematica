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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerScopePacketTest
{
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
            ByteBuf raw = Unpooled.buffer();
            try
            {
                PacketByteBuf buf = new PacketByteBuf(raw);
                ServerScopePacket.encode(new ServerScopePacket(scope), buf);
                ServerScopePacket decoded = ServerScopePacket.decode(buf);
                assertEquals(scope, decoded.getScope());
            }
            finally
            {
                raw.release();
            }
        }
    }

    @Test
    void rejectsNullAndEmptyScopes()
    {
        assertFalse(ServerScopePacket.isValidScopeLength(null));
        assertFalse(ServerScopePacket.isValidScopeLength(""));

        ByteBuf raw = Unpooled.buffer();
        try
        {
            PacketByteBuf buf = new PacketByteBuf(raw);
            assertThrows(IllegalArgumentException.class, () -> ServerScopePacket.encode(new ServerScopePacket(null), buf));
            assertThrows(IllegalArgumentException.class, () -> ServerScopePacket.encode(new ServerScopePacket(""), buf));
        }
        finally
        {
            raw.release();
        }
    }

    @Test
    void rejects129AsciiCharsSymmetrically()
    {
        String tooLong = "a".repeat(ServerScopePacket.MAX_SCOPE_CHARS + 1);
        assertFalse(ServerScopePacket.isValidScopeLength(tooLong));

        ByteBuf raw = Unpooled.buffer();
        try
        {
            PacketByteBuf buf = new PacketByteBuf(raw);
            assertThrows(IllegalArgumentException.class, () -> ServerScopePacket.encode(new ServerScopePacket(tooLong), buf));

            buf.writeString(tooLong);
            assertThrows(DecoderException.class, () -> ServerScopePacket.decode(buf));
        }
        finally
        {
            raw.release();
        }
    }

    @Test
    void rejectsWhitespaceOnlyScopes()
    {
        String[] blanks = {" ", "   ", "\t  \n", "\u2003", " \u2003 "};

        for (String blank : blanks)
        {
            assertFalse(ServerScopePacket.isValidScopeLength(blank));

            ByteBuf raw = Unpooled.buffer();
            try
            {
                PacketByteBuf buf = new PacketByteBuf(raw);
                assertThrows(IllegalArgumentException.class, () -> ServerScopePacket.encode(new ServerScopePacket(blank), buf));

                buf.writeString(blank);
                assertThrows(DecoderException.class, () -> ServerScopePacket.decode(buf));
            }
            finally
            {
                raw.release();
            }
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
        assertFalse(ServerScopePacket.isValidScopeLength(multibyte));

        ByteBuf raw = Unpooled.buffer();
        try
        {
            PacketByteBuf buf = new PacketByteBuf(raw);
            assertThrows(IllegalArgumentException.class, () -> ServerScopePacket.encode(new ServerScopePacket(multibyte), buf));

            // Also verify decode rejects it if a peer bypassed encode checks.
            buf.writeString(multibyte);
            assertThrows(DecoderException.class, () -> ServerScopePacket.decode(buf));
        }
        finally
        {
            raw.release();
        }
    }

    @Test
    void decodeRejectsEmptyString()
    {
        ByteBuf raw = Unpooled.buffer();
        try
        {
            PacketByteBuf buf = new PacketByteBuf(raw);
            buf.writeString("");
            assertThrows(DecoderException.class, () -> ServerScopePacket.decode(buf));
        }
        finally
        {
            raw.release();
        }
    }
}
