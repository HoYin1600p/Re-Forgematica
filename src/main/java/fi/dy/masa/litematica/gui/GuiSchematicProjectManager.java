package fi.dy.masa.litematica.gui;

import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.gui.widgets.WidgetListSchematicVersions;
import fi.dy.masa.litematica.gui.widgets.WidgetSchematicVersion;
import fi.dy.masa.litematica.schematic.projects.SchematicProject;
import fi.dy.masa.litematica.schematic.projects.SchematicVersion;
import fi.dy.masa.litematica.selection.SelectionManager;
import fi.dy.masa.litematica.util.SchematicPlacementBounds;
import fi.dy.masa.litematica.util.SchematicUtils;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.GuiConfirmAction;
import fi.dy.masa.malilib.gui.GuiListBase;
import fi.dy.masa.malilib.gui.button.ButtonBase;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import fi.dy.masa.malilib.gui.button.IButtonActionListener;
import fi.dy.masa.malilib.gui.interfaces.ISelectionListener;
import fi.dy.masa.malilib.interfaces.ICompletionListener;
import fi.dy.masa.malilib.interfaces.IConfirmationListener;
import fi.dy.masa.malilib.util.GuiUtils;
import fi.dy.masa.malilib.util.StringUtils;
import net.minecraft.client.MinecraftClient;

import javax.annotation.Nullable;

