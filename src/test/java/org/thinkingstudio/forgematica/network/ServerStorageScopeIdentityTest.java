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
    private static final String SAMPLE_ID = "11111111-2222-3333-4444-555555555555";

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp()
    {
        ServerStorageScopeIdentity.resetForTesting();
    }

    private Path writeConfig(String fileName, String id, String name, java.nio.charset.Charset charset) throws IOException
    {
        Path configFile = tempDir.resolve(fileName);
        String content = "serverStorageScopeId=" + id + "\nserverStorageScopeName=" + name + "\n";
        Files.writeString(configFile, content, charset);
        return configFile;
    }

    private static void assertValidUuid(String scope)
    {
        assertEquals(UUID.fromString(scope).toString(), scope);
    }

    private void assertScopeResolvesWithoutRewrite(
            String fileName,
            String name,
            java.nio.charset.Charset charset,
            String expectedScope) throws IOException
    {
        Path configFile = writeConfig(fileName, SAMPLE_ID, name, charset);
        byte[] originalBytes = Files.readAllBytes(configFile);
        assertEquals(expectedScope, ServerStorageScopeIdentity.loadOrCreateScope(configFile));
        assertArrayEquals(originalBytes, Files.readAllBytes(configFile));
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
        assertScopeResolvesWithoutRewrite("forgematica-server.properties", "Vault_Main-01", StandardCharsets.UTF_8, "vault_main-01");
    }

    @Test
    void oversizeScopeNameCharsFallsBackToIdWithoutOverwritingFile() throws IOException
    {
        assertScopeResolvesWithoutRewrite("forgematica-server.properties",
                "a".repeat(ServerScopePacket.MAX_SCOPE_CHARS + 1), StandardCharsets.UTF_8, SAMPLE_ID);
    }

    @Test
    void oversizeScopeNameUtf8BytesFallsBackToIdWithoutOverwritingFile() throws IOException
    {
        // 65 chars of U+00E9 = 130 UTF-8 bytes (> 128), even though char length <= 128.
        assertScopeResolvesWithoutRewrite("forgematica-server.properties",
                "\u00e9".repeat(65), StandardCharsets.UTF_8, SAMPLE_ID);
    }

    @Test
    void utf8NonAsciiScopeNamesRoundTripCleanly() throws IOException
    {
        String[] names = {"caf\u00e9", "\u6771\u4eac"};
        for (int i = 0; i < names.length; i++)
        {
            assertScopeResolvesWithoutRewrite("utf8-" + i + ".properties", names[i], StandardCharsets.UTF_8, names[i]);
        }
    }

    @Test
    void lowercasingUtf8ExpansionFallsBackToIdWithoutOverwritingFile() throws IOException
    {
        // 64 chars of U+0130 = 128 UTF-8 bytes (valid raw), but toLowerCase(ROOT) yields 64 * "i\u0307" = 192 UTF-8 bytes.
        assertScopeResolvesWithoutRewrite("expansion.properties",
                "\u0130".repeat(64), StandardCharsets.UTF_8, SAMPLE_ID);
    }

    @Test
    void invalidScopeIdIsRegeneratedAndPersisted() throws IOException
    {
        Path configFile = writeConfig("invalid-id.properties",
                "x".repeat(ServerScopePacket.MAX_SCOPE_CHARS + 1), "", StandardCharsets.UTF_8);

        String scope = ServerStorageScopeIdentity.loadOrCreateScope(configFile);

        assertValidUuid(scope);
        Properties props = loadProperties(configFile);
        assertEquals(scope, props.getProperty("serverStorageScopeId").toLowerCase());
    }

    @Test
    void missingScopeNameIsAddedAndPersistedWithoutChangingExistingId() throws IOException
    {
        Path configFile = tempDir.resolve("missing-name.properties");
        Files.writeString(configFile, "serverStorageScopeId=" + SAMPLE_ID + "\n", StandardCharsets.UTF_8);

        String scope = ServerStorageScopeIdentity.loadOrCreateScope(configFile);

        assertEquals(SAMPLE_ID, scope);
        Properties props = loadProperties(configFile);
        assertEquals(SAMPLE_ID, props.getProperty("serverStorageScopeId"));
        assertEquals("", props.getProperty("serverStorageScopeName"));
    }

    @Test
    void unicodeWhitespaceScopeIsRejected() throws IOException
    {
        assertScopeResolvesWithoutRewrite("unicode-ws-name.properties", "\u2003", StandardCharsets.UTF_8, SAMPLE_ID);

        Path blankIdFile = writeConfig("unicode-ws-id.properties", "\u2003", "", StandardCharsets.UTF_8);
        assertValidUuid(ServerStorageScopeIdentity.loadOrCreateScope(blankIdFile));
    }

    @Test
    void iso88591FallbackReadsLegacyLatin1ScopeNameWithoutOverwritingFile() throws IOException
    {
        assertScopeResolvesWithoutRewrite("latin1.properties", "caf\u00e9", StandardCharsets.ISO_8859_1, "caf\u00e9");
    }

    @Test
    void malformedUnicodeEscapeReturnsFallbackUuidWithoutOverwritingFile() throws IOException
    {
        Path configFile = writeConfig("forgematica-server.properties", "\\uZZZZ", "bad", StandardCharsets.UTF_8);
        byte[] originalBytes = Files.readAllBytes(configFile);

        assertValidUuid(ServerStorageScopeIdentity.loadOrCreateScope(configFile));
        assertArrayEquals(originalBytes, Files.readAllBytes(configFile));
    }

    @Test
    void unreadableDirectoryAsFileReturnsFallbackUuidWithoutCrashing() throws IOException
    {
        Path dirAsFile = tempDir.resolve("forgematica-server.properties");
        Files.createDirectory(dirAsFile);

        assertValidUuid(ServerStorageScopeIdentity.loadOrCreateScope(dirAsFile));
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
