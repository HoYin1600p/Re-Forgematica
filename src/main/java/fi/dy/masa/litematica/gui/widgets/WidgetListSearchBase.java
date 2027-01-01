package fi.dy.masa.litematica.gui.widgets;

import fi.dy.masa.malilib.gui.interfaces.ISelectionListener;
import fi.dy.masa.malilib.gui.widgets.WidgetListBase;
import fi.dy.masa.malilib.gui.widgets.WidgetListEntryBase;

import javax.annotation.Nullable;

/**
 * Shared {@link WidgetListBase} subclass for Litematica lists with the standard search bar and row height.
 */
abstract class WidgetListSearchBase<TYPE, WIDGET extends WidgetListEntryBase<TYPE>> extends WidgetListBase<TYPE, WIDGET>
{
    protected WidgetListSearchBase(
            int x,
            int y,
            int width,
            int height,
            @Nullable ISelectionListener<TYPE> selectionListener,
            boolean shouldSort)
    {
        super(x, y, width, height, selectionListener);

        this.browserEntryHeight = 22;
        this.widgetSearchBar = PlacementWidgetHelper.createDefaultSearchBar(x, y, width);
        this.browserEntriesOffsetY = this.widgetSearchBar.getHeight() + 3;
        this.shouldSortList = shouldSort;
    }
}
