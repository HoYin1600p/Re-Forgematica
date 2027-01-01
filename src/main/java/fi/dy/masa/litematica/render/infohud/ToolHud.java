package fi.dy.masa.litematica.render.infohud;

import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement;
import fi.dy.masa.litematica.schematic.projects.SchematicProject;
import fi.dy.masa.litematica.schematic.projects.SchematicVersion;
import fi.dy.masa.litematica.selection.AreaSelection;
import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.litematica.selection.SelectionManager;
import fi.dy.masa.litematica.selection.SelectionMode;
import fi.dy.masa.litematica.tool.ToolMode;
import fi.dy.masa.litematica.tool.ToolModeData;
import fi.dy.masa.litematica.util.EntityUtils;
import fi.dy.masa.litematica.util.PositionUtils;
import fi.dy.masa.litematica.util.ReplaceBehavior;
import fi.dy.masa.malilib.config.HudAlignment;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.util.BlockUtils;
import fi.dy.masa.malilib.util.StringUtils;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;

public class ToolHud extends InfoHud
{
    private static final ToolHud INSTANCE = new ToolHud();

    public static final Date DATE = new Date();
    public static final SimpleDateFormat SIMPLE_DATE_FORMAT = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    protected ToolHud()
    {
        super();
    }

    public static ToolHud getInstance()
    {
        return INSTANCE;
    }

    @Override
    protected boolean shouldRender()
    {
        return true;
    }

    protected boolean hasEnabledTool()
    {
        return Configs.Generic.TOOL_ITEM_ENABLED.getBooleanValue() && EntityUtils.hasToolItem(this.mc.player);
    }

    @Override
    protected HudAlignment getHudAlignment()
    {
        return (HudAlignment) Configs.InfoOverlays.TOOL_HUD_ALIGNMENT.getOptionListValue();
    }

    @Override
    protected double getScaleFactor()
    {
        return Configs.InfoOverlays.TOOL_HUD_SCALE.getDoubleValue();
    }

    @Override
    protected int getOffsetX()
    {
        return Configs.InfoOverlays.TOOL_HUD_OFFSET_X.getIntegerValue();
    }

    @Override
    protected int getOffsetY()
    {
        return Configs.InfoOverlays.TOOL_HUD_OFFSET_Y.getIntegerValue();
    }

    @Override
    protected void updateHudText()
    {
        String green = GuiBase.TXT_GREEN;
        String rst = GuiBase.TXT_RST;
        boolean hasTool = this.hasEnabledTool();
        List<String> lines = this.lineList;

        if (hasTool && DataManager.getSchematicProjectsManager().hasProjectOpen())
        {
            this.appendProjectHudText(lines, green, rst);
            return;
        }

        ToolMode mode = DataManager.getToolMode();
        String orange = GuiBase.TXT_GOLD;
        String white = GuiBase.TXT_WHITE;

        if (hasTool && mode == ToolMode.DELETE)
        {
            String strp = ToolModeData.DELETE.getUsePlacement() ? "litematica.hud.delete.target_mode.placement" : "litematica.hud.delete.target_mode.area";
            lines.add(StringUtils.translate("litematica.hud.delete.target_mode", green + StringUtils.translate(strp) + rst));
        }

        if (hasTool && mode.getUsesAreaSelection())
        {
            this.appendAreaSelectionHudText(lines, mode, green, orange, rst);
        }
        else if ((hasTool || mode == ToolMode.REBUILD) && mode.getUsesSchematic())
        {
            this.appendSchematicPlacementHudText(lines, mode, green, orange, white, rst);
        }

        if (hasTool || mode == ToolMode.REBUILD)
        {
            String str = StringUtils.translate("litematica.hud.selected_mode");
            String modeName = mode == ToolMode.REBUILD ? orange + mode.getName() + rst : mode.getName();
            lines.add(String.format("%s [%s%d%s/%s%d%s]: %s%s%s", str, green, mode.ordinal() + 1, white,
                    green, ToolMode.values().length, white, green, modeName, rst));
        }
    }

