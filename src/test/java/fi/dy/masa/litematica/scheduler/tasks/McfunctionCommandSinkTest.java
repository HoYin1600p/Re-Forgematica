package fi.dy.masa.litematica.scheduler.tasks;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class McfunctionCommandSinkTest
{
    @TempDir
    Path tempDir;

    @Test
    void rotatesAtExactMaxCommandsPerFile() throws IOException
    {
        McfunctionCommandSink sink = new McfunctionCommandSink(tempDir, "export_test", 3);

        for (int i = 1; i <= 7; ++i)
        {
            assertTrue(sink.writeCommand("setblock " + i + " 64 0 minecraft:stone"));
        }

        assertTrue(sink.close());
        assertFalse(sink.isFailed());

        List<Path> files = sink.getCreatedFiles();
        assertEquals(3, files.size());

        List<String> lines1 = Files.readAllLines(files.get(0), StandardCharsets.UTF_8);
        List<String> lines2 = Files.readAllLines(files.get(1), StandardCharsets.UTF_8);
        List<String> lines3 = Files.readAllLines(files.get(2), StandardCharsets.UTF_8);

        assertEquals(3, lines1.size());
        assertEquals(3, lines2.size());
        assertEquals(1, lines3.size());
        assertEquals("setblock 1 64 0 minecraft:stone", lines1.get(0));
        assertEquals("setblock 4 64 0 minecraft:stone", lines2.get(0));
        assertEquals("setblock 7 64 0 minecraft:stone", lines3.get(0));
        assertEquals("export_test_001.mcfunction", files.get(0).getFileName().toString());
        assertEquals("export_test_002.mcfunction", files.get(1).getFileName().toString());
        assertEquals("export_test_003.mcfunction", files.get(2).getFileName().toString());

        String raw = Files.readString(files.get(0), StandardCharsets.UTF_8);
        assertFalse(raw.contains("\r\n"), "Expected LF line endings");
    }

    @Test
    void sameSecondCollisionCreatesDistinctFilesWithoutOverwriting() throws IOException
    {
        McfunctionCommandSink first = new McfunctionCommandSink(tempDir, "paste_commands_2027-01-01_12-00-00", 10);
        assertTrue(first.writeCommand("setblock 0 64 0 minecraft:glass"));
        assertTrue(first.close());

        McfunctionCommandSink second = new McfunctionCommandSink(tempDir, "paste_commands_2027-01-01_12-00-00", 10);
        assertTrue(second.writeCommand("setblock 1 64 0 minecraft:dirt"));
        assertTrue(second.close());

        Path firstFile = first.getCreatedFiles().get(0);
        Path secondFile = second.getCreatedFiles().get(0);

        assertNotEquals(firstFile, secondFile);
        assertEquals(List.of("setblock 0 64 0 minecraft:glass"), Files.readAllLines(firstFile, StandardCharsets.UTF_8));
        assertEquals(List.of("setblock 1 64 0 minecraft:dirt"), Files.readAllLines(secondFile, StandardCharsets.UTF_8));
    }

    @Test
    void formatSetblockCommandWithAndWithoutNbt()
    {
        assertEquals(
                "setblock 1 -64 2 minecraft:stone",
                McfunctionCommandSink.formatSetblockCommand("setblock", 1, -64, 2, "minecraft:stone", null)
        );
        assertEquals(
                "setblock 1 -64 2 minecraft:stone",
                McfunctionCommandSink.formatSetblockCommand("setblock", 1, -64, 2, "minecraft:stone", "")
        );
        assertEquals(
                "setblock 1 64 2 minecraft:chest[facing=north]{Items:[{Slot:0b,id:\"minecraft:apple\",Count:1b}]}",
                McfunctionCommandSink.formatSetblockCommand(
                        "setblock", 1, 64, 2, "minecraft:chest[facing=north]",
                        "{Items:[{Slot:0b,id:\"minecraft:apple\",Count:1b}]}")
        );
    }

    @Test
    void stickyFailureWhenOutputDirectoryIsAnExistingFile() throws IOException
    {
        Path fileAsDir = tempDir.resolve("not_a_directory");
        Files.writeString(fileAsDir, "existing", StandardCharsets.UTF_8);

        McfunctionCommandSink sink = new McfunctionCommandSink(fileAsDir, "export", 10);

        assertFalse(sink.writeCommand("setblock 0 0 0 minecraft:stone"));
        assertTrue(sink.isFailed());
        assertNotNull(sink.getFailureMessage());

        // Failure remains sticky across subsequent calls and close().
        assertFalse(sink.writeCommand("setblock 1 0 0 minecraft:stone"));
        assertFalse(sink.close());
    }

    @Test
    void stickyFailureWhenUnderlyingWriterIsClosed()
    {
        McfunctionCommandSink sink = new McfunctionCommandSink(tempDir, "closed_stream", 10)
        {
            @Override
            BufferedWriter openWriter(Path path) throws IOException
            {
                BufferedWriter w = Files.newBufferedWriter(path, StandardCharsets.UTF_8);
                w.close();
                return w;
            }
        };

        assertFalse(sink.writeCommand("setblock 0 0 0 minecraft:stone"));
        assertTrue(sink.isFailed());
        assertNotNull(sink.getFailureMessage());
        assertFalse(sink.writeCommand("setblock 1 0 0 minecraft:stone"));
        assertFalse(sink.close());
    }

    @Test
    void stickyFailureWhenCloseThrowsIOException()
    {
        McfunctionCommandSink sink = new McfunctionCommandSink(tempDir, "close_fail", 10)
        {
            @Override
            BufferedWriter openWriter(Path path)
            {
                return new BufferedWriter(new Writer()
                {
                    @Override
                    public void write(char[] cbuf, int off, int len)
                    {
                    }

                    @Override
                    public void flush()
                    {
                    }

                    @Override
                    public void close() throws IOException
                    {
                        throw new IOException("Disk full on close");
                    }
                });
            }
        };

        assertTrue(sink.writeCommand("setblock 0 0 0 minecraft:stone"));
        assertFalse(sink.close());
        assertTrue(sink.isFailed());
        assertNotNull(sink.getFailureMessage());
        assertFalse(sink.writeCommand("setblock 1 0 0 minecraft:stone"));
        assertFalse(sink.close());
    }

    @Test
    void validatesConstructorArguments()
    {
        assertThrows(IllegalArgumentException.class, () -> new McfunctionCommandSink(tempDir, "", 10));
        assertThrows(IllegalArgumentException.class, () -> new McfunctionCommandSink(tempDir, "ok", 0));
        assertThrows(NullPointerException.class, () -> new McfunctionCommandSink(null, "ok", 10));
    }

    @Test
    void rejectsCommandsWithRawNewlinesAndEntersStickyFailure()
    {
        String[] badCommands = {
                "setblock 0 64 0 minecraft:stone\nsay injected",
                "setblock 0 64 0 minecraft:stone\rsay injected",
                "setblock 0 64 0 minecraft:stone\r\nsay injected"
        };

        for (String bad : badCommands)
        {
            McfunctionCommandSink sink = new McfunctionCommandSink(tempDir, "newline_reject", 10);
            assertFalse(sink.writeCommand(bad));
            assertTrue(sink.isFailed());
            assertNotNull(sink.getFailureMessage());
            assertTrue(sink.getCreatedFiles().isEmpty());
            assertFalse(sink.writeCommand("setblock 1 64 0 minecraft:stone"));
            assertFalse(sink.close());
        }
    }

    @Test
    void stripsLeadingSlashesOnExportedCommands() throws IOException
    {
        McfunctionCommandSink sink = new McfunctionCommandSink(tempDir, "slash_strip", 10);

        assertTrue(sink.writeCommand("/setblock 0 64 0 minecraft:stone"));
        assertTrue(sink.writeCommand("///fill 0 64 0 1 64 1 minecraft:glass"));
        assertTrue(sink.writeCommand("summon minecraft:pig 0 64 0"));
        assertTrue(sink.close());

        List<String> lines = Files.readAllLines(sink.getCreatedFiles().get(0), StandardCharsets.UTF_8);
        assertEquals(List.of(
                "setblock 0 64 0 minecraft:stone",
                "fill 0 64 0 1 64 1 minecraft:glass",
                "summon minecraft:pig 0 64 0"
        ), lines);
    }

    @Test
    void sanitizeSingleLineTextReplacesAllNewlineVariants()
    {
        assertEquals("clean text", McfunctionCommandSink.sanitizeSingleLineText("clean text"));
        assertEquals("a b c d", McfunctionCommandSink.sanitizeSingleLineText("a\r\nb\nc\rd"));
    }

    @Test
    void reportsOutputDirAndWrittenCountersAccurately()
    {
        McfunctionCommandSink empty = new McfunctionCommandSink(tempDir, "empty_counters", 3);
        assertEquals(tempDir, empty.getOutputDir());
        assertEquals(0, empty.getFilesWritten());
        assertEquals(0L, empty.getCommandsWritten());
        assertTrue(empty.close());
        assertEquals(0, empty.getFilesWritten());
        assertEquals(0L, empty.getCommandsWritten());

        McfunctionCommandSink rotating = new McfunctionCommandSink(tempDir, "rotating_counters", 3);
        for (int i = 1; i <= 7; ++i)
        {
            assertTrue(rotating.writeCommand("setblock " + i + " 64 0 minecraft:stone"));
        }
        assertTrue(rotating.close());
        assertEquals(tempDir, rotating.getOutputDir());
        assertEquals(3, rotating.getFilesWritten());
        assertEquals(7L, rotating.getCommandsWritten());

        McfunctionCommandSink rejected = new McfunctionCommandSink(tempDir, "rejected_counters", 3);
        assertFalse(rejected.writeCommand("setblock 0 64 0 minecraft:stone\nsay nope"));
        assertEquals(0, rejected.getFilesWritten());
        assertEquals(0L, rejected.getCommandsWritten());
    }
}
