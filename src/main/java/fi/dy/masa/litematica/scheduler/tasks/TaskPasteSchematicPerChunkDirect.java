package fi.dy.masa.litematica.scheduler.tasks;

import com.google.common.collect.ArrayListMultimap;
import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.render.infohud.InfoHud;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.util.ReplaceBehavior;
import fi.dy.masa.litematica.util.SchematicPlacingUtils;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.util.InfoUtils;
import fi.dy.masa.malilib.util.LayerRange;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Util;
import net.minecraft.util.math.ChunkPos;

import java.util.ArrayList;
import java.util.Collection;

public class TaskPasteSchematicPerChunkDirect extends TaskPasteSchematicPerChunkBase
{
    private final ArrayListMultimap<ChunkPos, SchematicPlacement> placementsPerChunk = ArrayListMultimap.create();
    private boolean hadPermanentFailure;

    public TaskPasteSchematicPerChunkDirect(Collection<SchematicPlacement> placements, LayerRange range, boolean changedBlocksOnly)
    {
        super(placements, range, changedBlocksOnly);
    }

    public TaskPasteSchematicPerChunkDirect(Collection<SchematicPlacement> placements,
                                            LayerRange range,
                                            boolean changedBlocksOnly,
                                            ReplaceBehavior replaceBehavior)
    {
        super(placements, range, changedBlocksOnly, replaceBehavior);
    }

    @Override
    protected boolean includeEntityOnlyChunks()
    {
        return true;
    }

    @Override
    protected boolean canProcessChunk(ChunkPos pos)
    {
        return this.world != null &&
               this.world.getChunkManager().isChunkLoaded(pos.x, pos.z) &&
               this.areSurroundingChunksLoaded(pos, this.clientWorld, 1);
    }

    @Override
    public boolean canExecute()
    {
        return super.canExecute() &&
               this.mc.isIntegratedServerRunning() &&
               this.world != null && this.world.isClient == false;
    }

    @Override
    protected void onChunkAddedForHandling(ChunkPos pos, SchematicPlacement placement)
    {
        super.onChunkAddedForHandling(pos, placement);

        this.placementsPerChunk.put(pos, placement);
    }

    @Override
    public boolean execute()
    {
        // Nothing to do
        if (this.ignoreBlocks && this.ignoreEntities)
        {
            this.finished = true;
            return true;
        }

        MinecraftServer server = this.mc.getServer();

        if (server == null)
        {
            return false;
        }

        final long vanillaTickTime = server.lastTickLengths[server.getTicks() % 100];
        final long timeStart = Util.getMeasuringTimeNano();

        this.sortChunkList();

        for (int chunkIndex = 0; chunkIndex < this.pendingChunks.size(); ++chunkIndex)
        {
            long currentTime = Util.getMeasuringTimeNano();
            long elapsedTickTime = vanillaTickTime + (currentTime - timeStart);

            if (elapsedTickTime >= 60000000L)
            {
                break;
            }

            ChunkPos pos = this.pendingChunks.get(chunkIndex);

            if (this.canProcessChunk(pos) && this.processChunk(pos))
            {
                this.pendingChunks.remove(chunkIndex);
                --chunkIndex;
            }
        }

        if (this.pendingChunks.isEmpty())
        {
            this.finished = (this.hadPermanentFailure == false);
            return true;
        }

        this.updateInfoHudLines();

        return false;
    }

    @Override
    protected boolean processChunk(ChunkPos pos)
    {
        // New list to avoid CME
        ArrayList<SchematicPlacement> placements = new ArrayList<>(this.placementsPerChunk.get(pos));

        for (SchematicPlacement placement : placements)
        {
            boolean success = false;
            boolean threw = false;

            try
            {
                success = SchematicPlacingUtils.placeToWorldWithinChunk(
                        this.world, pos, placement, this.replace, false,
                        this.layerBoundsSnapshot, this.changedBlockOnly,
                        this.ignoreBlocks, this.ignoreEntities);
            }
            catch (RuntimeException e)
            {
                threw = true;
                Litematica.logger.error("Exception while pasting placement '{}' in chunk {}; marking permanent to avoid duplicate re-paste",
                                        placement.getName(), pos, e);
                this.hadPermanentFailure = true;
            }

            if (threw == false && success == false)
            {
                Litematica.logger.warn("Placement '{}' failed in chunk {}; marking permanent to avoid duplicate re-paste",
                                       placement.getName(), pos);
                this.hadPermanentFailure = true;
            }

            // Remove after one attempt so partial block/entity writes are never pasted twice.
            this.placementsPerChunk.remove(pos, placement);
        }

        return this.placementsPerChunk.containsKey(pos) == false;
    }

    @Override
    protected void onStop()
    {
        if (this.finished)
        {
            InfoUtils.showGuiOrActionBarMessage(MessageType.SUCCESS, "litematica.message.schematic_pasted");
        }
        else
        {
            InfoUtils.showGuiOrActionBarMessage(MessageType.ERROR, "litematica.message.error.schematic_paste_failed");
        }

        InfoHud.getInstance().removeInfoHudRenderer(this, false);

        super.onStop();
    }
}
