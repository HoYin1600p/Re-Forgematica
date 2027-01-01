package fi.dy.masa.litematica.util;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AtomicFileWriterTest
{
    @TempDir
    Path tempDir;

    @Test
    void writeNewOnlyCreatesNewFileAndLeavesNoTempFiles() throws IOException
    {
        Path target = this.tempDir.resolve("nested").resolve("a");
        byte[] expected = "schematic-payload".getBytes(StandardCharsets.UTF_8);

        boolean created = AtomicFileWriter.writeNewOnly(target, out -> out.write(expected));

        assertTrue(created);
        assertArrayEquals(expected, Files.readAllBytes(target));
        assertNoTempFiles(target.getParent());
    }

    @Test
    void writeNewOnlyThrowsWhenFileExistsAndPreservesContents() throws IOException
    {
        Path target = this.tempDir.resolve("existing.litematic");
        byte[] original = "original-bytes".getBytes(StandardCharsets.UTF_8);
        Files.write(target, original);

        assertThrows(FileAlreadyExistsException.class, () ->
                AtomicFileWriter.writeNewOnly(target, out -> out.write("replacement".getBytes(StandardCharsets.UTF_8))));

        assertArrayEquals(original, Files.readAllBytes(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeNewOnlyThrowsWhenDirectoryExistsAtTarget() throws IOException
    {
        Path targetDir = this.tempDir.resolve("existing_dir");
        Files.createDirectory(targetDir);

        assertThrows(FileAlreadyExistsException.class, () ->
                AtomicFileWriter.writeNewOnly(targetDir, out -> out.write(new byte[] { 1, 2, 3 })));

        assertTrue(Files.isDirectory(targetDir));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeNewOnlyCleansUpTempFileOnWriteException() throws IOException
    {
        Path target = this.tempDir.resolve("failed.litematic");

        assertThrows(IOException.class, () ->
                AtomicFileWriter.writeNewOnly(target, out ->
                {
                    out.write("partial".getBytes(StandardCharsets.UTF_8));
                    throw new IOException("simulated write failure");
                }));

        assertTrue(Files.notExists(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeNewOnlyRejectsEmptyOutputAndCleansUpTempFile() throws IOException
    {
        Path target = this.tempDir.resolve("empty.litematic");

        assertThrows(IOException.class, () -> AtomicFileWriter.writeNewOnly(target, out -> {}));

        assertTrue(Files.notExists(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeNewOnlyFallsBackToCreateNewCopyOnFileSystemException() throws IOException
    {
        Path target = this.tempDir.resolve("fallback_fs.litematic");
        byte[] expected = "fallback-filesystem-payload".getBytes(StandardCharsets.UTF_8);

        boolean created = AtomicFileWriter.writeNewOnly(
                target,
                out -> out.write(expected),
                (link, existing) -> { throw new FileSystemException(link.toString(), existing.toString(), "Operation not permitted"); },
                Files::newInputStream);

        assertTrue(created);
        assertArrayEquals(expected, Files.readAllBytes(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeNewOnlyFallsBackToCreateNewCopyOnUnsupportedOperationException() throws IOException
    {
        Path target = this.tempDir.resolve("fallback_unsupported.litematic");
        byte[] expected = "fallback-unsupported-payload".getBytes(StandardCharsets.UTF_8);

        boolean created = AtomicFileWriter.writeNewOnly(
                target,
                out -> out.write(expected),
                (link, existing) -> { throw new UnsupportedOperationException("no hard links"); },
                Files::newInputStream);

        assertTrue(created);
        assertArrayEquals(expected, Files.readAllBytes(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeNewOnlyPropagatesFileAlreadyExistsFromLinkCreatorWithoutOverwriting() throws IOException
    {
        Path target = this.tempDir.resolve("race_link.litematic");
        byte[] racingContent = "concurrent-writer".getBytes(StandardCharsets.UTF_8);

        assertThrows(FileAlreadyExistsException.class, () ->
                AtomicFileWriter.writeNewOnly(
                        target,
                        out -> out.write("our-payload".getBytes(StandardCharsets.UTF_8)),
                        (link, existing) ->
                        {
                            Files.write(link, racingContent);
                            throw new FileAlreadyExistsException(link.toString());
                        },
                        Files::newInputStream));

        assertArrayEquals(racingContent, Files.readAllBytes(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeNewOnlyFallbackInputOpenFailureDoesNotDeleteConcurrentDestination() throws IOException
    {
        Path target = this.tempDir.resolve("concurrent_input_fail.litematic");
        byte[] racingContent = "must-survive".getBytes(StandardCharsets.UTF_8);

        assertThrows(IOException.class, () ->
                AtomicFileWriter.writeNewOnly(
                        target,
                        out -> out.write("our-payload".getBytes(StandardCharsets.UTF_8)),
                        (link, existing) ->
                        {
                            Files.write(link, racingContent);
                            throw new FileSystemException(link.toString(), existing.toString(), "unsupported");
                        },
                        source -> { throw new IOException("temp input open failed"); }));

        assertArrayEquals(racingContent, Files.readAllBytes(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeNewOnlyFallbackOutputOpenFailureDoesNotDeleteConcurrentDestination() throws IOException
    {
        Path target = this.tempDir.resolve("concurrent_output_fail.litematic");
        byte[] racingContent = "must-also-survive".getBytes(StandardCharsets.UTF_8);

        assertThrows(FileAlreadyExistsException.class, () ->
                AtomicFileWriter.writeNewOnly(
                        target,
                        out -> out.write("our-payload".getBytes(StandardCharsets.UTF_8)),
                        (link, existing) ->
                        {
                            Files.write(link, racingContent);
                            throw new FileSystemException(link.toString(), existing.toString(), "unsupported");
                        },
                        new AtomicFileWriter.StreamOpener()
                        {
                            @Override
                            public InputStream openInput(Path source) throws IOException
                            {
                                return Files.newInputStream(source);
                            }

                            @Override
                            public OutputStream openCreateNewOutput(Path destination) throws IOException
                            {
                                return Files.newOutputStream(destination, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                            }
                        }));

        assertArrayEquals(racingContent, Files.readAllBytes(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeNewOnlyFallbackCleansUpPartialDestinationAfterCreation() throws IOException
    {
        Path target = this.tempDir.resolve("partial_fallback.litematic");

        assertThrows(IOException.class, () ->
                AtomicFileWriter.writeNewOnly(
                        target,
                        out -> out.write("our-payload".getBytes(StandardCharsets.UTF_8)),
                        (link, existing) -> { throw new UnsupportedOperationException("no hard links"); },
                        new AtomicFileWriter.StreamOpener()
                        {
                            @Override
                            public InputStream openInput(Path source) throws IOException
                            {
                                return Files.newInputStream(source);
                            }

                            @Override
                            public OutputStream openCreateNewOutput(Path destination) throws IOException
                            {
                                OutputStream real = Files.newOutputStream(destination, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                                return new FilterOutputStream(real)
                                {
                                    @Override
                                    public void write(byte[] b, int off, int len) throws IOException
                                    {
                                        throw new IOException("simulated mid-copy failure");
                                    }
                                };
                            }
                        }));

        assertTrue(Files.notExists(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeNewOnlyFallbackCleansUpPartialDestinationOnRuntimeException() throws IOException
    {
        Path target = this.tempDir.resolve("partial_fallback_runtime.litematic");

        assertThrows(IllegalStateException.class, () ->
                AtomicFileWriter.writeNewOnly(
                        target,
                        out -> out.write("our-payload".getBytes(StandardCharsets.UTF_8)),
                        (link, existing) -> { throw new UnsupportedOperationException("no hard links"); },
                        new AtomicFileWriter.StreamOpener()
                        {
                            @Override
                            public InputStream openInput(Path source) throws IOException
                            {
                                return Files.newInputStream(source);
                            }

                            @Override
                            public OutputStream openCreateNewOutput(Path destination) throws IOException
                            {
                                OutputStream real = Files.newOutputStream(destination, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                                return new FilterOutputStream(real)
                                {
                                    @Override
                                    public void write(byte[] b, int off, int len)
                                    {
                                        throw new IllegalStateException("simulated runtime failure");
                                    }
                                };
                            }
                        }));

        assertTrue(Files.notExists(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeLongFileNameSucceedsInBothModes() throws IOException
    {
        String longName = "s".repeat(205) + ".litematic";
        Path target = this.tempDir.resolve(longName);
        byte[] first = "first-long-payload".getBytes(StandardCharsets.UTF_8);
        byte[] second = "second-long-payload".getBytes(StandardCharsets.UTF_8);

        assertTrue(AtomicFileWriter.writeNewOnly(target, out -> out.write(first)));
        assertArrayEquals(first, Files.readAllBytes(target));

        AtomicFileWriter.writeReplacing(target, out -> out.write(second));
        assertArrayEquals(second, Files.readAllBytes(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeReplacingCreatesNewFile() throws IOException
    {
        Path target = this.tempDir.resolve("created").resolve("sample.nbt");
        byte[] expected = "new-content".getBytes(StandardCharsets.UTF_8);

        AtomicFileWriter.writeReplacing(target, out -> out.write(expected));

        assertArrayEquals(expected, Files.readAllBytes(target));
        assertNoTempFiles(target.getParent());
    }

    @Test
    void writeReplacingOverwritesExistingFile() throws IOException
    {
        Path target = this.tempDir.resolve("replace.litematic");
        Files.write(target, "old-content".getBytes(StandardCharsets.UTF_8));
        byte[] updated = "updated-content-payload".getBytes(StandardCharsets.UTF_8);

        AtomicFileWriter.writeReplacing(target, out -> out.write(updated));

        assertArrayEquals(updated, Files.readAllBytes(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeReplacingPreservesExistingFileOnMidStreamException() throws IOException
    {
        Path target = this.tempDir.resolve("safe.litematic");
        byte[] original = "precious-schematic-data".getBytes(StandardCharsets.UTF_8);
        Files.write(target, original);

        assertThrows(IOException.class, () ->
                AtomicFileWriter.writeReplacing(target, out ->
                {
                    out.write("corrupt-partial".getBytes(StandardCharsets.UTF_8));
                    throw new IOException("disk full");
                }));

        assertArrayEquals(original, Files.readAllBytes(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeReplacingPreservesExistingFileOnEmptyOutput() throws IOException
    {
        Path target = this.tempDir.resolve("keep.litematic");
        byte[] original = "untouched".getBytes(StandardCharsets.UTF_8);
        Files.write(target, original);

        assertThrows(IOException.class, () -> AtomicFileWriter.writeReplacing(target, out -> {}));

        assertArrayEquals(original, Files.readAllBytes(target));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeReplacingRefusesToReplaceDirectory() throws IOException
    {
        Path targetDir = this.tempDir.resolve("dir_target");
        Files.createDirectory(targetDir);

        assertThrows(IOException.class, () ->
                AtomicFileWriter.writeReplacing(targetDir, out -> out.write(new byte[] { 42 })));

        assertTrue(Files.isDirectory(targetDir));
        assertNoTempFiles(this.tempDir);
    }

    @Test
    void writeReplacingRefusesToReplaceSymlink() throws IOException
    {
        Path realTarget = this.tempDir.resolve("real.litematic");
        byte[] original = "real-contents".getBytes(StandardCharsets.UTF_8);
        Files.write(realTarget, original);

        Path symlink = this.tempDir.resolve("link.litematic");

        try
        {
            Files.createSymbolicLink(symlink, realTarget);
        }
        catch (UnsupportedOperationException | IOException | SecurityException e)
        {
            Assumptions.assumeTrue(false, "Symlink creation unavailable on this OS/account: " + e.getMessage());
        }

        assertThrows(IOException.class, () ->
                AtomicFileWriter.writeReplacing(symlink, out -> out.write("overwritten".getBytes(StandardCharsets.UTF_8))));

        assertTrue(Files.isSymbolicLink(symlink));
        assertArrayEquals(original, Files.readAllBytes(realTarget));
        assertNoTempFiles(this.tempDir);
    }

    private static void assertNoTempFiles(Path dir) throws IOException
    {
        try (Stream<Path> entries = Files.list(dir))
        {
            List<Path> tempFiles = entries
                    .filter(path -> path.getFileName().toString().endsWith(".tmp"))
                    .toList();
            assertEquals(List.of(), tempFiles, "Expected no leftover .tmp files in " + dir);
        }
    }
}