    private void appendProjectHudText(List<String> lines, String green, String rst)
    {
        SchematicProject project = DataManager.getSchematicProjectsManager().getCurrentProject();
        lines.add(StringUtils.translate("litematica.hud.schematic_projects.project_name", green + project.getName() + rst));
        SchematicVersion version = project.getCurrentVersion();

        if (version != null)
        {
            lines.add(StringUtils.translate("litematica.hud.schematic_projects.current_version", green + version.getVersion() + rst, green + project.getVersionCount() + rst, green + version.getName() + rst));
            DATE.setTime(version.getTimeStamp());
            lines.add(StringUtils.translate("litematica.hud.schematic_projects.current_version_date", green + SIMPLE_DATE_FORMAT.format(DATE) + rst));
            BlockPos o = project.getOrigin();
            String str = String.format("%d, %d, %d", o.getX(), o.getY(), o.getZ());
            lines.add(StringUtils.translate("litematica.hud.schematic_projects.origin", green + str + rst));
        }
        else
        {
            lines.add(StringUtils.translate("litematica.hud.schematic_projects.no_versions"));
        }

        SelectionManager sm = DataManager.getSelectionManager();
        AreaSelection selection = sm.getCurrentSelection();

        if (selection != null && sm.getSelectionMode() == SelectionMode.NORMAL)
        {
            String subRegionName = selection.getCurrentSubRegionBoxName();
            if (subRegionName != null)
            {
                lines.add(StringUtils.translate("litematica.hud.area_selection.selected_sub_region", green + subRegionName + rst));
            }
        }

        String corners = green + Configs.Generic.SELECTION_CORNERS_MODE.getOptionListValue().getDisplayName() + rst;
        lines.add(StringUtils.translate("litematica.hud.area_selection.selection_corners_mode", corners));

        if (StatusInfoRenderer.getInstance().shouldRenderStatusInfoHud() == false)
        {
            lines.add(StringUtils.translate("litematica.hud.schematic_projects_mode"));
        }
    }

    private void appendAreaSelectionHudText(List<String> lines, ToolMode mode, String green, String orange, String rst)
    {
        SelectionManager sm = DataManager.getSelectionManager();
        AreaSelection selection = sm.getCurrentSelection();

        if (selection != null)
        {
            String name = green + selection.getName() + rst;
            String key = sm.getSelectionMode() == SelectionMode.NORMAL
                    ? "litematica.hud.area_selection.selected_area_normal"
                    : "litematica.hud.area_selection.selected_area_simple";
            lines.add(StringUtils.translate(key, name));

            BlockPos o = selection.getExplicitOrigin();
            String strOr;

            if (o == null)
            {
                o = selection.getEffectiveOrigin();
                strOr = StringUtils.translate("litematica.gui.label.origin.auto");
            }
            else
            {
                strOr = StringUtils.translate("litematica.gui.label.origin.manual");
            }

            int count = selection.getAllSubRegionBoxes().size();
            String str = String.format("%d, %d, %d %s[%s%s%s]", o.getX(), o.getY(), o.getZ(), rst, orange, strOr, rst);
            lines.add(StringUtils.translate("litematica.hud.area_selection.origin", green + str + rst) + " - " +
                      StringUtils.translate("litematica.hud.area_selection.box_count", green + count + rst));

            this.appendSelectedSubRegionBoxText(lines, selection, green, rst);
        }

        if (mode.getUsesBlockPrimary() && mode.getPrimaryBlock() != null)
        {
            lines.add(StringUtils.translate("litematica.tool_hud.block_1", this.getBlockString(mode.getPrimaryBlock())));
        }

        if (mode.getUsesBlockSecondary() && mode.getSecondaryBlock() != null)
        {
            lines.add(StringUtils.translate("litematica.tool_hud.block_2", this.getBlockString(mode.getSecondaryBlock())));
        }

        String corners = green + Configs.Generic.SELECTION_CORNERS_MODE.getOptionListValue().getDisplayName() + rst;
        lines.add(StringUtils.translate("litematica.hud.area_selection.selection_corners_mode", corners));
    }

    private void appendSelectedSubRegionBoxText(List<String> lines, AreaSelection selection, String green, String rst)
    {
        String subRegionName = selection.getCurrentSubRegionBoxName();
        Box box = selection.getSelectedSubRegionBox();

        if (subRegionName == null || box == null)
        {
            return;
        }

        lines.add(StringUtils.translate("litematica.hud.area_selection.selected_sub_region", green + subRegionName + rst));
        BlockPos p1 = box.getPos1();
        BlockPos p2 = box.getPos2();

        if (p1 != null && p2 != null)
        {
            BlockPos size = PositionUtils.getAreaSizeFromRelativeEndPositionAbs(p2.subtract(p1));
            String strDim = green + String.format("%dx%dx%d", size.getX(), size.getY(), size.getZ()) + rst;
            String strp1 = green + String.format("%d, %d, %d", p1.getX(), p1.getY(), p1.getZ()) + rst;
            String strp2 = green + String.format("%d, %d, %d", p2.getX(), p2.getY(), p2.getZ()) + rst;
            lines.add(StringUtils.translate("litematica.hud.area_selection.dimensions_position", strDim, strp1, strp2));
        }
    }

