package fi.dy.masa.litematica.scheduler.tasks;

import com.google.common.collect.Queues;
import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.render.infohud.InfoHud;
import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.litematica.util.EntityUtils;
import fi.dy.masa.litematica.util.NetworkServerStorageScope;
import fi.dy.masa.litematica.util.SchematicPlacementBounds;
import fi.dy.masa.litematica.util.WorldUtils;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.util.InfoUtils;
import fi.dy.masa.malilib.util.IntBoundingBox;
import fi.dy.masa.malilib.util.LayerMode;
import fi.dy.masa.malilib.util.LayerRange;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.command.argument.BlockArgumentParser;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.inventory.Inventory;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.function.BiConsumer;

public class TaskFillArea extends TaskProcessChunkMultiPhase
{
    protected final Queue<String> queuedCommands = Queues.newArrayDeque();
    protected final BlockState fillState;
    @Nullable protected final BlockState replaceState;
    protected final String fillCommand;
    protected final String blockString;
    protected final int maxBoxVolume;
    protected final boolean removeEntities;
    protected final boolean useWorldEdit;
    protected final SchematicPlacementBounds.LayerBoundsSnapshot layerBoundsSnapshot;
    private final long startServerJoinGeneration;
    private boolean worldEditNeighborsDisabled;
    private boolean hadPermanentFailure;

    public TaskFillArea(List<Box> boxes, BlockState fillState, @Nullable BlockState replaceState, boolean removeEntities)
    {
        this(boxes, fillState, replaceState, removeEntities, "litematica.gui.label.task_name.fill", null);
    }

    public TaskFillArea(List<Box> boxes, BlockState fillState, @Nullable BlockState replaceState, boolean removeEntities, @Nullable LayerRange range)
    {
        this(boxes, fillState, replaceState, removeEntities, "litematica.gui.label.task_name.fill", range);
    }

    protected TaskFillArea(List<Box> boxes, BlockState fillState, @Nullable BlockState replaceState, boolean removeEntities, String nameOnHud)
    {
        this(boxes, fillState, replaceState, removeEntities, nameOnHud, null);
    }

    protected TaskFillArea(List<Box> boxes, BlockState fillState, @Nullable BlockState replaceState, boolean removeEntities, String nameOnHud, @Nullable LayerRange range)
    {
        super(nameOnHud);

        this.fillState = fillState;
        this.replaceState = replaceState;
        this.removeEntities = removeEntities;
        this.maxBoxVolume = Configs.Generic.COMMAND_FILL_MAX_VOLUME.getIntegerValue();
        this.maxCommandsPerTick = Configs.Generic.COMMAND_LIMIT.getIntegerValue();
        this.fillCommand = Configs.Generic.COMMAND_NAME_FILL.getStringValue();
        this.useWorldEdit = Configs.Generic.COMMAND_USE_WORLDEDIT.getBooleanValue();
        this.startServerJoinGeneration = NetworkServerStorageScope.getServerJoinGeneration();

        LayerRange frozenRange = TaskPasteSchematicPerChunkBase.copyLayerRange(range);
        this.layerBoundsSnapshot = TaskPasteSchematicPerChunkBase.snapshotLayerRange(frozenRange);

        String blockString = BlockArgumentParser.stringifyBlockState(fillState);

        if (replaceState != null)
        {
            blockString += " replace " + BlockArgumentParser.stringifyBlockState(replaceState);
        }

        this.blockString = blockString;
        this.processBoxBlocksTask = this::sendQueuedCommands;

        if (Configs.Generic.COMMAND_FILL_NO_CHUNK_CLAMP.getBooleanValue())
        {
            this.addNonChunkClampedBoxes(boxes, frozenRange);
        }
        else
        {
            this.addPerChunkBoxes(boxes, frozenRange);
        }
    }

    public boolean hasPendingChunks()
    {
        return this.pendingChunks.isEmpty() == false;
    }

    @Override
    public boolean canExecute()
    {
        return super.canExecute() && this.blockString != null;
    }

    @Override
    protected boolean canProcessChunk(ChunkPos pos)
    {
        return this.areSurroundingChunksLoaded(pos, this.clientWorld, 0);
    }

    @Override
    public void init()
    {
        super.init();

        if (this.pendingChunks.isEmpty() == false && this.useWorldEdit && this.mc.player != null)
        {
            this.mc.player.sendChatMessage("//perf neighbors off");
            this.worldEditNeighborsDisabled = true;
        }
    }

