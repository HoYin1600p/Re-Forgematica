package fi.dy.masa.litematica.gui;

import fi.dy.masa.litematica.gui.GuiMainMenu.ButtonListenerChangeMenu;
import fi.dy.masa.litematica.gui.widgets.WidgetListLoadedSchematics;
import fi.dy.masa.litematica.gui.widgets.WidgetSchematicEntry;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.malilib.gui.GuiListBase;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import fi.dy.masa.malilib.util.StringUtils;

public class GuiSchematicLoadedList extends GuiListBase<LitematicaSchematic, WidgetSchematicEntry, WidgetListLoadedSchematics>
{
    public GuiSchematicLoadedList()
    {
        super(12, 30);

        this.title = StringUtils.translate("litematica.gui.title.manage_loaded_schematics");
    }

    @Override
    protected int getBrowserWidth()
    {
        return this.width - 20;
    }

    @Override
    protected int getBrowserHeight()
    {
        return this.height - 68;
    }

    @Override
    public void initGui()
    {
        super.initGui();

        int x = 12;
        int y = this.height - 26;

        x += this.addMenuButton(x, y, ButtonListenerChangeMenu.ButtonType.LOAD_SCHEMATICS, true) + 4;
        this.addMenuButton(x, y, ButtonListenerChangeMenu.ButtonType.SCHEMATIC_PLACEMENTS, true);

        ButtonListenerChangeMenu.ButtonType mainMenu = ButtonListenerChangeMenu.ButtonType.MAIN_MENU;
        int mainWidth = this.getStringWidth(StringUtils.translate(mainMenu.getLabelKey())) + 20;
        this.addMenuButton(this.width - mainWidth - 10, y, mainMenu, false);
    }

    private int addMenuButton(int x, int y, ButtonListenerChangeMenu.ButtonType type, boolean withIcon)
    {
        String label = StringUtils.translate(type.getLabelKey());
        int buttonWidth = this.getStringWidth(label) + (withIcon ? 30 : 20);
        ButtonGeneric button = withIcon
                ? new ButtonGeneric(x, y, buttonWidth, 20, label, type.getIcon())
                : new ButtonGeneric(x, y, buttonWidth, 20, label);
        this.addButton(button, new ButtonListenerChangeMenu(type, this.getParent()));
        return buttonWidth;
    }

    @Override
    protected WidgetListLoadedSchematics createListWidget(int listX, int listY)
    {
        return new WidgetListLoadedSchematics(listX, listY, this.getBrowserWidth(), this.getBrowserHeight(), null);
    }
}
