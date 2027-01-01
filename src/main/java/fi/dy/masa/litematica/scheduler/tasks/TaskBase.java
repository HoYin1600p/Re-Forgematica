package fi.dy.masa.litematica.scheduler.tasks;

import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.render.infohud.IInfoHudRenderer;
import fi.dy.masa.litematica.render.infohud.RenderPhase;
import fi.dy.masa.litematica.scheduler.ITask;
import fi.dy.masa.litematica.scheduler.TaskTimer;
import fi.dy.masa.litematica.util.NetworkServerStorageScope;
import fi.dy.masa.litematica.util.PositionUtils;
import fi.dy.masa.litematica.util.WorldUtils;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.interfaces.ICompletionListener;
import fi.dy.masa.malilib.util.StringUtils;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

public abstract class TaskBase implements ITask, IInfoHudRenderer
{
    protected volatile List<String> infoHudLines = Collections.emptyList();
    protected final MinecraftClient mc;
    protected String name = "";
    private final long startServerJoinGeneration;
    private final AtomicLong lifecycleGeneration = new AtomicLong();
    private TaskTimer timer = new TaskTimer(1);
    @Nullable private ICompletionListener completionListener;
    private volatile boolean cancelled;
    protected boolean finished;
    protected boolean printCompletionMessage = true;

    protected TaskBase()
    {
        this.mc = MinecraftClient.getInstance();
        this.startServerJoinGeneration = NetworkServerStorageScope.getServerJoinGeneration();
    }

    @Override
    public TaskTimer getTimer()
    {
        return this.timer;
    }

    @Override
    public String getDisplayName()
    {
        return this.name;
    }

    @Override
    public void createTimer(int interval)
    {
        this.timer = new TaskTimer(interval);
    }

    public void disableCompletionMessage()
    {
        this.printCompletionMessage = false;
    }

    public void setCompletionListener(@Nullable ICompletionListener listener)
    {
        this.completionListener = listener;
    }

    @Override
    public boolean canExecute()
    {
        return this.mc != null && this.mc.world != null && this.mc.player != null;
    }

    @Override
    public boolean shouldRemove()
    {
        return this.canExecute() == false;
    }

    @Override
    public void init()
    {
    }

    public boolean isCancelled()
    {
        return this.cancelled;
    }

    public void markCancelled()
    {
        this.cancelled = true;
        this.finished = false;
    }

    public void clearCancelled()
    {
        this.cancelled = false;
        this.lifecycleGeneration.incrementAndGet();
    }

    protected boolean isTaskWorldValid()
    {
        return true;
    }

    @Override
    public void stop()
    {
        this.notifyListener();
    }

    protected void notifyListener()
    {
        final ICompletionListener listener = this.completionListener;

        if (listener != null && this.mc != null)
        {
            final boolean wasFinished = this.finished && this.cancelled == false;
            final boolean worldValidAtSchedule = this.isTaskWorldValid();
            final long scheduledGeneration = NetworkServerStorageScope.getServerJoinGeneration();
            final long scheduledLifecycle = this.lifecycleGeneration.get();

            this.mc.execute(() ->
            {
                if (this.lifecycleGeneration.get() != scheduledLifecycle)
                {
                    return;
                }

                long currentGeneration = NetworkServerStorageScope.getServerJoinGeneration();

                if (wasFinished &&
                    this.cancelled == false &&
                    worldValidAtSchedule &&
                    this.isTaskWorldValid() &&
                    this.mc.world != null &&
                    this.mc.player != null &&
                    currentGeneration == this.startServerJoinGeneration &&
                    currentGeneration == scheduledGeneration)
                {
                    listener.onTaskCompleted();
                }
                else
                {
                    listener.onTaskAborted();
                }
            });
        }
    }

    protected boolean areSurroundingChunksLoaded(ChunkPos pos, ClientWorld world, int radius)
    {
        if (world == null || pos == null)
        {
            return false;
        }

        if (radius <= 0)
        {
            return WorldUtils.isClientChunkLoaded(world, pos.x, pos.z);
        }

        int chunkX = pos.x;
        int chunkZ = pos.z;

        for (int cx = chunkX - radius; cx <= chunkX + radius; ++cx)
        {
            for (int cz = chunkZ - radius; cz <= chunkZ + radius; ++cz)
            {
                if (WorldUtils.isClientChunkLoaded(world, cx, cz) == false)
                {
                    return false;
                }
            }
        }

        return true;
    }

    protected void updateInfoHudLinesPendingChunks(Collection<ChunkPos> pendingChunks)
    {
        if (pendingChunks == null || pendingChunks.isEmpty())
        {
            this.infoHudLines = Collections.emptyList();
            return;
        }

        List<ChunkPos> list = new ArrayList<>(pendingChunks);

        if (this.mc != null && this.mc.player != null)
        {
            PositionUtils.ChunkPosComparator comparator = new PositionUtils.ChunkPosComparator()
                    .setReferencePosition(new BlockPos(this.mc.player.getPos()))
                    .setClosestFirst(true);
            list.sort(comparator);
        }

        List<String> lines = new ArrayList<>();
        String pre = GuiBase.TXT_WHITE + GuiBase.TXT_BOLD;
        String title = StringUtils.translate("litematica.gui.label.task.title.remaining_chunks", this.getDisplayName(), pendingChunks.size());
        lines.add(String.format("%s%s%s", pre, title, GuiBase.TXT_RST));

        int maxLines = Math.min(list.size(), Configs.InfoOverlays.INFO_HUD_MAX_LINES.getIntegerValue());

        for (int i = 0; i < maxLines; ++i)
        {
            ChunkPos pos = list.get(i);
            lines.add(String.format("cx: %5d, cz: %5d (x: %d, z: %d)", pos.x, pos.z, pos.x << 4, pos.z << 4));
        }

        this.infoHudLines = List.copyOf(lines);
    }

    @Override
    public boolean getShouldRenderText(RenderPhase phase)
    {
        return phase == RenderPhase.POST;
    }

    @Override
    public List<String> getText(RenderPhase phase)
    {
        return this.infoHudLines;
    }
}