    @Override
    public boolean execute()
    {
        boolean done = this.executeMultiPhase();

        if (done && this.hadPermanentFailure)
        {
            this.finished = false;
        }

        return done;
    }

    @Override
    protected void onNextChunkFetched(ChunkPos pos)
    {
        if (this.isClientWorld)
        {
            this.queueCommandsForBoxesInChunk(pos);
        }
        else
        {
            this.directFillBoxesInChunk(pos);
        }
    }

    protected void addNonChunkClampedBoxes(Collection<Box> allBoxes)
    {
        this.addNonChunkClampedBoxes(allBoxes, new LayerRange(null));
    }

    protected void addNonChunkClampedBoxes(Collection<Box> allBoxes, LayerRange range)
    {
        this.boxesInChunks.clear();
        this.pendingChunks.clear();

        if (range.getLayerMode() == LayerMode.ALL)
        {
            addBoxes(allBoxes, this::clampToWorldHeightAndAddBox);
        }
        else
        {
            getLayerRangeClampedBoxes(allBoxes, range, this::clampToWorldHeightAndAddBox);
        }

        this.pendingChunks.addAll(this.boxesInChunks.keySet());

        this.sortChunkList();
    }

    protected static void addBoxes(Collection<Box> boxes, BiConsumer<ChunkPos, IntBoundingBox> consumer)
    {
        for (Box box : boxes)
        {
            int boxMinX = Math.min(box.getPos1().getX(), box.getPos2().getX());
            int boxMinY = Math.min(box.getPos1().getY(), box.getPos2().getY());
            int boxMinZ = Math.min(box.getPos1().getZ(), box.getPos2().getZ());
            int boxMaxX = Math.max(box.getPos1().getX(), box.getPos2().getX());
            int boxMaxY = Math.max(box.getPos1().getY(), box.getPos2().getY());
            int boxMaxZ = Math.max(box.getPos1().getZ(), box.getPos2().getZ());

            consumer.accept(new ChunkPos(boxMinX >> 4, boxMinZ >> 4), new IntBoundingBox(boxMinX, boxMinY, boxMinZ, boxMaxX, boxMaxY, boxMaxZ));
        }
    }

    protected static void getLayerRangeClampedBoxes(Collection<Box> boxes,
                                                    LayerRange range,
                                                    BiConsumer<ChunkPos, IntBoundingBox> consumer)
    {
        if (range.getLayerMin() > range.getLayerMax())
        {
            return;
        }

        for (Box box : boxes)
        {
            final int rangeMin = range.getLayerMin();
            final int rangeMax = range.getLayerMax();
            int boxMinX = Math.min(box.getPos1().getX(), box.getPos2().getX());
            int boxMinY = Math.min(box.getPos1().getY(), box.getPos2().getY());
            int boxMinZ = Math.min(box.getPos1().getZ(), box.getPos2().getZ());
            int boxMaxX = Math.max(box.getPos1().getX(), box.getPos2().getX());
            int boxMaxY = Math.max(box.getPos1().getY(), box.getPos2().getY());
            int boxMaxZ = Math.max(box.getPos1().getZ(), box.getPos2().getZ());

            switch (range.getAxis())
            {
                case X:
                    if (rangeMax < boxMinX || rangeMin > boxMaxX) { continue; }
                    boxMinX = Math.max(boxMinX, rangeMin);
                    boxMaxX = Math.min(boxMaxX, rangeMax);
                    break;
                case Y:
                    if (rangeMax < boxMinY || rangeMin > boxMaxY) { continue; }
                    boxMinY = Math.max(boxMinY, rangeMin);
                    boxMaxY = Math.min(boxMaxY, rangeMax);
                    break;
                case Z:
                    if (rangeMax < boxMinZ || rangeMin > boxMaxZ) { continue; }
                    boxMinZ = Math.max(boxMinZ, rangeMin);
                    boxMaxZ = Math.min(boxMaxZ, rangeMax);
                    break;
            }

            consumer.accept(new ChunkPos(boxMinX >> 4, boxMinZ >> 4), new IntBoundingBox(boxMinX, boxMinY, boxMinZ, boxMaxX, boxMaxY, boxMaxZ));
        }
    }