    private void appendSchematicPlacementHudText(List<String> lines, ToolMode mode, String green, String orange, String white, String rst)
    {
        String red = GuiBase.TXT_RED;
        String strYes = green + StringUtils.translate("litematica.label.yes") + rst;
        String strNo = red + StringUtils.translate("litematica.label.no") + rst;
        SchematicPlacement schematicPlacement = DataManager.getSchematicPlacementManager().getSelectedSchematicPlacement();

        if (schematicPlacement == null)
        {
            String strTmp = "<" + StringUtils.translate("litematica.label.none_lower") + ">";
            String str = StringUtils.translate("litematica.hud.schematic_placement.selected_placement");
            lines.add(String.format("%s: %s%s%s", str, white, strTmp, rst));
            return;
        }

        String str = StringUtils.translate("litematica.hud.schematic_placement.selected_placement");
        lines.add(String.format("%s: %s%s%s", str, green, schematicPlacement.getName(), rst));

        str = StringUtils.translate("litematica.hud.schematic_placement.sub_region_count");
        String strCount = String.format("%s: %s%d%s", str, green, schematicPlacement.getSubRegionCount(), rst);
        str = StringUtils.translate("litematica.hud.schematic_placement.sub_regions_modified");
        lines.add(strCount + String.format(" - %s: %s", str, schematicPlacement.isRegionPlacementModified() ? strYes : strNo));

        BlockPos or = schematicPlacement.getOrigin();
        lines.add(StringUtils.translate("litematica.hud.area_selection.origin", green + String.format("%d, %d, %d", or.getX(), or.getY(), or.getZ()) + rst));

        BlockState state = mode.getPrimaryBlock();
        ItemStack stack = this.mc.player.getMainHandStack();
        if (state != null && mode == ToolMode.REBUILD &&
            (stack.isEmpty() || EntityUtils.hasToolItemInHand(this.mc.player, Hand.MAIN_HAND)))
        {
            lines.add(StringUtils.translate("litematica.tool_hud.block_1", this.getBlockString(state)));
        }

        SubRegionPlacement placement = schematicPlacement.getSelectedSubRegionPlacement();
        if (placement != null)
        {
            str = StringUtils.translate("litematica.hud.schematic_placement.selected_sub_region");
            String str2 = StringUtils.translate("litematica.hud.schematic_placement.sub_region_modified");
            String strTmp = placement.isRegionPlacementModifiedFromDefault() ? strYes : strNo;
            lines.add(String.format("%s: %s%s%s - %s: %s", str, green, placement.getName(), rst, str2, strTmp));

            or = PositionUtils.getTransformedBlockPos(placement.getPos(), schematicPlacement.getMirror(), schematicPlacement.getRotation())
                    .add(schematicPlacement.getOrigin());
            lines.add(StringUtils.translate("litematica.hud.schematic_placement.sub_region_origin", green + String.format("%d, %d, %d", or.getX(), or.getY(), or.getZ()) + rst));
        }

        if (mode == ToolMode.PASTE_SCHEMATIC)
        {
            ReplaceBehavior replace = (ReplaceBehavior) Configs.Generic.PASTE_REPLACE_BEHAVIOR.getOptionListValue();
            String replaceColor = replace == ReplaceBehavior.NONE ? red : orange;
            lines.add(StringUtils.translate("litematica.hud.misc.schematic_paste.replace_mode", replaceColor + replace.getDisplayName() + rst));
            lines.add(StringUtils.translate("litematica.hud.misc.schematic_paste.data_restore_mode", Configs.Generic.PASTE_NBT_BEHAVIOR.getOptionListValue().getDisplayName()));
            lines.add(String.format("Ignore inventory contents: %s", Configs.Generic.PASTE_IGNORE_INVENTORY.getBooleanValue() ? strYes : strNo));
        }
    }

    protected String getBlockString(BlockState state)
    {
        String strBlock;

        String green = GuiBase.TXT_GREEN;
        String rst = GuiBase.TXT_RST;

        strBlock = green + state.getBlock().getName().getString() + rst;
        Direction facing = BlockUtils.getFirstPropertyFacingValue(state);

        if (facing != null)
        {
            String gold = GuiBase.TXT_GOLD;
            String strFacing = gold + facing.getName().toLowerCase() + rst;
            strBlock += " - " + StringUtils.translate("litematica.tool_hud.facing", strFacing);
        }

        return strBlock;
    }
}
