package fi.dy.masa.litematica.gui.widgets;

import fi.dy.masa.malilib.gui.interfaces.ISelectionListener;
import fi.dy.masa.malilib.gui.widgets.WidgetListBase;
import fi.dy.masa.malilib.gui.widgets.WidgetListEntryBase;
import net.minecraft.client.util.math.MatrixStack;

import javax.annotation.Nullable;

/**
 * Shared {@link WidgetListBase} subclass that persists scroll bar position across refreshes.
 */
abstract class WidgetListScrollSavedBase<TYPE, WIDGET extends WidgetListEntryBase<TYPE>>
        extends WidgetListBase<TYPE, WIDGET>
{
    protected WidgetListScrollSavedBase(int x, int y, int width, int height, @Nullable ISelectionListener<TYPE> selectionListener)
    {
        super(x, y, width, height, selectionListener);
    }

    protected abstract void setLastScrollbarPosition(int value);

    @Override
    public void drawContents(MatrixStack matrixStack, int mouseX, int mouseY, float partialTicks)
    {
        super.drawContents(matrixStack, mouseX, mouseY, partialTicks);
        this.setLastScrollbarPosition(this.scrollBar.getValue());
    }

    @Override
    protected void offsetSelectionOrScrollbar(int amount, boolean changeSelection)
    {
        super.offsetSelectionOrScrollbar(amount, changeSelection);
        this.setLastScrollbarPosition(this.scrollBar.getValue());
    }

    protected boolean canFitHeader(int usedHeight, int usableHeight)
    {
        return (usedHeight + this.browserEntryHeight) <= usableHeight;
    }
}