    protected void queueCommandsForBoxesInChunk(ChunkPos pos)
    {
        for (IntBoundingBox box : this.getBoxesInChunk(pos))
        {
            this.queueFillCommandsForBox(box, this.removeEntities);
        }

        // Use this phase to send the queued commands
        this.phase = TaskPhase.PROCESS_BOX_BLOCKS;
    }

    protected boolean directFillBoxesInChunk(ChunkPos pos)
    {
        boolean allSuccess = true;

        for (IntBoundingBox box : this.getBoxesInChunk(pos))
        {
            if (this.fillBoxDirect(box, this.removeEntities) == false)
            {
                allSuccess = false;
            }
        }

        if (allSuccess == false)
        {
            this.hadPermanentFailure = true;
        }

        this.finishProcessingChunk(pos);
        return allSuccess;
    }

    protected void sendQueuedCommands()
    {
        while (this.sentCommandsThisTick < this.maxCommandsPerTick &&
               this.queuedCommands.isEmpty() == false)
        {
            this.sendCommand(this.queuedCommands.poll(), this.mc.player);
        }

        if (this.queuedCommands.isEmpty())
        {
            this.finishProcessingChunk(this.currentChunkPos);
        }
    }

    protected boolean fillBoxDirect(IntBoundingBox box, boolean removeEntities)
    {
        if (this.world == null)
        {
            return false;
        }

        SchematicPlacementBounds.ClampedBox clamped = SchematicPlacementBounds.intersect(
                box.minX, box.minY, box.minZ,
                box.maxX, box.maxY, box.maxZ,
                this.world.getBottomY(), this.world.getTopY() - 1,
                this.layerBoundsSnapshot);

        if (clamped.isEmpty())
        {
            return true;
        }

        if (removeEntities)
        {
            net.minecraft.util.math.Box aabb = new net.minecraft.util.math.Box(
                    clamped.minX, clamped.minY, clamped.minZ,
                    clamped.maxX + 1, clamped.maxY + 1, clamped.maxZ + 1);
            List<Entity> entities = this.world.getOtherEntities(this.mc.player, aabb, EntityUtils.NOT_PLAYER);
            final boolean restricted = this.layerBoundsSnapshot != null && this.layerBoundsSnapshot.isUnrestricted() == false;

            for (Entity entity : entities)
            {
                if ((entity instanceof PlayerEntity) == false &&
                    (restricted == false ||
                     SchematicPlacementBounds.isEntityInLayerAxis(entity.getX(), entity.getY(), entity.getZ(), this.layerBoundsSnapshot)))
                {
                    entity.discard();
                }
            }
        }

        boolean allSuccess = true;
        boolean prevPrevent = WorldUtils.shouldPreventBlockUpdates(this.world);

        try
        {
            WorldUtils.setShouldPreventBlockUpdates(this.world, true);

            final int worldBottomY = this.world.getBottomY();
            final int worldTopY = this.world.getTopY();
            BlockState barrier = Blocks.BARRIER.getDefaultState();
            BlockPos.Mutable posMutable = new BlockPos.Mutable();

            for (int z = clamped.minZ; z <= clamped.maxZ; ++z)
            {
                for (int x = clamped.minX; x <= clamped.maxX; ++x)
                {
                    for (int y = clamped.maxY; y >= clamped.minY; --y)
                    {
                        posMutable.set(x, y, z);
                        BlockState oldState = this.world.getBlockState(posMutable);

                        if ((this.replaceState == null && oldState != this.fillState) || oldState == this.replaceState)
                        {
                            boolean inWorldHeight = y >= worldBottomY && y < worldTopY;
                            BlockEntity te = this.world.getBlockEntity(posMutable);
                            NbtCompound oldTeNbt = null;
                            boolean replacedWithBarrier = false;

                            if (te != null)
                            {
                                try
                                {
                                    oldTeNbt = te.createNbt();
                                }
                                catch (Exception e)
                                {
                                    Litematica.logger.error("Failed to snapshot existing BlockEntity data for {} @ {}; aborting fill at this position to preserve data", oldState, posMutable, e);
                                    allSuccess = false;
                                    continue;
                                }

                                boolean wasInventory = te instanceof Inventory;

                                try
                                {
                                    if (wasInventory)
                                    {
                                        ((Inventory) te).clear();
                                    }

                                    boolean barrierOk = this.world.setBlockState(posMutable, barrier, 0x32);
                                    BlockState afterBarrier = this.world.getBlockState(posMutable);

                                    if (SchematicPlacementBounds.isBlockWriteFailure(barrierOk, barrier.isAir(), afterBarrier.isAir(), inWorldHeight, afterBarrier == barrier))
                                    {
                                        if (wasInventory && oldTeNbt != null)
                                        {
                                            restoreBlockEntityNbt(te, posMutable, oldTeNbt);
                                        }

                                        Litematica.logger.error("Failed to clear existing BlockEntity {} @ {} with barrier", oldState, posMutable);
                                        allSuccess = false;
                                        continue;
                                    }

                                    replacedWithBarrier = true;
                                }
                                catch (Exception e)
                                {
                                    Litematica.logger.error("Exception while clearing existing BlockEntity {} @ {}; attempting rollback", oldState, posMutable, e);
                                    restorePreviousBlockAndEntity(this.world, posMutable.toImmutable(), oldState, oldTeNbt);
                                    allSuccess = false;
                                    continue;
                                }
                            }

                            try
                            {
                                boolean setOk = this.world.setBlockState(posMutable, this.fillState, 0x32);
                                BlockState resultingState = this.world.getBlockState(posMutable);

                                if (SchematicPlacementBounds.isBlockWriteFailure(setOk, this.fillState.isAir(), resultingState.isAir(), inWorldHeight, resultingState == this.fillState))
                                {
                                    Litematica.logger.error("Failed to fill block state {} @ {}", this.fillState, posMutable);
                                    allSuccess = false;

                                    if (replacedWithBarrier)
                                    {
                                        restorePreviousBlockAndEntity(this.world, posMutable.toImmutable(), oldState, oldTeNbt);
                                    }
                                }
                            }
                            catch (Exception e)
                            {
                                Litematica.logger.error("Exception while filling block state {} @ {}; attempting rollback", this.fillState, posMutable, e);
                                allSuccess = false;

                                if (replacedWithBarrier)
                                {
                                    restorePreviousBlockAndEntity(this.world, posMutable.toImmutable(), oldState, oldTeNbt);
                                }
                            }
                        }
                    }
                }
            }
        }
        finally
        {
            WorldUtils.setShouldPreventBlockUpdates(this.world, prevPrevent);
        }

        return allSuccess;
    }

