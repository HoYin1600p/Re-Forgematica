package fi.dy.masa.litematica.scheduler.tasks;

import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.util.InfoUtils;
import fi.dy.masa.malilib.util.LayerRange;
import net.minecraft.block.Blocks;

import javax.annotation.Nullable;
import java.util.List;

public class TaskDeleteArea extends TaskFillArea
{
    public TaskDeleteArea(List<Box> boxes, boolean removeEntities)
    {
        this(boxes, removeEntities, null);
    }

    public TaskDeleteArea(List<Box> boxes, boolean removeEntities, @Nullable LayerRange range)
    {
        super(boxes, Blocks.AIR.getDefaultState(), null, removeEntities, "litematica.gui.label.task_name.delete", range);
    }

    @Override
    protected void printCompletionMessage()
    {
        if (this.finished)
        {
            if (this.printCompletionMessage)
            {
                InfoUtils.showGuiMessage(MessageType.SUCCESS, "litematica.message.area_cleared");
            }
        }
        else
        {
            InfoUtils.showGuiMessage(MessageType.ERROR, "litematica.message.error.area_deletion_aborted");
        }
    }
}
