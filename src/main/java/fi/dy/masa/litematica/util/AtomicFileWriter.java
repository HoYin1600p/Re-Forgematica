package fi.dy.masa.litematica.util;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermission;
import java.security.SecureRandom;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

public final class AtomicFileWriter
{
    private static final int MAX_TEMP_PREFIX_BYTES = 64;
    private static final int MAX_TEMP_CREATE_ATTEMPTS = 64;
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final AtomicLong TEMP_COUNTER = new AtomicLong();

    private static final LinkCreator DEFAULT_LINK_CREATOR = Files::createLink;
    private static final StreamOpener DEFAULT_STREAM_OPENER = new StreamOpener()
    {
        @Override
        public InputStream openInput(Path source) throws IOException
        {
            return Files.newInputStream(source);
        }
    };

    @FunctionalInterface
    public interface ThrowingOutputStreamConsumer
    {
        void accept(OutputStream out) throws IOException;
    }

    @FunctionalInterface
    interface LinkCreator
    {
        void createLink(Path link, Path existing) throws IOException;
    }

    interface StreamOpener
    {
        InputStream openInput(Path source) throws IOException;

        default OutputStream openCreateNewOutput(Path target) throws IOException
        {
            return Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        }
    }

    private AtomicFileWriter()
    {
    }

    public static boolean writeNewOnly(Path target, ThrowingOutputStreamConsumer writer) throws IOException
    {
        return writeNewOnly(target, writer, DEFAULT_LINK_CREATOR, DEFAULT_STREAM_OPENER);
    }

    static boolean writeNewOnly(
            Path target,
            ThrowingOutputStreamConsumer writer,
            LinkCreator linkCreator,
            StreamOpener streamOpener) throws IOException
    {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(writer, "writer");
        Objects.requireNonNull(linkCreator, "linkCreator");
        Objects.requireNonNull(streamOpener, "streamOpener");

        Path normalized = target.toAbsolutePath().normalize();
        Path parent = normalized.getParent();

        if (parent == null)
        {
            throw new IOException("Target path has no parent directory: " + target);
        }

        Files.createDirectories(parent);

        if (Files.exists(normalized, LinkOption.NOFOLLOW_LINKS))
        {
            throw new FileAlreadyExistsException(normalized.toString());
        }

        Path tempFile = null;

        try
        {
            tempFile = createAndWriteSiblingTempFile(parent, normalized, writer);

            try
            {
                linkCreator.createLink(normalized, tempFile);
            }
            catch (FileAlreadyExistsException e)
            {
                throw e;
            }
            catch (UnsupportedOperationException | IOException e)
            {
                // Fall back to CREATE_NEW copy on filesystems/shares where hard-linking is unsupported or rejected.
                copyNewOnlyFallback(tempFile, normalized, streamOpener);
            }

            return true;
        }
        finally
        {
            if (tempFile != null)
            {
                deleteQuietly(tempFile);
            }
        }
    }

    private static void copyNewOnlyFallback(Path tempFile, Path normalized, StreamOpener streamOpener) throws IOException
    {
        try (InputStream in = streamOpener.openInput(tempFile))
        {
            boolean destinationCreated = false;
            boolean ok = false;

            try
            {
                try (OutputStream out = streamOpener.openCreateNewOutput(normalized))
                {
                    destinationCreated = true;
                    in.transferTo(out);
                }

                ok = true;
            }
            finally
            {
                // Only remove the destination if we created it in this call and did not complete cleanly.
                if (destinationCreated && ok == false)
                {
                    deleteQuietly(normalized);
                }
            }
        }
    }

    public static void writeReplacing(Path target, ThrowingOutputStreamConsumer writer) throws IOException
    {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(writer, "writer");

        Path normalized = target.toAbsolutePath().normalize();

        if (Files.exists(normalized, LinkOption.NOFOLLOW_LINKS) &&
            Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS) == false)
        {
            throw new IOException("Target exists and is not a regular file: " + target);
        }

