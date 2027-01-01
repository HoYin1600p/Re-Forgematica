package fi.dy.masa.litematica.scheduler.tasks;

import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.util.PasteNbtBehavior;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.util.InfoUtils;
import fi.dy.masa.malilib.util.LayerRange;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.command.argument.BlockArgumentParser;
import net.minecraft.entity.Entity;
import net.minecraft.entity.decoration.ItemFrameEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.WorldChunk;

import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.Locale;

public class TaskPasteSchematicSetblockToMcfunction extends TaskPasteSchematicPerChunkCommand
{
    protected final String fileNameBase;
    protected final int maxCommandsPerFile = McfunctionCommandSink.DEFAULT_MAX_COMMANDS_PER_FILE;
    protected final McfunctionCommandSink sink;
    private boolean exportFailed;
    private String exportFailureMessage;
    private boolean failureReported;

    public TaskPasteSchematicSetblockToMcfunction(Collection<SchematicPlacement> placements, LayerRange range, boolean changedBlocksOnly)
    {
        super(placements, range, changedBlocksOnly);

        String date = new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.ROOT).format(new Date(System.currentTimeMillis()));
        this.fileNameBase = "paste_commands_" + date;
        this.maxCommandsPerTick = this.maxCommandsPerFile;
        Path outputDir = DataManager.getCurrentConfigDirectory().toPath();
        this.sink = new McfunctionCommandSink(outputDir, this.fileNameBase, this.maxCommandsPerFile);
    }

    @Override
    protected boolean isSideEffectFreeExport()
    {
        return true;
    }

    @Override
    protected boolean hasExportFailed()
    {
        return this.exportFailed || this.sink.isFailed();
    }

    @Override
    protected void pasteBlock(BlockPos pos, WorldChunk schematicChunk, Chunk clientChunk, boolean ignoreLimit)
    {
        if (this.hasExportFailed())
        {
            this.handleSinkFailure();
            return;
        }

        BlockState stateSchematic = schematicChunk.getBlockState(pos);
        BlockState stateClient = clientChunk.getBlockState(pos);
        boolean hasBeNbt = this.hasRestorableBlockEntityNbt(pos, stateSchematic, schematicChunk);

        if (this.shouldSetBlock(stateSchematic, stateClient, hasBeNbt))
        {
            String stateString = BlockArgumentParser.stringifyBlockState(stateSchematic);
            String nbtSnbt = null;
            BlockEntity be = schematicChunk.getBlockEntity(pos);

            if (be != null && this.nbtBehavior != PasteNbtBehavior.NONE)
            {
                try
                {
                    NbtCompound nbt = be.createNbt().copy();
                    nbt.remove("id");
                    nbt.remove("x");
                    nbt.remove("y");
                    nbt.remove("z");

                    if (Configs.Generic.PASTE_IGNORE_INVENTORY.getBooleanValue())
                    {
                        nbt.remove("Items");
                    }

                    if (sanitizeNbtNewlines(nbt))
                    {
                        Litematica.logger.warn("Sanitized raw newline characters in BlockEntity NBT at ({}, {}, {}) during .mcfunction export",
                                               pos.getX(), pos.getY(), pos.getZ());
                    }

                    if (nbt.isEmpty() == false)
                    {
                        nbtSnbt = nbt.toString();
                    }
                }
                catch (Exception e)
                {
                    String msg = String.format(Locale.ROOT,
                                               "Failed to serialize BlockEntity NBT for %s at (%d, %d, %d): %s",
                                               stateString, pos.getX(), pos.getY(), pos.getZ(), e.getMessage());
                    Litematica.logger.error(msg, e);
                    this.recordExportFailure(msg);
                    return;
                }
            }

            String command = McfunctionCommandSink.formatSetblockCommand(
                    this.setBlockCommand, pos.getX(), pos.getY(), pos.getZ(), stateString, nbtSnbt);

            if (ignoreLimit)
            {
                this.sendCommand(command);
            }
            else
            {
                this.queuedCommands.offer(command);
            }

            ++this.sentSetblockCommands;
        }
    }

    @Override
    protected void sendCommandToServer(String command, ClientPlayerEntity player)
    {
        String normalized = command != null ? McfunctionCommandSink.stripLeadingSlashes(command) : null;

        if (this.sink.writeCommand(normalized) == false)
        {
            this.handleSinkFailure();
        }
    }

    @Override
    protected void summonEntity(Entity entity)
    {
        if (this.hasExportFailed())
        {
            this.handleSinkFailure();
            return;
        }

        try
        {
            super.summonEntity(entity);
        }
        catch (Exception e)
        {
            String msg = String.format(Locale.ROOT,
                                       "Failed to serialize entity %s at (%.2f, %.2f, %.2f): %s",
                                       entity.getType(), entity.getX(), entity.getY(), entity.getZ(), e.getMessage());
            Litematica.logger.error(msg, e);
            this.recordExportFailure(msg);
        }
    }

    @Override
    protected NbtCompound prepareEntityItemTagForCommand(ItemFrameEntity itemFrame, NbtCompound tag)
    {
        NbtCompound copy = tag.copy();

        if (sanitizeNbtNewlines(copy))
        {
            Litematica.logger.warn("Sanitized raw newline characters in ItemFrame item NBT at ({}, {}, {}) during .mcfunction export",
                                   itemFrame.getX(), itemFrame.getY(), itemFrame.getZ());
        }

        return copy;
    }

    @Override
    protected void sendCompletionMessage()
    {
        long commands = this.sink.getCommandsWritten();
        int files = this.sink.getFilesWritten();
        Path outputDir = this.sink.getOutputDir();

        if (commands == 0L || files == 0)
        {
            String msg = String.format(Locale.ROOT,
                                       "No commands were exported to .mcfunction (0 commands, 0 files) in %s",
                                       outputDir);
            InfoUtils.showGuiOrInGameMessage(MessageType.INFO, "%s", msg);
        }
        else
        {
            String msg = String.format(Locale.ROOT,
                                       "Exported %d command(s) into %d .mcfunction file(s) in %s",
                                       commands, files, outputDir);
            InfoUtils.showGuiOrInGameMessage(MessageType.INFO, "%s", msg);
        }
    }

    private static boolean sanitizeNbtNewlines(NbtCompound compound)
    {
        boolean changed = false;

        for (String key : new ArrayList<>(compound.getKeys()))
        {
            NbtElement element = compound.get(key);

            if (element instanceof NbtString nbtString)
            {
                String raw = nbtString.asString();
                String sanitized = McfunctionCommandSink.sanitizeSingleLineText(raw);

                if (sanitized.equals(raw) == false)
                {
                    element = NbtString.of(sanitized);
                    compound.put(key, element);
                    changed = true;
                }
            }
            else if (element instanceof NbtCompound childCompound)
            {
                changed |= sanitizeNbtNewlines(childCompound);
            }
            else if (element instanceof NbtList childList)
            {
                changed |= sanitizeNbtListNewlines(childList);
            }

            String sanitizedKey = McfunctionCommandSink.sanitizeSingleLineText(key);

            if (sanitizedKey.equals(key) == false && element != null)
            {
                compound.remove(key);
                String targetKey = sanitizedKey;

                if (compound.contains(targetKey))
                {
                    int suffix = 1;

                    while (compound.contains(sanitizedKey + "_" + suffix))
                    {
                        ++suffix;
                    }

                    targetKey = sanitizedKey + "_" + suffix;
                }

                compound.put(targetKey, element);
                changed = true;
            }
        }

        return changed;
    }

    private static boolean sanitizeNbtListNewlines(NbtList list)
    {
        boolean changed = false;

        for (int i = 0; i < list.size(); ++i)
        {
            NbtElement element = list.get(i);

            if (element instanceof NbtString nbtString)
            {
                String raw = nbtString.asString();
                String sanitized = McfunctionCommandSink.sanitizeSingleLineText(raw);

                if (sanitized.equals(raw) == false)
                {
                    list.set(i, NbtString.of(sanitized));
                    changed = true;
                }
            }
            else if (element instanceof NbtCompound childCompound)
            {
                changed |= sanitizeNbtNewlines(childCompound);
            }
            else if (element instanceof NbtList childList)
            {
                changed |= sanitizeNbtListNewlines(childList);
            }
        }

        return changed;
    }

    @Override
    public void stop()
    {
        if (this.sink.close() == false)
        {
            this.handleSinkFailure();
        }

        super.stop();
    }

    protected void recordExportFailure(String msg)
    {
        this.exportFailed = true;
        this.finished = false;
        this.phase = TaskPhase.FINISHED;
        this.queuedCommands.clear();

        if (this.failureReported == false)
        {
            this.failureReported = true;
            this.exportFailureMessage = msg;
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "%s", msg);
        }
    }

    protected void handleSinkFailure()
    {
        String msg = this.exportFailureMessage != null ? this.exportFailureMessage : this.sink.getFailureMessage();

        if (msg == null || msg.isEmpty())
        {
            msg = "Failed to write .mcfunction export file";
        }

        if (this.failureReported == false && this.exportFailed == false)
        {
            Litematica.logger.error("Failed to export commands to .mcfunction: {}", msg);
        }

        this.recordExportFailure(msg);
    }
}
