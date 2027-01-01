package fi.dy.masa.litematica.schematic;

import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.util.AtomicFileWriter;
import fi.dy.masa.litematica.util.FileType;
import fi.dy.masa.litematica.util.NbtUtils;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.util.Constants;
import fi.dy.masa.malilib.util.InfoUtils;
import fi.dy.masa.malilib.util.StringUtils;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;

import javax.annotation.Nullable;
import java.io.File;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Supplier;

final class LitematicaSchematicFileIO
{
    private LitematicaSchematicFileIO()
    {
    }

    static boolean patchMetadataInFile(File dir, String fileNameIn, String fileExtension, Consumer<NbtCompound> metadataUpdater)
    {
        String fileName = fileNameIn.endsWith(fileExtension) ? fileNameIn : fileNameIn + fileExtension;
        File fileSchematic = new File(dir, fileName);

        try
        {
            Path targetPath = fileSchematic.toPath();
            NbtCompound nbt = readNbtFromFile(fileSchematic);

            if (nbt == null || nbt.contains("Version", Constants.NBT.TAG_INT) == false)
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_rename.read_failed");
                return false;
            }

            NbtCompound metadata = nbt.getCompound("Metadata");
            metadataUpdater.accept(metadata);
            nbt.put("Metadata", metadata);

            AtomicFileWriter.writeReplacing(targetPath, out -> NbtIo.writeCompressed(nbt, out));
            return true;
        }
        catch (Exception e)
        {
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_write_to_file_failed.exception", fileSchematic.getAbsolutePath());
            Litematica.logger.error(StringUtils.translate("litematica.error.schematic_write_to_file_failed.exception", fileSchematic.getAbsolutePath()), e);
            Litematica.logger.error(e.getMessage());
        }

        return false;
    }

    static boolean writeToFile(File dir, String fileNameIn, String fileExtension, boolean override,
                               boolean hasIncompleteRegions, Supplier<NbtCompound> nbtSupplier)
    {
        String fileName = fileNameIn.endsWith(fileExtension) ? fileNameIn : fileNameIn + fileExtension;
        File fileSchematic = new File(dir, fileName);

        if (hasIncompleteRegions)
        {
            String msg = String.format("Refusing to write schematic '%s' because one or more regions failed to load completely", fileSchematic.getName());
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "%s", msg);
            Litematica.logger.error(msg);
            return false;
        }

        try
        {
            Path targetPath = fileSchematic.toPath();

            if (dir.exists() == false && dir.mkdirs() == false)
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_write_to_file_failed.directory_creation_failed", dir.getAbsolutePath());
                return false;
            }

            if (override == false && Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS))
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_write_to_file_failed.exists", fileSchematic.getAbsolutePath());
                return false;
            }

            NbtCompound nbt = nbtSupplier.get();

            if (override)
            {
                AtomicFileWriter.writeReplacing(targetPath, out -> NbtIo.writeCompressed(nbt, out));
            }
            else
            {
                AtomicFileWriter.writeNewOnly(targetPath, out -> NbtIo.writeCompressed(nbt, out));
            }

            return true;
        }
        catch (FileAlreadyExistsException e)
        {
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_write_to_file_failed.exists", fileSchematic.getAbsolutePath());
        }
        catch (Exception e)
        {
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_write_to_file_failed.exception", fileSchematic.getAbsolutePath());
            Litematica.logger.error(StringUtils.translate("litematica.error.schematic_write_to_file_failed.exception", fileSchematic.getAbsolutePath()), e);
            Litematica.logger.error(e.getMessage());
        }

        return false;
    }

    @Nullable
    static NbtCompound readNbtFromFile(@Nullable File file)
    {
        if (file == null)
        {
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_read_from_file_failed.no_file");
            return null;
        }

        if (file.exists() == false || file.canRead() == false)
        {
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_read_from_file_failed.cant_read", file.getAbsolutePath());
            return null;
        }

        return NbtUtils.readNbtFromFile(file);
    }

    static File fileFromDirAndName(File dir, String fileName, FileType schematicType, String fileExtension)
    {
        if (fileName.endsWith(fileExtension) == false && schematicType == FileType.LITEMATICA_SCHEMATIC)
        {
            fileName = fileName + fileExtension;
        }

        return new File(dir, fileName);
    }

    @Nullable
    static SchematicMetadata readMetadataFromFile(File dir, String fileName, String fileExtension, int maxVersion)
    {
        NbtCompound nbt = readNbtFromFile(fileFromDirAndName(dir, fileName, FileType.LITEMATICA_SCHEMATIC, fileExtension));

        if (nbt != null && nbt.contains("Version", Constants.NBT.TAG_INT))
        {
            final int version = nbt.getInt("Version");

            if (version >= 1 && version <= maxVersion)
            {
                SchematicMetadata metadata = new SchematicMetadata();
                metadata.readFromNBT(nbt.getCompound("Metadata"));
                return metadata;
            }
        }

        return null;
    }
}
