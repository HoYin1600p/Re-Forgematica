package fi.dy.masa.litematica.gui.widgets;

import com.google.common.collect.ImmutableList;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.gui.GuiPlacementConfiguration;
import fi.dy.masa.litematica.gui.Icons;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacementManager;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.gui.button.ButtonBase;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import fi.dy.masa.malilib.gui.button.ButtonOnOff;
import fi.dy.masa.malilib.gui.button.IButtonActionListener;
import fi.dy.masa.malilib.gui.widgets.WidgetListEntryBase;
import fi.dy.masa.malilib.render.RenderUtils;
import fi.dy.masa.malilib.util.StringUtils;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3i;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class WidgetSchematicPlacement extends WidgetListEntryBase<SchematicPlacement>
{
    public final SchematicPlacementManager manager;
    public final WidgetListSchematicPlacements parent;
    public final SchematicPlacement placement;
    public final boolean isOdd;
    public int buttonsStartX;

    public WidgetSchematicPlacement(int x, int y, int width, int height, boolean isOdd,
            SchematicPlacement placement, int listIndex, WidgetListSchematicPlacements parent)
    {
        super(x, y, width, height, placement, listIndex);

        this.parent = parent;
        this.placement = placement;
        this.isOdd = isOdd;
        this.manager = DataManager.getSchematicPlacementManager();

        int posX = x + width - 2;
        int posY = y + 1;

        // Note: These are placed from right to left

        posX = this.createButtonGeneric(posX, posY, ButtonListener.ButtonType.REMOVE);
        posX = this.createButtonOnOff(posX, posY, this.placement.isEnabled(), ButtonListener.ButtonType.TOGGLE_ENABLED);
        posX = this.createButtonGeneric(posX, posY, ButtonListener.ButtonType.CONFIGURE);

        this.buttonsStartX = posX;
    }

    public int createButtonGeneric(int xRight, int y, ButtonListener.ButtonType type)
    {
        return this.addButton(new ButtonGeneric(xRight, y, -1, true, type.getDisplayName()), new ButtonListener(type, this)).getX() - 1;
    }

    public int createButtonOnOff(int xRight, int y, boolean isCurrentlyOn, ButtonListener.ButtonType type)
    {
        ButtonOnOff button = new ButtonOnOff(xRight, y, -1, true, type.getTranslationKey(), isCurrentlyOn);
        return this.addButton(button, new ButtonListener(type, this)).getX() - 2;
    }

    @Override
    public boolean canSelectAt(int mouseX, int mouseY, int mouseButton)
    {
        return mouseX < this.buttonsStartX && super.canSelectAt(mouseX, mouseY, mouseButton);
    }

    @Override
    public void render(int mouseX, int mouseY, boolean selected, MatrixStack matrixStack)
    {
        RenderUtils.color(1f, 1f, 1f, 1f);

        boolean placementSelected = this.manager.getSelectedSchematicPlacement() == this.placement;
        boolean highlighted = selected || placementSelected || this.isMouseOver(mouseX, mouseY);
        PlacementWidgetHelper.drawEntryBackground(this.x, this.y, this.width, this.height, highlighted, this.isOdd, placementSelected);

        String formattedName = PlacementWidgetHelper.formatEnabledName(this.placement.getName(), this.placement.isEnabled());
        PlacementWidgetHelper.drawSchematicEntryLabelAndIcon(
                this.parent, this.placement.getSchematic(), this.x, this.y, this.zLevel,
                this.placement.getName(), this.placement.isEnabled(),
                () -> this.drawString(this.x + 20, this.y + 7, 0xFFFFFFFF, formattedName, matrixStack));

        if (this.placement.isRegionPlacementModified())
        {
            Icons.NOTICE_EXCLAMATION_11.renderAt(this.buttonsStartX - 13, this.y + 6, this.zLevel, false, false);
        }

        if (this.placement.isLocked())
        {
            Icons.LOCK_LOCKED.renderAt(this.buttonsStartX - 26, this.y + 6, this.zLevel, false, false);
        }

        super.render(mouseX, mouseY, placementSelected, matrixStack);
    }

    @Override
    public void postRenderHovered(int mouseX, int mouseY, boolean selected, MatrixStack matrixStack)
    {
        if (this.placement.isLocked() &&
            PlacementWidgetHelper.isIconHovered(mouseX, mouseY, this.x, this.y, this.buttonsStartX, 38))
        {
            PlacementWidgetHelper.drawIconHover(mouseX, mouseY, "litematica.hud.schematic_placement.hover_info.placement_locked", matrixStack);
        }
        else if (this.placement.isRegionPlacementModified() &&
                 PlacementWidgetHelper.isIconHovered(mouseX, mouseY, this.x, this.y, this.buttonsStartX, 25))
        {
            PlacementWidgetHelper.drawIconHover(mouseX, mouseY, "litematica.hud.schematic_placement.hover_info.placement_modified", matrixStack);
        }
        else if (GuiBase.isMouseOver(mouseX, mouseY, this.x, this.y, this.buttonsStartX - 18, this.height))
        {
            List<String> text = new ArrayList<>();
            PlacementWidgetHelper.addCommonTooltipLines(text, this.placement.getSchematic(), this.placement.getOrigin());
            text.add(StringUtils.translate("litematica.gui.label.schematic_placement.sub_region_count", String.valueOf(this.placement.getSubRegionCount())));
            text.add(StringUtils.translate("litematica.gui.label.schematic_placement.enclosing_size",
                    PlacementWidgetHelper.formatSize(this.placement.getSchematic().getTotalSize())));

            RenderUtils.drawHoverText(mouseX, mouseY, text, matrixStack);
        }
    }

    public static class ButtonListener implements IButtonActionListener
    {
        public final ButtonType type;
        public final WidgetSchematicPlacement widget;

        public ButtonListener(ButtonType type, WidgetSchematicPlacement widget)
        {
            this.type = type;
            this.widget = widget;
        }

        @Override
        public void actionPerformedWithButton(ButtonBase button, int mouseButton)
        {
            if (this.type == ButtonType.CONFIGURE)
            {
                GuiPlacementConfiguration gui = new GuiPlacementConfiguration(this.widget.placement);
                gui.setParent(this.widget.parent.getParentGui());
                GuiBase.openGui(gui);
            }
            else if (this.type == ButtonType.REMOVE)
            {
                if (this.widget.placement.isLocked() && GuiBase.isShiftDown() == false)
                {
                    this.widget.parent.getParentGui().addMessage(MessageType.ERROR, "litematica.error.schematic_placements.remove_fail_locked");
                }
                else
                {
                    this.widget.manager.removeSchematicPlacement(this.widget.placement);
                    this.widget.parent.refreshEntries();
                }
            }
            else if (this.type == ButtonType.TOGGLE_ENABLED)
            {
                this.widget.placement.toggleEnabled();
                this.widget.parent.refreshEntries();
            }
        }

        public enum ButtonType
        {
            CONFIGURE       ("litematica.gui.button.schematic_placements.configure"),
            REMOVE          ("litematica.gui.button.schematic_placements.remove"),
            TOGGLE_ENABLED  ("litematica.gui.button.schematic_placements.placement_enabled");

            private final String translationKey;

            ButtonType(String translationKey)
            {
                this.translationKey = translationKey;
            }

            public String getTranslationKey()
            {
                return this.translationKey;
            }

            public String getDisplayName()
            {
                return StringUtils.translate(this.translationKey);
            }
        }
    }
}