public class GuiSchematicProjectManager extends GuiLitematicaListBase<SchematicVersion, WidgetSchematicVersion, WidgetListSchematicVersions>
                                        implements ISelectionListener<SchematicVersion>, ICompletionListener
{
    private final SchematicProject project;

    public GuiSchematicProjectManager(SchematicProject project)
    {
        super(10, 24, 20, 74);

        this.project = project;
        this.title = StringUtils.translate("litematica.gui.title.schematic_project_manager");
    }

    @Override
    public void initGui()
    {
        super.initGui();

        this.createElements();
    }

    private void createElements()
    {
        int x = 10;
        int y = this.height - 46;

        x += this.addHoverButton(x, y, false, ButtonListener.Type.SAVE_VERSION, new ButtonListener(ButtonListener.Type.SAVE_VERSION, this));
        x += this.addHoverButton(x, y, false, ButtonListener.Type.OPEN_AREA_EDITOR, new ButtonListener(ButtonListener.Type.OPEN_AREA_EDITOR, this));
        x += this.addHoverButton(x, y, false, ButtonListener.Type.MOVE_ORIGIN, new ButtonListener(ButtonListener.Type.MOVE_ORIGIN, this));
        x += this.addHoverButton(x, y, false, ButtonListener.Type.PLACE_TO_WORLD, new ButtonListener(ButtonListener.Type.PLACE_TO_WORLD, this));
        x += this.addHoverButton(x, y, false, ButtonListener.Type.DELETE_AREA, new ButtonListener(ButtonListener.Type.DELETE_AREA, this));

        y += 22;
        x = 10;
        x += this.addHoverButton(x, y, false, ButtonListener.Type.OPEN_PROJECT_BROWSER, new ButtonListener(ButtonListener.Type.OPEN_PROJECT_BROWSER, this));
        x += this.addHoverButton(x, y, false, ButtonListener.Type.CLOSE_PROJECT, new ButtonListener(ButtonListener.Type.CLOSE_PROJECT, this));
    }

    @Override
    protected ISelectionListener<SchematicVersion> getSelectionListener()
    {
        return this;
    }

    @Override
    public void onSelectionChange(@Nullable SchematicVersion entry)
    {
        if (entry != null)
        {
            this.project.switchVersion(entry, true);
            this.getListWidget().refreshEntries();
        }

        this.reCreateGuiElements(this::createElements);
    }

    @Override
    public void onTaskCompleted()
    {
        this.getListWidget().refreshEntries();
    }

    @Override
    protected WidgetListSchematicVersions createListWidget(int listX, int listY)
    {
        return new WidgetListSchematicVersions(listX, listY, this.getBrowserWidth() - 186, this.getBrowserHeight(), this.project, this);
    }

    private static void openConfirmAction(GuiBase parent, IConfirmationListener executor, String titleKey, String messageKey)
    {
        GuiBase.openGui(new GuiConfirmAction(320, titleKey, executor, parent, messageKey));
    }

    private static class ButtonListener implements IButtonActionListener
    {
        private final Type type;
        private final GuiSchematicProjectManager gui;

        public ButtonListener(Type type, GuiSchematicProjectManager gui)
        {
            this.type = type;
            this.gui = gui;
        }

        @Override
        public void actionPerformedWithButton(ButtonBase button, int mouseButton)
        {
            if (this.type == Type.OPEN_PROJECT_BROWSER)
            {
                GuiSchematicProjectsBrowser gui = new GuiSchematicProjectsBrowser();
                GuiBase.openGui(gui);
            }
            else if (this.type == Type.SAVE_VERSION)
            {
                SchematicUtils.saveSchematic(false);
            }
            else if (this.type == Type.OPEN_AREA_EDITOR)
            {
                SelectionManager manager = DataManager.getSelectionManager();

                if (manager.getCurrentSelection() != null)
                {
                    manager.openEditGui(GuiUtils.getCurrentScreen());
                }
            }
            else if (this.type == Type.PLACE_TO_WORLD)
            {
                SchematicPlacementBounds.PasteOperationMode mode = SchematicPlacementBounds.resolvePasteMode(
                        Configs.Generic.PASTE_TO_MCFUNCTION.getBooleanValue(),
                        this.gui.mc.isIntegratedServerRunning());

                if (SchematicPlacementBounds.shouldDeleteBeforeProjectPaste(mode) == false)
                {
                    // Export mode never deletes live blocks; bypass the destructive delete/paste warning
                    // so MaFgLib doesn't immediately clobber the nested export confirm dialog.
                    DataManager.getSchematicProjectsManager().pasteCurrentVersionToWorld();
                }
                else
                {
                    openConfirmAction(
                            this.gui,
                            new PlaceToWorldExecutor(),
                            "litematica.gui.title.schematic_projects.confirm_place_to_world",
                            "litematica.gui.message.schematic_projects.confirm_place_to_world");
                }
            }
            else if (this.type == Type.DELETE_AREA)
            {
                openConfirmAction(
                        this.gui,
                        new DeleteAreaExecutor(),
                        "litematica.gui.title.schematic_projects.confirm_delete_area",
                        "litematica.gui.message.schematic_projects.confirm_delete_area");
            }
            else if (this.type == Type.MOVE_ORIGIN)
            {
                SchematicProject project = DataManager.getSchematicProjectsManager().getCurrentProject();

                if (project != null)
                {
                    project.setOrigin(fi.dy.masa.malilib.util.PositionUtils.getEntityBlockPos(this.gui.mc.player));
                    this.gui.reCreateGuiElements(this.gui::createElements);
                }
            }
            else if (this.type == Type.CLOSE_PROJECT)
            {
                DataManager.getSchematicProjectsManager().closeCurrentProject();
                GuiSchematicProjectsBrowser gui = new GuiSchematicProjectsBrowser();
                GuiBase.openGui(gui);
            }
        }

        public enum Type implements GuiNavigationHelper.GuiButtonType
        {
            CLOSE_PROJECT           ("litematica.gui.button.schematic_projects.close_project"),
            DELETE_AREA             ("litematica.gui.button.schematic_projects.delete_area", "litematica.gui.button.hover.schematic_projects.delete_area"),
            MOVE_ORIGIN             ("litematica.gui.button.schematic_projects.move_origin_to_player", "litematica.gui.button.hover.schematic_projects.move_origin_to_player"),
            OPEN_AREA_EDITOR        ("litematica.gui.button.schematic_projects.open_area_editor"),
            OPEN_PROJECT_BROWSER    ("litematica.gui.button.schematic_projects.open_project_browser"),
            PLACE_TO_WORLD          ("litematica.gui.button.schematic_projects.place_to_world", "litematica.gui.button.hover.schematic_projects.place_to_world_warning"),
            SAVE_VERSION            ("litematica.gui.button.schematic_projects.save_version", "litematica.gui.button.hover.schematic_projects.save_new_version");

            private final String translationKey;
            @Nullable private final String hoverText;

            private Type(String label)
            {
                this(label, null);
            }

            private Type(String translationKey, @Nullable String hoverText)
            {
                this.translationKey = translationKey;
                this.hoverText = hoverText;
            }

            @Override
            public String getTranslationKey()
            {
                return this.translationKey;
            }

            @Override
            @Nullable
            public String getHoverKey()
            {
                return this.hoverText;
            }
        }
    }

    public static class PlaceToWorldExecutor implements IConfirmationListener
    {
        @Override
        public boolean onActionConfirmed()
        {
            MinecraftClient mc = MinecraftClient.getInstance();
            SchematicPlacementBounds.PasteOperationMode mode = SchematicPlacementBounds.resolvePasteMode(
                    Configs.Generic.PASTE_TO_MCFUNCTION.getBooleanValue(),
                    mc.isIntegratedServerRunning());

            if (SchematicPlacementBounds.shouldDeleteBeforeProjectPaste(mode) == false)
            {
                mc.execute(() -> DataManager.getSchematicProjectsManager().pasteCurrentVersionToWorld());
            }
            else
            {
                DataManager.getSchematicProjectsManager().pasteCurrentVersionToWorld();
            }

            return true;
        }

        @Override
        public boolean onActionCancelled()
        {
            return false;
        }
    }

    public static class DeleteAreaExecutor implements IConfirmationListener
    {
        @Override
        public boolean onActionConfirmed()
        {
            DataManager.getSchematicProjectsManager().deleteLastSeenArea(MinecraftClient.getInstance());
            return true;
        }

        @Override
        public boolean onActionCancelled()
        {
            return false;
        }
    }
}
