package fi.dy.masa.litematica.gui;

import fi.dy.masa.litematica.gui.widgets.WidgetListSelectionSubRegions;
import fi.dy.masa.litematica.selection.AreaSelection;
import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.litematica.util.PositionUtils.Corner;
import fi.dy.masa.malilib.gui.GuiTextFieldGeneric;
import fi.dy.masa.malilib.util.StringUtils;

import javax.annotation.Nullable;

public class GuiAreaSelectionEditorSubRegion extends GuiAreaSelectionEditorSimple
{
    protected final Box box;

    public GuiAreaSelectionEditorSubRegion(AreaSelection selection, Box box)
    {
        super(selection);

        this.box = box;
        this.title = StringUtils.translate("litematica.gui.title.area_editor_sub_region");
    }

    @Override
    protected void createSelectionEditFields()
    {
        // NO-OP
    }

    @Override
    protected int addSubRegionFields(int x, int y)
    {
        x = 12;
        y = this.addBoxNameAndCornerInputs(x, 24, false);

        int width = 68;
        this.createCoordinateInputs(x, y, width, Corner.CORNER_1);
        x += width + 42;
        this.createCoordinateInputs(x, y, width, Corner.CORNER_2);

        return y;
    }

    @Override
    @Nullable
    protected Box getBox()
    {
        return this.box;
    }

    @Override
    protected void renameSubRegion()
    {
        String oldName = this.box.getName();
        String newName = this.textFieldBoxName.getText();
        this.selection.renameSubRegionBox(oldName, newName);
    }

    @Override
    protected void createOrigin()
    {
    }

    @Override
    protected WidgetListSelectionSubRegions getListWidget()
    {
        return null;
    }

    @Override
    protected void reCreateListWidget()
    {
        // NO-OP
    }
}
