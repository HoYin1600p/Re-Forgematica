package fi.dy.masa.litematica.gui;

import fi.dy.masa.litematica.data.DataManager;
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

public class GuiSchematicSaveImported extends GuiSchematicSaveBase
{
    private final DirectoryEntryType type;
    private final File dirSource;
    private final String inputFileName;

    public GuiSchematicSaveImported(DirectoryEntryType type, File dirSource, String inputFileName)
    {
        super(null);

        this.type = type;
        this.dirSource = dirSource;
        this.inputFileName = inputFileName;
        this.defaultText = FileUtils.getNameWithoutExtension(inputFileName);
        this.title = StringUtils.translate("litematica.gui.title.save_imported_schematic");
        this.useTitleHierarchy = false;
    }

    @Override
    public String getBrowserContext()
    {
        return "schematic_save_imported";
    }

    @Override
    protected IButtonActionListener createButtonListener(ButtonType type)
    {
        if (type == ButtonType.SAVE)
        {
            return this.createSaveActionListener((dir, name) -> name.isEmpty() == false, this::performImport);
        }
        return (button, mouseButton) -> {};
    }

    private void performImport()
    {
        this.convertSourceFile(this.type, this.dirSource, this.inputFileName,
                "litematica.error.schematic_load.unsupported_type",
                (inDir, inFile, outDir, outName, ignoreEntities, override, fileType) -> {
                    if (fileType == FileType.SCHEMATICA_SCHEMATIC)
                    {
                        if (WorldUtils.convertSchematicaSchematicToLitematicaSchematic(inDir, inFile, outDir, outName, ignoreEntities, override, this))
                        {
                            this.reportSavedAndRefresh("litematica.message.schematic_saved_as", outName);
                        }
                        return true;
                    }
                    else if (fileType == FileType.VANILLA_STRUCTURE)
                    {
                        if (WorldUtils.convertStructureToLitematicaSchematic(inDir, inFile, outDir, outName, override))
                        {
                            this.reportSavedAndRefresh("litematica.message.schematic_saved_as", outName);
                        }
                        return true;
                    }
                    return false;
                });
    }
}
