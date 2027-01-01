package fi.dy.masa.litematica.gui;

import fi.dy.masa.litematica.gui.GuiMainMenu.ButtonListenerChangeMenu;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.gui.button.ButtonBase;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import fi.dy.masa.malilib.gui.button.ButtonOnOff;
import fi.dy.masa.malilib.gui.button.IButtonActionListener;
import fi.dy.masa.malilib.gui.widgets.WidgetFileBrowserBase.DirectoryEntry;
import fi.dy.masa.malilib.util.StringUtils;
import net.minecraft.client.gui.screen.Screen;

import javax.annotation.Nullable;
import java.io.File;
import java.util.function.BiFunction;
import java.util.function.ToIntFunction;

/**
 * Shared helpers for common menu navigation and hover-annotated buttons across Litematica GUIs.
 */
final class GuiNavigationHelper
{
    interface GuiButtonType
    {
        String getTranslationKey();

        @Nullable
        default String getHoverKey()
        {
            return null;
        }

        default String getDisplayName(Object... args)
        {
            return StringUtils.translate(this.getTranslationKey(), args);
        }

        @Nullable
        default String getHoverText()
        {
            String key = this.getHoverKey();
            return key != null ? StringUtils.translate(key) : null;
        }
    }

    private GuiNavigationHelper()
    {
    }

    static int addChangeMenuButton(
            int x,
            int y,
            ButtonListenerChangeMenu.ButtonType type,
            @Nullable Screen parent,
            boolean withIcon,
            int padding,
            ToIntFunction<String> stringWidth,
            BiFunction<ButtonGeneric, IButtonActionListener, ButtonBase> addButton)
    {
        String label = StringUtils.translate(type.getLabelKey());
        int width = stringWidth.applyAsInt(label) + padding;
        ButtonGeneric button = withIcon
                ? new ButtonGeneric(x, y, width, 20, label, type.getIcon())
                : new ButtonGeneric(x, y, width, 20, label);
        addButton.apply(button, new ButtonListenerChangeMenu(type, parent));
        return width;
    }

    static int addMainMenuButton(
            int screenWidth,
            int y,
            int padding,
            int rightMargin,
            @Nullable Screen parent,
            ToIntFunction<String> stringWidth,
            BiFunction<ButtonGeneric, IButtonActionListener, ButtonBase> addButton)
    {
        ButtonListenerChangeMenu.ButtonType type = ButtonListenerChangeMenu.ButtonType.MAIN_MENU;
        String label = StringUtils.translate(type.getLabelKey());
        int width = stringWidth.applyAsInt(label) + padding;
        int x = screenWidth - width - rightMargin;
        addButton.apply(new ButtonGeneric(x, y, width, 20, label), new ButtonListenerChangeMenu(type, parent));
        return width;
    }

    static int addHoverButton(
            int x,
            int y,
            boolean rightAlign,
            String translationKey,
            @Nullable String hoverText,
            IButtonActionListener listener,
            BiFunction<ButtonGeneric, IButtonActionListener, ButtonBase> addButton)
    {
        ButtonGeneric button = new ButtonGeneric(x, y, -1, rightAlign, translationKey);

        if (hoverText != null)
        {
            button.setHoverStrings(hoverText);
        }

        addButton.apply(button, listener);
        return button.getWidth() + 2;
    }

    static int addOnOffButton(
            int x,
            int y,
            int width,
            boolean rightAlign,
            String translationKey,
            boolean isCurrentlyOn,
            @Nullable String hoverText,
            IButtonActionListener listener,
            BiFunction<ButtonOnOff, IButtonActionListener, ButtonBase> addButton)
    {
        ButtonOnOff button = new ButtonOnOff(x, y, width, rightAlign, translationKey, isCurrentlyOn);

        if (hoverText != null)
        {
            button.setHoverStrings(hoverText);
        }

        addButton.apply(button, listener);
        return button.getWidth();
    }

    @Nullable
    static DirectoryEntry validateReadableFileEntry(GuiSchematicBrowserBase gui, @Nullable DirectoryEntry entry)
    {
        if (entry == null)
        {
            gui.addMessage(MessageType.ERROR, "litematica.error.schematic_load.no_schematic_selected");
            return null;
        }

        File file = entry.getFullPath();

        if (file.exists() == false || file.isFile() == false || file.canRead() == false)
        {
            gui.addMessage(MessageType.ERROR, "litematica.error.schematic_load.cant_read_file", file.getName());
            return null;
        }

        return entry;
    }
}
