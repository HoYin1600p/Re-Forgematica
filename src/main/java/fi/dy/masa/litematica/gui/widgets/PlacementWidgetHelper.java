package fi.dy.masa.litematica.gui.widgets;

import fi.dy.masa.litematica.gui.Icons;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.widgets.WidgetListBase;
import fi.dy.masa.malilib.render.RenderUtils;
import fi.dy.masa.malilib.util.StringUtils;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3i;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.IntPredicate;

/**
 * Shared rendering and tooltip helpers for placement and sub-region list entry widgets.
 */
final class PlacementWidgetHelper
{
    interface WidgetButtonLabel
    {
        String getTranslationKey();

        default String getDisplayName()
        {
            return StringUtils.translate(this.getTranslationKey());
        }
    }

    private PlacementWidgetHelper()
    {
    }

    static void drawEntryBackground(
            int x,
            int y,
            int width,
            int height,
            boolean highlighted,
            boolean isOdd,
            boolean drawOutline)
    {
        int color = highlighted ? 0xA0707070 : (isOdd ? 0xA0101010 : 0xA0303030);
        RenderUtils.drawRect(x, y, width, height, color);

        if (drawOutline)
        {
            RenderUtils.drawOutline(x, y, width, height, 0xFFE0E0E0);
        }
    }

    static void drawSchematicEntryLabelAndIcon(
            WidgetListBase<?, ?> parent,
            LitematicaSchematic schematic,
            int x,
            int y,
            float zLevel,
            String name,
            boolean enabled,
            Runnable drawName)
    {
        drawName.run();

        Icons icon = schematic.getFile() != null ? Icons.SCHEMATIC_TYPE_FILE : Icons.SCHEMATIC_TYPE_MEMORY;
        RenderUtils.color(1f, 1f, 1f, 1f);
        parent.bindTexture(Icons.TEXTURE);
        icon.renderAt(x + 2, y + 5, zLevel, false, false);
    }

    static void addCommonTooltipLines(List<String> text, LitematicaSchematic schematic, BlockPos origin)
    {
        File schematicFile = schematic.getFile();
        String fileName = schematicFile != null
                ? schematicFile.getName()
                : StringUtils.translate("litematica.gui.label.schematic_placement.in_memory");
        text.add(StringUtils.translate("litematica.gui.label.schematic_placement.schematic_name", schematic.getMetadata().getName()));
        text.add(StringUtils.translate("litematica.gui.label.schematic_placement.schematic_file", fileName));
        text.add(StringUtils.translate("litematica.gui.label.schematic_placement.origin",
                String.format("x: %d, y: %d, z: %d", origin.getX(), origin.getY(), origin.getZ())));
    }

    static String formatSize(Vec3i size)
    {
        return String.format("%d x %d x %d", size.getX(), size.getY(), size.getZ());
    }

    static void drawIconHover(int mouseX, int mouseY, String translationKey, MatrixStack matrixStack)
    {
        RenderUtils.drawHoverText(mouseX, mouseY, List.of(StringUtils.translate(translationKey)), matrixStack);
    }

    static fi.dy.masa.malilib.gui.widgets.WidgetSearchBar createDefaultSearchBar(int x, int y, int width)
    {
        return new fi.dy.masa.malilib.gui.widgets.WidgetSearchBar(
                x + 2, y + 4, width - 14, 14, 0, Icons.FILE_ICON_SEARCH, fi.dy.masa.malilib.gui.LeftRight.LEFT);
    }

    static void drawRowHoverIfOver(
            int mouseX, int mouseY, int x, int y, int buttonsStartX, int height, int offset,
            List<String> text, MatrixStack matrixStack)
    {
        if (GuiBase.isMouseOver(mouseX, mouseY, x, y, buttonsStartX - offset, height))
        {
            RenderUtils.drawHoverText(mouseX, mouseY, text, matrixStack);
        }
    }

    static boolean isIconHovered(int mouseX, int mouseY, int x, int y, int buttonsStartX, int rightOffset)
    {
        return GuiBase.isMouseOver(mouseX, mouseY, x + buttonsStartX - rightOffset, y + 6, 11, 11);
    }

    static boolean restoreScrollbarIfReady(
            boolean alreadyRestored,
            fi.dy.masa.malilib.gui.GuiScrollBar scrollBar,
            int lastScrollbarPosition,
            Runnable reCreateWidgets)
    {
        if (alreadyRestored == false && lastScrollbarPosition <= scrollBar.getMaxValue())
        {
            scrollBar.setValue(lastScrollbarPosition);
            reCreateWidgets.run();
            return true;
        }
        return alreadyRestored;
    }

    static String formatEnabledName(String name, boolean enabled)
    {
        return (enabled ? GuiBase.TXT_GREEN : GuiBase.TXT_RED) + name;
    }

    static void drawPlacementRowCore(
            WidgetListBase<?, ?> parent,
            LitematicaSchematic schematic,
            int x,
            int y,
            int width,
            int height,
            float zLevel,
            boolean highlighted,
            boolean isOdd,
            boolean drawOutline,
            Runnable drawName)
    {
        RenderUtils.color(1f, 1f, 1f, 1f);
        drawEntryBackground(x, y, width, height, highlighted, isOdd, drawOutline);
        drawSchematicEntryLabelAndIcon(parent, schematic, x, y, zLevel, "", false, drawName);
    }

    static void drawPlacementStatusIcons(
            boolean modified,
            int modifiedRightOffset,
            boolean locked,
            int lockedRightOffset,
            int buttonsStartX,
            int y,
            float zLevel)
    {
        if (modified)
        {
            Icons.NOTICE_EXCLAMATION_11.renderAt(buttonsStartX - modifiedRightOffset, y + 6, zLevel, false, false);
        }

        if (locked)
        {
            Icons.LOCK_LOCKED.renderAt(buttonsStartX - lockedRightOffset, y + 6, zLevel, false, false);
        }
    }

    static void drawPlacementRowTooltip(
            int mouseX,
            int mouseY,
            int x,
            int y,
            int buttonsStartX,
            int height,
            int hoverOffset,
            LitematicaSchematic schematic,
            BlockPos origin,
            List<String> extraLines,
            MatrixStack matrixStack)
    {
        if (GuiBase.isMouseOver(mouseX, mouseY, x, y, buttonsStartX - hoverOffset, height))
        {
            List<String> text = new ArrayList<>();
            addCommonTooltipLines(text, schematic, origin);
            text.addAll(extraLines);
            RenderUtils.drawHoverText(mouseX, mouseY, text, matrixStack);
        }
    }

    static boolean handleSortableHeaderClick(
            boolean superHandled,
            boolean isHeader,
            int column,
            IntPredicate applySort,
            Runnable refreshEntries)
    {
        if (superHandled)
        {
            return true;
        }

        if (isHeader == false || applySort.test(column) == false)
        {
            return false;
        }

        refreshEntries.run();
        return true;
    }

    static void drawTableColumnHeaders(int[] xs, String[] headers, BiConsumer<Integer, String> drawAtX)
    {
        for (int i = 0; i < headers.length; ++i)
        {
            drawAtX.accept(xs[i], headers[i]);
        }
    }
}
