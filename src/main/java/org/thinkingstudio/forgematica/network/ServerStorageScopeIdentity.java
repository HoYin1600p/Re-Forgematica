package org.thinkingstudio.forgematica.network;

import fi.dy.masa.litematica.Reference;
import net.minecraftforge.fml.loading.FMLPaths;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;

public class ServerStorageScopeIdentity
{
    private static final Logger LOGGER = LogManager.getLogger(Reference.MOD_ID);
    private static final String CONFIG_FILE = Reference.MOD_ID + "-server.properties";
    private static final String KEY_SCOPE_ID = "serverStorageScopeId";
    private static final String KEY_SCOPE_NAME = "serverStorageScopeName";

    private static String scope;

    public static synchronized String getScope()
    {
        if (scope == null)
        {
            scope = loadOrCreateScope(FMLPaths.CONFIGDIR.get().resolve(CONFIG_FILE));
        }

        return scope;
    }

    static synchronized void resetForTesting()
    {
        scope = null;
    }

    static String loadOrCreateScope(Path path)
    {
        Properties properties = new Properties();
        boolean dirty = false;

        if (Files.exists(path))
        {
            try
            {
                loadProperties(path, properties);
            }
            catch (IOException | IllegalArgumentException e)
            {
                LOGGER.error("Failed to read server storage scope config from {}; using session fallback UUID without overwriting the file", path, e);
                return UUID.randomUUID().toString().toLowerCase(Locale.ROOT);
            }
        }

        String configuredName = properties.getProperty(KEY_SCOPE_NAME, "").strip();
        String configuredId = properties.getProperty(KEY_SCOPE_ID, "").strip();
        String normalizedId = configuredId.toLowerCase(Locale.ROOT);

        if (configuredId.isBlank()
                || !ServerScopePacket.isValidScopeLength(configuredId)
                || !ServerScopePacket.isValidScopeLength(normalizedId))
        {
            if (!configuredId.isBlank())
            {
                LOGGER.warn("Invalid {} in {} (length={}, utf8Bytes={}); generating a new UUID",
                        KEY_SCOPE_ID, path, configuredId.length(),
                        configuredId.getBytes(StandardCharsets.UTF_8).length);
            }

            configuredId = UUID.randomUUID().toString();
            normalizedId = configuredId.toLowerCase(Locale.ROOT);
            properties.setProperty(KEY_SCOPE_ID, configuredId);
            dirty = true;
        }

        if (!properties.containsKey(KEY_SCOPE_NAME))
        {
            properties.setProperty(KEY_SCOPE_NAME, "");
            dirty = true;
        }

        String value = configuredId;

        if (!configuredName.isBlank())
        {
            if (!ServerScopePacket.isValidScopeLength(configuredName))
            {
                LOGGER.warn("Ignoring {} in {} because it exceeds {} chars or {} UTF-8 bytes; falling back to {}",
                        KEY_SCOPE_NAME, path,
                        ServerScopePacket.MAX_SCOPE_CHARS, ServerScopePacket.MAX_SCOPE_UTF8_BYTES,
                        KEY_SCOPE_ID);
            }
            else
            {
                value = configuredName;
            }
        }

        if (dirty)
        {
            save(path, properties);
        }

        String normalized = value.toLowerCase(Locale.ROOT);

        if (!ServerScopePacket.isValidScopeLength(normalized))
        {
            LOGGER.warn("Lowercased {} in {} exceeds {} chars or {} UTF-8 bytes; falling back to {}",
                    KEY_SCOPE_NAME, path,
                    ServerScopePacket.MAX_SCOPE_CHARS, ServerScopePacket.MAX_SCOPE_UTF8_BYTES,
                    KEY_SCOPE_ID);
            return normalizedId;
        }

        return normalized;
    }

    private static void loadProperties(Path path, Properties properties) throws IOException
    {
        try (Reader in = Files.newBufferedReader(path, StandardCharsets.UTF_8))
        {
            properties.load(in);
        }
        catch (MalformedInputException e)
        {
            LOGGER.warn("Config {} is not valid UTF-8; retrying read as ISO-8859-1", path, e);
            properties.clear();
            try (Reader in = Files.newBufferedReader(path, StandardCharsets.ISO_8859_1))
            {
                properties.load(in);
            }
        }
    }

    private static void save(Path path, Properties properties)
    {
        Path tempFile = null;
        boolean moved = false;

        try
        {
            Path parent = path.toAbsolutePath().getParent();

            if (parent != null)
            {
                Files.createDirectories(parent);
                tempFile = Files.createTempFile(parent, CONFIG_FILE + ".", ".tmp");
            }
            else
            {
                tempFile = Files.createTempFile(CONFIG_FILE + ".", ".tmp");
            }

            try (Writer out = Files.newBufferedWriter(tempFile, StandardCharsets.UTF_8))
            {
                properties.store(out, "Re-Forgematica server storage scope identity. Set serverStorageScopeName to a stable alias if desired.");
            }

            try
            {
                Files.move(tempFile, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            catch (AtomicMoveNotSupportedException e)
            {
                LOGGER.debug("Atomic move not supported for {}; falling back to standard replace", path, e);
                Files.move(tempFile, path, StandardCopyOption.REPLACE_EXISTING);
            }

            moved = true;
        }
        catch (IOException e)
        {
            LOGGER.error("Failed to write server storage scope config to {}", path, e);
        }
        finally
        {
            if (!moved && tempFile != null)
            {
                try
                {
                    Files.deleteIfExists(tempFile);
                }
                catch (IOException deleteEx)
                {
                    LOGGER.warn("Failed to delete temporary config file {}", tempFile, deleteEx);
                }
            }
        }
    }
}