    private static void restoreBlockEntityNbt(BlockEntity te, BlockPos pos, NbtCompound oldTeNbt)
    {
        try
        {
            NbtCompound tag = oldTeNbt.copy();
            tag.putInt("x", pos.getX());
            tag.putInt("y", pos.getY());
            tag.putInt("z", pos.getZ());
            te.readNbt(tag);
        }
        catch (Exception e)
        {
            Litematica.logger.error("Failed to restore BlockEntity data @ {} during fill rollback", pos, e);
        }
    }

    private static void restorePreviousBlockAndEntity(net.minecraft.world.World world, BlockPos pos, BlockState oldState, @Nullable NbtCompound oldTeNbt)
    {
        try
        {
            BlockEntity existing = world.getBlockEntity(pos);

            if (existing instanceof Inventory)
            {
                try
                {
                    ((Inventory) existing).clear();
                }
                catch (Exception e)
                {
                    Litematica.logger.warn("Failed to clear partial Inventory @ {} during fill rollback; continuing state restore", pos, e);
                }
            }

            if (world.getBlockState(pos) == oldState && oldTeNbt != null)
            {
                world.setBlockState(pos, Blocks.BARRIER.getDefaultState(), 0x34);
            }

            world.setBlockState(pos, oldState, 0x32);

            if (oldTeNbt != null && world.getBlockState(pos) == oldState)
            {
                BlockEntity restored = world.getBlockEntity(pos);

                if (restored != null)
                {
                    restoreBlockEntityNbt(restored, pos, oldTeNbt);
                }
            }
        }
        catch (Exception e)
        {
            Litematica.logger.error("Failed to restore previous block {} @ {} after failed fill", oldState, pos, e);
        }
    }

