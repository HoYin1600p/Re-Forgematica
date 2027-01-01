package fi.dy.masa.litematica.gui;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.gui.GuiSchematicManager.ExportType;
import fi.dy.masa.litematica.util.FileType;
import fi.dy.masa.litematica.util.WorldUtils;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.gui.button.ButtonBase;
import fi.dy.masa.malilib.gui.button.IButtonActionListener;
import fi.dy.masa.malilib.gui.widgets.WidgetFileBrowserBase.DirectoryEntryType;
import fi.dy.masa.malilib.util.FileUtils;
import fi.dy.masa.malilib.util.StringUtils;

import java.io.File;
import java.nio.file.InvalidPathException;

public class GuiSchematicSaveExported extends GuiSchematicSaveBase
{
    private final ExportType exportType;
    private final DirectoryEntryType type;
    private final File dirSource;
    private final String inputFileName;

    public GuiSchematicSaveExported(DirectoryEntryType type, File dirSource, String inputFileName, ExportType exportType)
    {
        super(null);

        this.exportType = exportType;
        this.type = type;
        this.dirSource = dirSource;
        this.inputFileName = inputFileName;
        this.defaultText = FileUtils.getNameWithoutExtension(inputFileName);
        this.title = StringUtils.translate("litematica.gui.title.save_exported_schematic", exportType.getDisplayName(), inputFileName);
        this.useTitleHierarchy = false;
    }

    @Override
    public String getBrowserContext()
    {
        return "schematic_save_exported";
    }

    @Override
    protected IButtonActionListener createButtonListener(ButtonType type)
    {
        if (type == ButtonType.SAVE)
        {
            return this.createSaveActionListener(GuiSchematicSaveExported::isValidOutputFileName, this::performExport);
        }
        return (button, mouseButton) -> {};
    }

    private void performExport()
    {
        this.convertSourceFile(this.type, this.dirSource, this.inputFileName,
                "litematica.error.schematic_export.unsupported_type",
                (inDir, inFile, outDir, outName, ignoreEntities, override, fileType) -> {
                    if (fileType != FileType.LITEMATICA_SCHEMATIC)
                    {
                        return false;
                    }
                    if (this.exportType == ExportType.SCHEMATIC)
                    {
                        this.addMessage(MessageType.ERROR, "litematica.error.schematic_export.unsupported_type", inFile);
                    }
                    else if (this.exportType == ExportType.VANILLA &&
                             WorldUtils.convertLitematicaSchematicToVanillaStructure(inDir, inFile, outDir, outName, ignoreEntities, override, this))
                    {
                        this.reportSavedAndRefresh("litematica.message.schematic_exported_as", outName);
                    }
                    return true;
                });
    }

    private static boolean isValidOutputFileName(File dir, String fileName)
        {
            if (fileName.isEmpty() || fileName.equals(".") || fileName.equals(".."))
            {
                return false;
            }

            for (int i = 0; i < fileName.length(); ++i)
            {
                char ch = fileName.charAt(i);

                if (ch < 0x20 || "<>:\"/\\|?*".indexOf(ch) >= 0)
                {
                    return false;
                }
            }

            try
            {
                dir.toPath().resolve(fileName);
                return true;
            }
            catch (InvalidPathException e)
            {
                return false;
            }
        }
}
