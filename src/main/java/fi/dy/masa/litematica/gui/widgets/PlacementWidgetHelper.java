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
import java.util.List;

/**
 * Shared rendering and tooltip helpers for placement and sub-region list entry widgets.
 */
final class PlacementWidgetHelper
{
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

    static String formatEnabledName(String name, boolean enabled)
    {
        return (enabled ? GuiBase.TXT_GREEN : GuiBase.TXT_RED) + name;
    }
}