    protected void queueFillCommandsForBox(IntBoundingBox box, boolean removeEntities)
    {
        if (this.world == null)
        {
            return;
        }

        SchematicPlacementBounds.ClampedBox clamped = SchematicPlacementBounds.intersect(
                box.minX, box.minY, box.minZ,
                box.maxX, box.maxY, box.maxZ,
                this.world.getBottomY(), this.world.getTopY() - 1,
                this.layerBoundsSnapshot);

        if (clamped.isEmpty())
        {
            return;
        }

        // Plan and validate all fill boxes BEFORE queuing any entity kill commands.
        List<SchematicPlacementBounds.ClampedBox> plannedBoxes = this.useWorldEdit
                ? Collections.singletonList(clamped)
                : SchematicPlacementBounds.splitBoxToMaxVolume(clamped, this.maxBoxVolume);

        if (plannedBoxes.isEmpty())
        {
            Litematica.logger.error("Failed to plan fill boxes for {} with maxBoxVolume={}", clamped, this.maxBoxVolume);
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "Error: Could not split fill volume safely (maxBoxVolume=" + this.maxBoxVolume + ")");
            this.hadPermanentFailure = true;
            return;
        }

        if (removeEntities)
        {
            net.minecraft.util.math.Box aabb = new net.minecraft.util.math.Box(
                    clamped.minX, clamped.minY, clamped.minZ,
                    clamped.maxX + 1, clamped.maxY + 1, clamped.maxZ + 1);
            List<Entity> entities = this.world.getOtherEntities(this.mc.player, aabb, EntityUtils.NOT_PLAYER);

            if (entities.size() > 0)
            {
                if (this.layerBoundsSnapshot != null && this.layerBoundsSnapshot.isUnrestricted() == false)
                {
                    for (Entity entity : entities)
                    {
                        if ((entity instanceof PlayerEntity) == false &&
                            SchematicPlacementBounds.isEntityInLayerAxis(entity.getX(), entity.getY(), entity.getZ(), this.layerBoundsSnapshot))
                        {
                            this.queuedCommands.offer("kill " + entity.getUuidAsString());
                        }
                    }
                }
                else
                {
                    int dx = SchematicPlacementBounds.selectorDelta(clamped.minX, clamped.maxX);
                    int dy = SchematicPlacementBounds.selectorDelta(clamped.minY, clamped.maxY);
                    int dz = SchematicPlacementBounds.selectorDelta(clamped.minZ, clamped.maxZ);
                    String killCmd = String.format("kill @e[type=!player,x=%d,y=%d,z=%d,dx=%d,dy=%d,dz=%d]",
                            clamped.minX, clamped.minY, clamped.minZ, dx, dy, dz);

                    this.queuedCommands.offer(killCmd);
                }
            }
        }

        for (SchematicPlacementBounds.ClampedBox fillBox : plannedBoxes)
        {
            this.queueFillCommandForBox(fillBox.minX, fillBox.minY, fillBox.minZ, fillBox.maxX, fillBox.maxY, fillBox.maxZ);
        }
    }

    protected void queueFillCommandForBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ)
    {
        if (this.useWorldEdit)
        {
            this.queuedCommands.offer(String.format("//pos1 %d,%d,%d", minX, minY, minZ));
            this.queuedCommands.offer(String.format("//pos2 %d,%d,%d", maxX, maxY, maxZ));
            this.queuedCommands.offer("//set " + this.blockString);
        }
        else
        {
            String fillCmd = String.format("%s %d %d %d %d %d %d %s", this.fillCommand,
                                           minX, minY, minZ, maxX, maxY, maxZ, this.blockString);
            this.queuedCommands.offer(fillCmd);
        }
    }

    @Override
    protected void onStop()
    {
        this.printCompletionMessage();

        if (this.mc.player != null &&
            NetworkServerStorageScope.getServerJoinGeneration() == this.startServerJoinGeneration)
        {
            if (this.worldEditNeighborsDisabled)
            {
                this.mc.player.sendChatMessage("//perf neighbors on");
                this.worldEditNeighborsDisabled = false;
            }

            if (this.shouldEnableFeedback)
            {
                this.mc.player.sendChatMessage("/gamerule sendCommandFeedback true");
            }
        }

        DataManager.removeChatListener(this.gameRuleListener);
        InfoHud.getInstance().removeInfoHudRenderer(this, false);

        super.onStop();
    }

    protected void printCompletionMessage()
    {
        if (this.finished)
        {
            if (this.printCompletionMessage)
            {
                InfoUtils.showGuiMessage(MessageType.SUCCESS, "litematica.message.area_filled");
            }
        }
        else
        {
            InfoUtils.showGuiMessage(MessageType.ERROR, "litematica.message.area_fill_fail");
        }
    }
}