        Path parent = normalized.getParent();

        if (parent == null)
        {
            throw new IOException("Target path has no parent directory: " + target);
        }

        Files.createDirectories(parent);

        Set<PosixFilePermission> existingPermissions = readPosixPermissionsIfSupported(normalized);
        Path tempFile = null;

        try
        {
            tempFile = createAndWriteSiblingTempFile(parent, normalized, writer);

            if (Files.exists(normalized, LinkOption.NOFOLLOW_LINKS) &&
                Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS) == false)
            {
                throw new IOException("Target exists and is not a regular file: " + target);
            }

            if (existingPermissions != null)
            {
                applyPosixPermissionsIfSupported(tempFile, existingPermissions);
            }

            try
            {
                Files.move(tempFile, normalized, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            catch (AtomicMoveNotSupportedException e)
            {
                // Fall back to a non-atomic replace when the filesystem does not support atomic move.
                Files.move(tempFile, normalized, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        finally
        {
            if (tempFile != null)
            {
                deleteQuietly(tempFile);
            }
        }
    }

    private static Path createAndWriteSiblingTempFile(
            Path parent,
            Path target,
            ThrowingOutputStreamConsumer writer) throws IOException
    {
        String prefix = truncateUtf8Prefix(target.getFileName().toString(), MAX_TEMP_PREFIX_BYTES);

        for (int attempt = 0; attempt < MAX_TEMP_CREATE_ATTEMPTS; ++attempt)
        {
            long id = TEMP_COUNTER.incrementAndGet();
            long nonce = RANDOM.nextLong();
            String tempName = prefix + "." + Long.toUnsignedString(id, 36) + "-" + Long.toHexString(nonce) + ".tmp";
            Path candidate = parent.resolve(tempName);

            OutputStream out;

            try
            {
                // Use CREATE_NEW so the process default POSIX umask applies instead of Files.createTempFile's 0600.
                out = Files.newOutputStream(candidate, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            }
            catch (FileAlreadyExistsException e)
            {
                continue;
            }

            boolean ok = false;

            try
            {
                try (OutputStream managedOut = out)
                {
                    writer.accept(managedOut);
                }

                if (Files.size(candidate) <= 0L)
                {
                    throw new IOException("Refusing to publish empty file: " + target);
                }

                ok = true;
                return candidate;
            }
            finally
            {
                if (ok == false)
                {
                    deleteQuietly(candidate);
                }
            }
        }

        throw new IOException("Failed to create unique sibling temp file for: " + target);
    }

    private static String truncateUtf8Prefix(String fileName, int maxBytes)
    {
        StringBuilder sb = new StringBuilder();
        int bytes = 0;

        for (int i = 0; i < fileName.length(); )
        {
            int cp = fileName.codePointAt(i);
            int cpBytes = cp <= 0x7F ? 1 : (cp <= 0x7FF ? 2 : (cp <= 0xFFFF ? 3 : 4));

            if (bytes + cpBytes > maxBytes)
            {
                break;
            }

            sb.appendCodePoint(cp);
            bytes += cpBytes;
            i += Character.charCount(cp);
        }

        return sb.isEmpty() ? "file" : sb.toString();
    }

    private static Set<PosixFilePermission> readPosixPermissionsIfSupported(Path path)
    {
        if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) == false)
        {
            return null;
        }

        try
        {
            return Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS);
        }
        catch (UnsupportedOperationException | IOException | SecurityException ignored)
        {
            return null;
        }
    }

    private static boolean applyPosixPermissionsIfSupported(Path path, Set<PosixFilePermission> permissions)
    {
        try
        {
            Files.setPosixFilePermissions(path, permissions);
            return true;
        }
        catch (UnsupportedOperationException | IOException | SecurityException ignored)
        {
            return false;
        }
    }

    private static boolean deleteQuietly(Path path)
    {
        try
        {
            return Files.deleteIfExists(path);
        }
        catch (IOException ignored)
        {
            return false;
        }
    }
}
