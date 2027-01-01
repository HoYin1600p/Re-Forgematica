package fi.dy.masa.litematica.util;

import com.google.common.collect.ImmutableList;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.render.infohud.InfoHud;
import fi.dy.masa.litematica.scheduler.TaskScheduler;
import fi.dy.masa.litematica.scheduler.tasks.TaskDeleteArea;
import fi.dy.masa.litematica.scheduler.tasks.TaskFillArea;
import fi.dy.masa.litematica.scheduler.tasks.TaskPasteSchematicPerChunkBase;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.selection.AreaSelection;
import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.litematica.tool.ToolMode;
import fi.dy.masa.litematica.tool.ToolModeData;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.interfaces.ICompletionListener;
import fi.dy.masa.malilib.util.InfoUtils;
import fi.dy.masa.malilib.util.LayerRange;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.world.World;

import javax.annotation.Nullable;

public class ToolUtils
{
    public static void fillSelectionVolumes(MinecraftClient mc, BlockState state, @Nullable BlockState stateToReplace)
    {
        if (mc.player != null && EntityUtils.isCreativeMode(mc.player))
        {
            final AreaSelection area = DataManager.getSelectionManager().getCurrentSelection();

            if (area == null)
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.message.error.no_area_selected");
                return;
            }

            if (area.getAllSubRegionBoxes().size() > 0)
            {
                Box currentBox = area.getSelectedSubRegionBox();
                final ImmutableList<Box> boxes = currentBox != null ? ImmutableList.of(currentBox) : ImmutableList.copyOf(area.getAllSubRegionBoxes());

                TaskFillArea task = new TaskFillArea(boxes, state, stateToReplace, false);
                int interval = Configs.Generic.COMMAND_TASK_INTERVAL.getIntegerValue();
                TaskScheduler.getServerInstanceIfExistsOrClient().scheduleTask(task, interval);

                InfoUtils.showGuiOrInGameMessage(MessageType.INFO, "litematica.message.scheduled_task_added");
            }
            else
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.message.error.empty_area_selection");
            }
        }
        else
        {
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.generic.creative_mode_only");
        }
    }

    public static void deleteSelectionVolumes(boolean removeEntities, MinecraftClient mc)
    {
        AreaSelection area = null;

        if (DataManager.getToolMode() == ToolMode.DELETE && ToolModeData.DELETE.getUsePlacement())
        {
            SchematicPlacement placement = DataManager.getSchematicPlacementManager().getSelectedSchematicPlacement();

            if (placement != null)
            {
                area = AreaSelection.fromPlacement(placement);
            }
        }
        else
        {
            area = DataManager.getSelectionManager().getCurrentSelection();
        }

        deleteSelectionVolumes(area, removeEntities, mc);
    }

    public static void deleteSelectionVolumes(@Nullable final AreaSelection area, boolean removeEntities, MinecraftClient mc)
    {
        deleteSelectionVolumes(area, removeEntities, null, mc);
    }

    public static boolean hasNonEmptyClampedBox(@Nullable AreaSelection area, @Nullable LayerRange range, @Nullable World world)
    {
        if (area == null || world == null || area.getAllSubRegionBoxes().isEmpty())
        {
            return false;
        }

        Box currentBox = area.getSelectedSubRegionBox();
        final ImmutableList<Box> boxes = currentBox != null ? ImmutableList.of(currentBox) : ImmutableList.copyOf(area.getAllSubRegionBoxes());
        final SchematicPlacementBounds.LayerBoundsSnapshot snapshot = TaskPasteSchematicPerChunkBase.snapshotLayerRange(range);
        final int worldMinY = world.getBottomY();
        final int worldMaxY = world.getTopY() - 1;

        for (Box box : boxes)
        {
            if (box != null && box.getPos1() != null && box.getPos2() != null)
            {
                SchematicPlacementBounds.ClampedBox clamped = SchematicPlacementBounds.intersect(
                        box.getPos1().getX(), box.getPos1().getY(), box.getPos1().getZ(),
                        box.getPos2().getX(), box.getPos2().getY(), box.getPos2().getZ(),
                        worldMinY, worldMaxY, snapshot);

                if (clamped.isEmpty() == false)
                {
                    return true;
                }
            }
        }

        return false;
    }

    public static void deleteSelectionVolumes(@Nullable final AreaSelection area, boolean removeEntities,
            @Nullable ICompletionListener listener, MinecraftClient mc)
    {
        deleteSelectionVolumes(area, removeEntities, null, listener, mc);
    }

    public static void deleteSelectionVolumes(@Nullable final AreaSelection area, boolean removeEntities,
            @Nullable LayerRange range, @Nullable ICompletionListener listener, MinecraftClient mc)
    {
        if (mc.player != null && EntityUtils.isCreativeMode(mc.player))
        {
            if (area == null)
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.message.error.no_area_selected");
                return;
            }

            if (area.getAllSubRegionBoxes().size() > 0)
            {
                Box currentBox = area.getSelectedSubRegionBox();
                final ImmutableList<Box> boxes = currentBox != null ? ImmutableList.of(currentBox) : ImmutableList.copyOf(area.getAllSubRegionBoxes());

                if (hasNonEmptyClampedBox(area, range, mc.world) == false)
                {
                    InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "Selection is outside the current layer range or world height");
                    return;
                }

                TaskDeleteArea task = new TaskDeleteArea(boxes, removeEntities, range);

                if (task.hasPendingChunks() == false)
                {
                    InfoHud.getInstance().removeInfoHudRenderer(task, false);
                    InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "Selection is outside the current layer range or world height");
                    return;
                }

                if (listener != null)
                {
                    task.setCompletionListener(listener);
                }

                int interval = Configs.Generic.COMMAND_TASK_INTERVAL.getIntegerValue();
                TaskScheduler.getServerInstanceIfExistsOrClient().scheduleTask(task, interval);

                InfoUtils.showGuiOrInGameMessage(MessageType.INFO, "litematica.message.scheduled_task_added");
            }
            else
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.message.error.empty_area_selection");
            }
        }
        else
        {
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.generic.creative_mode_only");
        }
    }
}
