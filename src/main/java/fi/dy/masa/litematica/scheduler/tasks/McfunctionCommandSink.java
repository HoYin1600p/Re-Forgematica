package fi.dy.masa.litematica.scheduler.tasks;

import javax.annotation.Nullable;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Pure-Java rotating UTF-8 {@code .mcfunction} file sink with exclusive file creation
 * and sticky failure semantics.
 */
public class McfunctionCommandSink
{
    public static final int DEFAULT_MAX_COMMANDS_PER_FILE = 64000;
    private static final int MAX_COLLISION_ATTEMPTS = 10000;

    private final Path outputDir;
    private final String baseName;
    private final int maxCommandsPerFile;
    private final List<Path> createdFiles = new ArrayList<>();

    @Nullable private BufferedWriter writer;
    private int fileIndex = 1;
    private int commandCount;
    private long commandsWritten;
    private boolean failed;
    @Nullable private String failureMessage;

    public McfunctionCommandSink(Path outputDir, String baseName)
    {
        this(outputDir, baseName, DEFAULT_MAX_COMMANDS_PER_FILE);
    }

    public McfunctionCommandSink(Path outputDir, String baseName, int maxCommandsPerFile)
    {
        this.outputDir = Objects.requireNonNull(outputDir, "outputDir must not be null");

        if (baseName == null || baseName.isEmpty())
        {
            throw new IllegalArgumentException("baseName must not be null or empty");
        }

        if (maxCommandsPerFile < 1)
        {
            throw new IllegalArgumentException("maxCommandsPerFile must be >= 1, got " + maxCommandsPerFile);
        }

        this.baseName = baseName;
        this.maxCommandsPerFile = maxCommandsPerFile;
    }

    public boolean isFailed()
    {
        return this.failed;
    }

    @Nullable
    public String getFailureMessage()
    {
        return this.failureMessage;
    }

    public List<Path> getCreatedFiles()
    {
        return Collections.unmodifiableList(this.createdFiles);
    }

    public Path getOutputDir()
    {
        return this.outputDir;
    }

    public int getFilesWritten()
    {
        return this.createdFiles.size();
    }

    public long getCommandsWritten()
    {
        return this.commandsWritten;
    }

    public int getCommandCountInCurrentFile()
    {
        return this.commandCount;
    }

    public boolean writeCommand(String command)
    {
        if (this.failed)
        {
            return false;
        }

        if (command == null)
        {
            this.recordFailure("Attempted to write a null command");
            return false;
        }

        if (command.indexOf('\n') >= 0 || command.indexOf('\r') >= 0)
        {
            this.recordFailure("Command contains raw newline characters and cannot be written to .mcfunction");
            return false;
        }

        String normalized = stripLeadingSlashes(command);

        if (this.writer == null || this.commandCount >= this.maxCommandsPerFile)
        {
            if (this.openNextFile() == false)
            {
                return false;
            }
        }

        try
        {
            this.writer.write(normalized);
            this.writer.write('\n');
            ++this.commandCount;
            ++this.commandsWritten;
            return true;
        }
        catch (IOException e)
        {
            this.recordFailure("Failed to write command to .mcfunction file: " + e.getMessage());
            this.closeActiveWriterBestEffort();
            return false;
        }
    }

    public boolean close()
    {
        return this.closeActiveWriter();
    }

    public static String stripLeadingSlashes(String command)
    {
        int start = 0;
        int len = command.length();

        while (start < len && command.charAt(start) == '/')
        {
            ++start;
        }

        return start == 0 ? command : command.substring(start);
    }

    public static String sanitizeSingleLineText(String value)
    {
        if (value.indexOf('\r') < 0 && value.indexOf('\n') < 0)
        {
            return value;
        }

        return value.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ');
    }

    public static String formatSetblockCommand(String setBlockCmd, int x, int y, int z,
                                               String stateString, @Nullable String nbtSnbt)
    {
        String nbtSuffix = (nbtSnbt == null || nbtSnbt.isEmpty()) ? "" : nbtSnbt;
        return setBlockCmd + " " + x + " " + y + " " + z + " " + stateString + nbtSuffix;
    }

    BufferedWriter openWriter(Path path) throws IOException
    {
        return Files.newBufferedWriter(path, StandardCharsets.UTF_8,
                                       StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    private boolean openNextFile()
    {
        if (this.closeActiveWriter() == false)
        {
            return false;
        }

        try
        {
            Files.createDirectories(this.outputDir);
        }
        catch (IOException e)
        {
            this.recordFailure("Failed to create export directory '" + this.outputDir + "': " + e.getMessage());
            return false;
        }

        int suffix = this.fileIndex;
        int collisionAttempt = 0;

        while (true)
        {
            String fileName = collisionAttempt == 0
                    ? String.format(Locale.ROOT, "%s_%03d.mcfunction", this.baseName, suffix)
                    : String.format(Locale.ROOT, "%s_%03d_%d.mcfunction", this.baseName, suffix, collisionAttempt);
            Path candidate = this.outputDir.resolve(fileName);

            try
            {
                this.writer = this.openWriter(candidate);
                this.createdFiles.add(candidate);
                this.fileIndex = suffix + 1;
                this.commandCount = 0;
                return true;
            }
            catch (FileAlreadyExistsException e)
            {
                ++collisionAttempt;

                if (collisionAttempt > MAX_COLLISION_ATTEMPTS)
                {
                    this.recordFailure("Unable to allocate unique .mcfunction filename in '" + this.outputDir +
                                       "' for base '" + this.baseName + "'");
                    return false;
                }
            }
            catch (IOException e)
            {
                this.recordFailure("Failed to open .mcfunction file '" + candidate + "': " + e.getMessage());
                return false;
            }
        }
    }

    private boolean closeActiveWriter()
    {
        BufferedWriter current = this.writer;

        if (current == null)
        {
            return this.failed == false;
        }

        IOException primary = null;

        try
        {
            current.flush();
        }
        catch (IOException e)
        {
            primary = e;
        }
        finally
        {
            try
            {
                current.close();
            }
            catch (IOException e)
            {
                if (primary == null)
                {
                    primary = e;
                }
            }
            finally
            {
                this.writer = null;
            }
        }

        if (primary != null)
        {
            this.recordFailure("Failed to flush/close .mcfunction file: " + primary.getMessage());
            return false;
        }

        return this.failed == false;
    }

    private void closeActiveWriterBestEffort()
    {
        BufferedWriter current = this.writer;
        this.writer = null;

        if (current != null)
        {
            try
            {
                current.close();
            }
            catch (IOException ignored)
            {
                this.recordFailure("Failed to close exported mcfunction writer: " + ignored.getMessage());
            }
        }
    }

    private void recordFailure(String message)
    {
        if (this.failed == false)
        {
            this.failed = true;
            this.failureMessage = message;
        }
    }
}
