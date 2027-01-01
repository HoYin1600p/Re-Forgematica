package org.thinkingstudio.forgematica.network;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerStorageScopeIdentityTest
{
    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp()
    {
        ServerStorageScopeIdentity.resetForTesting();
    }

    @Test
    void missingFileCreatesValidUuidAndEmptyScopeName() throws IOException
    {
        Path configFile = tempDir.resolve("forgematica-server.properties");

        String scope = ServerStorageScopeIdentity.loadOrCreateScope(configFile);

        assertTrue(Files.isRegularFile(configFile));
        UUID parsed = UUID.fromString(scope);
        assertEquals(parsed.toString(), scope);

        Properties props = loadProperties(configFile);
        assertEquals(scope, props.getProperty("serverStorageScopeId").toLowerCase());
        assertEquals("", props.getProperty("serverStorageScopeName"));
    }

    @Test
    void secondLoadReturnsSameUuidWithoutRewritingFile() throws IOException
    {
        Path configFile = tempDir.resolve("forgematica-server.properties");

        String first = ServerStorageScopeIdentity.loadOrCreateScope(configFile);
        byte[] originalBytes = Files.readAllBytes(configFile);
        FileTime originalMtime = Files.getLastModifiedTime(configFile);

        String second = ServerStorageScopeIdentity.loadOrCreateScope(configFile);

        assertEquals(first, second);
        assertArrayEquals(originalBytes, Files.readAllBytes(configFile));
        assertEquals(originalMtime, Files.getLastModifiedTime(configFile));
    }

    @Test
    void customScopeNameIsLowercasedAndReturned() throws IOException
    {
        Path configFile = tempDir.resolve("forgematica-server.properties");
        String content = "serverStorageScopeId=11111111-2222-3333-4444-555555555555\n"
                + "serverStorageScopeName=Vault_Main-01\n";
        Files.writeString(configFile, content, StandardCharsets.UTF_8);

        String scope = ServerStorageScopeIdentity.loadOrCreateScope(configFile);

        assertEquals("vault_main-01", scope);
        assertEquals(content, Files.readString(configFile, StandardCharsets.UTF_8));
    }

    @Test
    void oversizeScopeNameCharsFallsBackToIdWithoutOverwritingFile() throws IOException
    {
        Path configFile = tempDir.resolve("forgematica-server.properties");
        String id = "11111111-2222-3333-4444-555555555555";
        String tooLong = "a".repeat(ServerScopePacket.MAX_SCOPE_CHARS + 1);
        String content = "serverStorageScopeId=" + id + "\nserverStorageScopeName=" + tooLong + "\n";
        Files.writeString(configFile, content, StandardCharsets.UTF_8);

        String scope = ServerStorageScopeIdentity.loadOrCreateScope(configFile);

        assertEquals(id, scope);
        assertEquals(content, Files.readString(configFile, StandardCharsets.UTF_8));
    }

    @Test
    void oversizeScopeNameUtf8BytesFallsBackToIdWithoutOverwritingFile() throws IOException
    {
        Path configFile = tempDir.resolve("forgematica-server.properties");
        String id = "11111111-2222-3333-4444-555555555555";
        // 65 chars of U+00E9 = 130 UTF-8 bytes (> 128), even though char length <= 128.
        String tooManyBytes = "\u00e9".repeat(65);
        String content = "serverStorageScopeId=" + id + "\nserverStorageScopeName=" + tooManyBytes + "\n";
        Files.writeString(configFile, content, StandardCharsets.UTF_8);
        byte[] originalBytes = Files.readAllBytes(configFile);

        String scope = ServerStorageScopeIdentity.loadOrCreateScope(configFile);

        assertEquals(id, scope);
        assertArrayEquals(originalBytes, Files.readAllBytes(configFile));
    }

    @Test
    void utf8NonAsciiScopeNamesRoundTripCleanly() throws IOException
    {
        String id = "11111111-2222-3333-4444-555555555555";
        String[] names = {"caf\u00e9", "\u6771\u4eac"};

        for (int i = 0; i < names.length; i++)
        {
            Path configFile = tempDir.resolve("utf8-" + i + ".properties");
            String content = "serverStorageScopeId=" + id + "\nserverStorageScopeName=" + names[i] + "\n";
            Files.writeString(configFile, content, StandardCharsets.UTF_8);
            byte[] originalBytes = Files.readAllBytes(configFile);

            String scope = ServerStorageScopeIdentity.loadOrCreateScope(configFile);

            assertEquals(names[i], scope);
            assertArrayEquals(originalBytes, Files.readAllBytes(configFile));
        }
    }

    @Test
    void lowercasingUtf8ExpansionFallsBackToIdWithoutOverwritingFile() throws IOException
    {
        Path configFile = tempDir.resolve("expansion.properties");
        String id = "11111111-2222-3333-4444-555555555555";
        // 64 chars of U+0130 = 128 UTF-8 bytes (valid raw), but toLowerCase(ROOT) yields 64 * "i\u0307" = 192 UTF-8 bytes.
        String expandsOnLower = "\u0130".repeat(64);
        String content = "serverStorageScopeId=" + id + "\nserverStorageScopeName=" + expandsOnLower + "\n";
        Files.writeString(configFile, content, StandardCharsets.UTF_8);
        byte[] originalBytes = Files.readAllBytes(configFile);

        String scope = ServerStorageScopeIdentity.loadOrCreateScope(configFile);

        assertEquals(id, scope);
        assertArrayEquals(originalBytes, Files.readAllBytes(configFile));
    }

    @Test
    void invalidScopeIdIsRegeneratedAndPersisted() throws IOException
    {
        Path configFile = tempDir.resolve("invalid-id.properties");
        String invalidId = "x".repeat(ServerScopePacket.MAX_SCOPE_CHARS + 1);
        Files.writeString(configFile, "serverStorageScopeId=" + invalidId + "\nserverStorageScopeName=\n", StandardCharsets.UTF_8);

        String scope = ServerStorageScopeIdentity.loadOrCreateScope(configFile);

        UUID parsed = UUID.fromString(scope);
        assertEquals(parsed.toString(), scope);
        Properties props = loadProperties(configFile);
        assertEquals(scope, props.getProperty("serverStorageScopeId").toLowerCase());
    }

    @Test
    void missingScopeNameIsAddedAndPersistedWithoutChangingExistingId() throws IOException
    {
        Path configFile = tempDir.resolve("missing-name.properties");
        String id = "11111111-2222-3333-4444-555555555555";
        Files.writeString(configFile, "serverStorageScopeId=" + id + "\n", StandardCharsets.UTF_8);

        String scope = ServerStorageScopeIdentity.loadOrCreateScope(configFile);

        assertEquals(id, scope);
        Properties props = loadProperties(configFile);
        assertEquals(id, props.getProperty("serverStorageScopeId"));
        assertEquals("", props.getProperty("serverStorageScopeName"));
    }

    @Test
    void unicodeWhitespaceScopeIsRejected() throws IOException
    {
        String id = "11111111-2222-3333-4444-555555555555";

        Path blankNameFile = tempDir.resolve("unicode-ws-name.properties");
        String blankNameContent = "serverStorageScopeId=" + id + "\nserverStorageScopeName=\u2003\n";
        Files.writeString(blankNameFile, blankNameContent, StandardCharsets.UTF_8);
        byte[] originalBytes = Files.readAllBytes(blankNameFile);
        assertEquals(id, ServerStorageScopeIdentity.loadOrCreateScope(blankNameFile));
        assertArrayEquals(originalBytes, Files.readAllBytes(blankNameFile));

        Path blankIdFile = tempDir.resolve("unicode-ws-id.properties");
        Files.writeString(blankIdFile, "serverStorageScopeId=\u2003\nserverStorageScopeName=\n", StandardCharsets.UTF_8);
        String regenerated = ServerStorageScopeIdentity.loadOrCreateScope(blankIdFile);
        UUID parsed = UUID.fromString(regenerated);
        assertEquals(parsed.toString(), regenerated);
    }

    @Test
    void iso88591FallbackReadsLegacyLatin1ScopeNameWithoutOverwritingFile() throws IOException
    {
        Path configFile = tempDir.resolve("latin1.properties");
        String id = "11111111-2222-3333-4444-555555555555";
        String content = "serverStorageScopeId=" + id + "\nserverStorageScopeName=caf\u00e9\n";
        Files.writeString(configFile, content, StandardCharsets.ISO_8859_1);
        byte[] originalBytes = Files.readAllBytes(configFile);

        String scope = ServerStorageScopeIdentity.loadOrCreateScope(configFile);

        assertEquals("caf\u00e9", scope);
        assertArrayEquals(originalBytes, Files.readAllBytes(configFile));
    }

    @Test
    void malformedUnicodeEscapeReturnsFallbackUuidWithoutOverwritingFile() throws IOException
    {
        Path configFile = tempDir.resolve("forgematica-server.properties");
        String badContent = "serverStorageScopeId=\\uZZZZ\nserverStorageScopeName=bad\n";
        Files.writeString(configFile, badContent, StandardCharsets.UTF_8);
        byte[] originalBytes = Files.readAllBytes(configFile);

        String scope = ServerStorageScopeIdentity.loadOrCreateScope(configFile);

        UUID parsed = UUID.fromString(scope);
        assertEquals(parsed.toString(), scope);
        assertArrayEquals(originalBytes, Files.readAllBytes(configFile));
    }

    @Test
    void unreadableDirectoryAsFileReturnsFallbackUuidWithoutCrashing() throws IOException
    {
        Path dirAsFile = tempDir.resolve("forgematica-server.properties");
        Files.createDirectory(dirAsFile);

        String scope = ServerStorageScopeIdentity.loadOrCreateScope(dirAsFile);

        UUID parsed = UUID.fromString(scope);
        assertEquals(parsed.toString(), scope);
        assertTrue(Files.isDirectory(dirAsFile));
    }

    private static Properties loadProperties(Path path) throws IOException
    {
        Properties props = new Properties();
        try (Reader in = Files.newBufferedReader(path, StandardCharsets.UTF_8))
        {
            props.load(in);
        }
        return props;
    }
}
