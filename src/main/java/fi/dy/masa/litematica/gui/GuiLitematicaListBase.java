package fi.dy.masa.litematica.gui;

import fi.dy.masa.malilib.gui.GuiListBase;
import fi.dy.masa.malilib.gui.widgets.WidgetListBase;
import fi.dy.masa.malilib.gui.widgets.WidgetListEntryBase;

/**
 * Shared {@link GuiListBase} subclass that parameterizes standard browser margins.
 */
abstract class GuiLitematicaListBase<TYPE, WIDGET extends WidgetListEntryBase<TYPE>, WIDGETLIST extends WidgetListBase<TYPE, WIDGET>>
        extends GuiListBase<TYPE, WIDGET, WIDGETLIST>
{
    private final int browserWidthMargin;
    private final int browserHeightMargin;

    protected GuiLitematicaListBase(int listX, int listY, int browserWidthMargin, int browserHeightMargin)
    {
        super(listX, listY);

        this.browserWidthMargin = browserWidthMargin;
        this.browserHeightMargin = browserHeightMargin;
    }

    @Override
    protected int getBrowserWidth()
    {
        return this.width - this.browserWidthMargin;
    }

    @Override
    protected int getBrowserHeight()
    {
        return this.height - this.browserHeightMargin;
    }

    protected void reCreateGuiElements(Runnable createElements)
    {
        this.clearButtons();
        this.clearWidgets();
        createElements.run();
    }

    protected int addHoverButton(
            int x,
            int y,
            boolean rightAlign,
            GuiNavigationHelper.GuiButtonType type,
            fi.dy.masa.malilib.gui.button.IButtonActionListener listener)
    {
        return GuiNavigationHelper.addHoverButton(
                x, y, rightAlign, type.getTranslationKey(), type.getHoverText(), listener, this::addButton);
    }
}
