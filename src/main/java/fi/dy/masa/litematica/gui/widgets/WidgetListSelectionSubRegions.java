package fi.dy.masa.litematica.gui.widgets;

import com.google.common.collect.ImmutableList;
import fi.dy.masa.litematica.gui.GuiAreaSelectionEditorNormal;
import fi.dy.masa.litematica.selection.AreaSelection;
import fi.dy.masa.malilib.util.AlphaNumComparator.AlphaNumStringComparator;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;

public class WidgetListSelectionSubRegions extends WidgetListSearchBase<String, WidgetSelectionSubRegion>
{
    private final GuiAreaSelectionEditorNormal gui;
    private final AreaSelection selection;

    public WidgetListSelectionSubRegions(int x, int y, int width, int height,
            AreaSelection selection, GuiAreaSelectionEditorNormal gui)
    {
        super(x, y, width, height, gui, true);

        this.gui = gui;
        this.selection = selection;
    }

    public GuiAreaSelectionEditorNormal getEditorGui()
    {
        return this.gui;
    }

    @Override
    protected Collection<String> getAllEntries()
    {
        return this.selection.getAllSubRegionNames();
    }

    @Override
    protected Comparator<String> getComparator()
    {
        return new AlphaNumStringComparator();
    }

    @Override
    protected List<String> getEntryStringsForFilter(String entry)
    {
        return ImmutableList.of(entry.toLowerCase());
    }

    @Override
    protected WidgetSelectionSubRegion createListEntryWidget(int x, int y, int listIndex, boolean isOdd, String entry)
    {
        return new WidgetSelectionSubRegion(x, y, this.browserEntryWidth, this.browserEntryHeight,
                isOdd, entry, listIndex, this.selection, this);
    }
}
