package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.litematica.schematic.LitematicaSchematic.EntityInfo;
import fi.dy.masa.litematica.schematic.container.LitematicaBlockStateContainer;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement;
import fi.dy.masa.malilib.util.IntBoundingBox;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.Material;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.painting.PaintingEntity;
import net.minecraft.fluid.Fluid;
import net.minecraft.inventory.Inventory;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.*;
import net.minecraft.util.math.Direction.AxisDirection;
import net.minecraft.world.World;
import net.minecraft.world.tick.OrderedTick;
import net.minecraft.world.tick.WorldTickScheduler;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class SchematicPlacingUtils
{
    public static boolean placeToWorldWithinChunk(World world,
                                                  ChunkPos chunkPos,
                                                  SchematicPlacement schematicPlacement,
                                                  ReplaceBehavior replace,
                                                  boolean notifyNeighbors)
    {
        return placeToWorldWithinChunk(world, chunkPos, schematicPlacement, replace, notifyNeighbors,
                                       null, false, false, false);
    }

    public static boolean placeToWorldWithinChunk(World world,
                                                  ChunkPos chunkPos,
                                                  SchematicPlacement schematicPlacement,
                                                  ReplaceBehavior replace,
                                                  boolean notifyNeighbors,
                                                  @Nullable SchematicPlacementBounds.LayerBoundsSnapshot layerBoundsSnapshot,
                                                  boolean changedBlocksOnly,
                                                  boolean ignoreBlocks,
                                                  boolean ignoreEntities)
    {
        if (ignoreBlocks && ignoreEntities)
        {
            return true;
        }

        LitematicaSchematic schematic = schematicPlacement.getSchematic();
        Set<String> regionsTouchingChunk = schematicPlacement.getRegionsTouchingChunk(chunkPos.x, chunkPos.z);
        BlockPos origin = schematicPlacement.getOrigin();
        boolean allSuccess = true;
        boolean prevPrevent = WorldUtils.shouldPreventBlockUpdates(world);

        try
        {
            if (notifyNeighbors == false)
            {
                WorldUtils.setShouldPreventBlockUpdates(world, true);
            }

            if (ignoreBlocks == false)
            {
                for (String regionName : regionsTouchingChunk)
                {
                    LitematicaBlockStateContainer container = schematic.getSubRegionContainer(regionName);

                    if (container == null)
                    {
                        allSuccess = false;
                        continue;
                    }

                    SubRegionPlacement placement = schematicPlacement.getRelativeSubRegionPlacement(regionName);

                    if (placement != null && placement.isEnabled())
                    {
                        IntBoundingBox bounds = schematicPlacement.getBoxWithinChunkForRegion(regionName, chunkPos.x, chunkPos.z);

                        if (bounds == null)
                        {
                            allSuccess = false;
                            Litematica.logger.warn("Invalid/missing schematic data in schematic '{}' for sub-region '{}'", schematic.getMetadata().getName(), regionName);
                            continue;
                        }

                        SchematicPlacementBounds.ClampedBox clamped = SchematicPlacementBounds.intersect(
                                bounds.minX, bounds.minY, bounds.minZ,
                                bounds.maxX, bounds.maxY, bounds.maxZ,
                                world.getBottomY(), world.getTopY() - 1,
                                layerBoundsSnapshot);

                        if (clamped.isEmpty() == false)
                        {
                            Map<BlockPos, NbtCompound> blockEntityMap = schematic.getBlockEntityMapForRegion(regionName);
                            Map<BlockPos, OrderedTick<Block>> scheduledBlockTicks = schematic.getScheduledBlockTicksForRegion(regionName);
                            Map<BlockPos, OrderedTick<Fluid>> scheduledFluidTicks = schematic.getScheduledFluidTicksForRegion(regionName);

                            if (placeBlocksWithinChunk(new ChunkBlockPlacementContext(
                                    world, chunkPos, regionName, schematicPlacement)
                                    .withRegionData(container, blockEntityMap, origin, placement)
                                    .withScheduledTicks(scheduledBlockTicks, scheduledFluidTicks)
                                    .withOptions(replace, notifyNeighbors, layerBoundsSnapshot, changedBlocksOnly)) == false)
                            {
                                allSuccess = false;
                                Litematica.logger.warn("Invalid/missing schematic data in schematic '{}' for sub-region '{}'", schematic.getMetadata().getName(), regionName);
                            }
                        }
                    }
                }
            }

            if (ignoreEntities == false && schematicPlacement.ignoreEntities() == false)
            {
                for (Map.Entry<String, SubRegionPlacement> entry : schematicPlacement.getEnabledRelativeSubRegionPlacements().entrySet())
                {
                    SubRegionPlacement placement = entry.getValue();

                    if (placement != null && placement.ignoreEntities() == false)
                    {
                        List<EntityInfo> entityList = schematic.getEntityListForRegion(entry.getKey());

                        if (entityList != null)
                        {
                            if (placeEntitiesToWorldWithinChunkForLayer(world, chunkPos, entityList, origin,
                                                                        schematicPlacement, placement, layerBoundsSnapshot) == false)
                            {
                                allSuccess = false;
                            }
                        }
                    }
                }
            }
        }
        finally
        {
            WorldUtils.setShouldPreventBlockUpdates(world, prevPrevent);
        }

        return allSuccess;
    }

    public static boolean placeBlocksWithinChunk(World world, ChunkPos chunkPos, String regionName,
                                                 LitematicaBlockStateContainer container,
                                                 Map<BlockPos, NbtCompound> blockEntityMap,
                                                 BlockPos origin,
                                                 SchematicPlacement schematicPlacement,
                                                 SubRegionPlacement placement,
                                                 @Nullable Map<BlockPos, OrderedTick<Block>> scheduledBlockTicks,
                                                 @Nullable Map<BlockPos, OrderedTick<Fluid>> scheduledFluidTicks,
                                                 ReplaceBehavior replace, boolean notifyNeighbors)
    {
        return placeBlocksWithinChunk(new ChunkBlockPlacementContext(
                world, chunkPos, regionName, schematicPlacement)
                .withRegionData(container, blockEntityMap, origin, placement)
                .withScheduledTicks(scheduledBlockTicks, scheduledFluidTicks)
                .withOptions(replace, notifyNeighbors, null, false));
    }

    private static final class ChunkBlockPlacementContext
    {
        final World world;
        final ChunkPos chunkPos;
        final String regionName;
        final SchematicPlacement schematicPlacement;
        LitematicaBlockStateContainer container;
        Map<BlockPos, NbtCompound> blockEntityMap;
        BlockPos origin;
        SubRegionPlacement placement;
        @Nullable Map<BlockPos, OrderedTick<Block>> scheduledBlockTicks;
        @Nullable Map<BlockPos, OrderedTick<Fluid>> scheduledFluidTicks;
        ReplaceBehavior replace;
        boolean notifyNeighbors;
        @Nullable SchematicPlacementBounds.LayerBoundsSnapshot layerBoundsSnapshot;
        boolean changedBlocksOnly;

        ChunkBlockPlacementContext(World world, ChunkPos chunkPos, String regionName, SchematicPlacement schematicPlacement)
        {
            this.world = world;
            this.chunkPos = chunkPos;
            this.regionName = regionName;
            this.schematicPlacement = schematicPlacement;
        }

        ChunkBlockPlacementContext withRegionData(LitematicaBlockStateContainer container,
                                                  Map<BlockPos, NbtCompound> blockEntityMap,
                                                  BlockPos origin,
                                                  SubRegionPlacement placement)
        {
            this.container = container;
            this.blockEntityMap = blockEntityMap;
            this.origin = origin;
            this.placement = placement;
            return this;
        }

        ChunkBlockPlacementContext withScheduledTicks(@Nullable Map<BlockPos, OrderedTick<Block>> scheduledBlockTicks,
                                                      @Nullable Map<BlockPos, OrderedTick<Fluid>> scheduledFluidTicks)
        {
            this.scheduledBlockTicks = scheduledBlockTicks;
            this.scheduledFluidTicks = scheduledFluidTicks;
            return this;
        }

        ChunkBlockPlacementContext withOptions(ReplaceBehavior replace, boolean notifyNeighbors,
                                               @Nullable SchematicPlacementBounds.LayerBoundsSnapshot layerBoundsSnapshot,
                                               boolean changedBlocksOnly)
        {
            this.replace = replace;
            this.notifyNeighbors = notifyNeighbors;
            this.layerBoundsSnapshot = layerBoundsSnapshot;
            this.changedBlocksOnly = changedBlocksOnly;
            return this;
        }
    }

    private static final class ChunkPlacementRunState
    {
        final SchematicPlacementBounds.ClampedBox clamped;
        final BlockRotation rotationCombined;
        final BlockMirror mirrorMain;
        final BlockMirror mirrorSub;
        final boolean ignoreInventories;
        final boolean hasScheduledTicks;
        final Set<BlockPos> acceptedLocalPositions;
        final BlockPos.Mutable posMutable = new BlockPos.Mutable();

        ChunkPlacementRunState(ChunkBlockPlacementContext ctx, SchematicPlacementBounds.ClampedBox clamped)
        {
            this.clamped = clamped;
            this.rotationCombined = ctx.schematicPlacement.getRotation().rotate(ctx.placement.getRotation());
            this.mirrorMain = ctx.schematicPlacement.getMirror();
            this.mirrorSub = resolveEffectiveSubMirror(ctx.placement.getMirror(), ctx.schematicPlacement.getRotation());
            this.ignoreInventories = Configs.Generic.PASTE_IGNORE_INVENTORY.getBooleanValue();
            this.hasScheduledTicks = (ctx.world instanceof ServerWorld) &&
                    ((ctx.scheduledBlockTicks != null && ctx.scheduledBlockTicks.isEmpty() == false) ||
                     (ctx.scheduledFluidTicks != null && ctx.scheduledFluidTicks.isEmpty() == false));
            this.acceptedLocalPositions = this.hasScheduledTicks ? new HashSet<>() : Collections.emptySet();
        }
    }

    private static final class LocalRegionBounds
    {
        final int startX;
        final int startY;
        final int startZ;
        final int endX;
        final int endY;
        final int endZ;
        final BlockPos regionPosTransformed;
        final int posMinRelMinusRegX;
        final int posMinRelMinusRegY;
        final int posMinRelMinusRegZ;

        LocalRegionBounds(int startX, int startY, int startZ, int endX, int endY, int endZ,
                          BlockPos regionPosTransformed,
                          int posMinRelMinusRegX, int posMinRelMinusRegY, int posMinRelMinusRegZ)
        {
            this.startX = startX;
            this.startY = startY;
            this.startZ = startZ;
            this.endX = endX;
            this.endY = endY;
            this.endZ = endZ;
            this.regionPosTransformed = regionPosTransformed;
            this.posMinRelMinusRegX = posMinRelMinusRegX;
            this.posMinRelMinusRegY = posMinRelMinusRegY;
            this.posMinRelMinusRegZ = posMinRelMinusRegZ;
        }
    }

    private static BlockMirror resolveEffectiveSubMirror(BlockMirror mirrorSub, BlockRotation mainRotation)
    {
        if (mirrorSub != BlockMirror.NONE &&
            (mainRotation == BlockRotation.CLOCKWISE_90 || mainRotation == BlockRotation.COUNTERCLOCKWISE_90))
        {
            return mirrorSub == BlockMirror.FRONT_BACK ? BlockMirror.LEFT_RIGHT : BlockMirror.FRONT_BACK;
        }

        return mirrorSub;
    }

    @Nullable
    private static LocalRegionBounds computeLocalRegionBounds(ChunkBlockPlacementContext ctx, IntBoundingBox bounds, Vec3i regionSize)
    {
        BlockPos regionPos = ctx.placement.getPos();
        BlockPos posEndRel = (new BlockPos(PositionUtils.getRelativeEndPositionFromAreaSize(regionSize))).add(regionPos);
        BlockPos posMinRel = PositionUtils.getMinCorner(regionPos, posEndRel);
        BlockPos regionPosTransformed = PositionUtils.getTransformedBlockPos(
                regionPos, ctx.schematicPlacement.getMirror(), ctx.schematicPlacement.getRotation());

        BlockPos boxMinRel = new BlockPos(bounds.minX - ctx.origin.getX() - regionPosTransformed.getX(), 0,
                bounds.minZ - ctx.origin.getZ() - regionPosTransformed.getZ());
        BlockPos boxMaxRel = new BlockPos(bounds.maxX - ctx.origin.getX() - regionPosTransformed.getX(), 0,
                bounds.maxZ - ctx.origin.getZ() - regionPosTransformed.getZ());

        boxMinRel = PositionUtils.getReverseTransformedBlockPos(boxMinRel, ctx.placement.getMirror(), ctx.placement.getRotation());
        boxMaxRel = PositionUtils.getReverseTransformedBlockPos(boxMaxRel, ctx.placement.getMirror(), ctx.placement.getRotation());
        boxMinRel = PositionUtils.getReverseTransformedBlockPos(boxMinRel, ctx.schematicPlacement.getMirror(), ctx.schematicPlacement.getRotation());
        boxMaxRel = PositionUtils.getReverseTransformedBlockPos(boxMaxRel, ctx.schematicPlacement.getMirror(), ctx.schematicPlacement.getRotation());

        BlockPos relOffset = posMinRel.subtract(regionPos);
        boxMinRel = boxMinRel.subtract(relOffset);
        boxMaxRel = boxMaxRel.subtract(relOffset);

        BlockPos posMin = PositionUtils.getMinCorner(boxMinRel, boxMaxRel);
        BlockPos posMax = PositionUtils.getMaxCorner(boxMinRel, boxMaxRel);

        int startX = posMin.getX();
        int startZ = posMin.getZ();
        int endX = posMax.getX();
        int endZ = posMax.getZ();

        if (startX < 0 || startZ < 0 || endX >= ctx.container.getSize().getX() || endZ >= ctx.container.getSize().getZ())
        {
            Litematica.logger.warn("Region '{}' paste bounds out of range: sx={}, sz={}, ex={}, ez={}, sizeX={}, sizeZ={}",
                                   ctx.regionName, startX, startZ, endX, endZ, ctx.container.getSize().getX(), ctx.container.getSize().getZ());
            return null;
        }

        return new LocalRegionBounds(startX, 0, startZ, endX, Math.abs(regionSize.getY()) - 1, endZ,
                regionPosTransformed, relOffset.getX(), relOffset.getY(), relOffset.getZ());
    }

    private static boolean placeBlocksWithinChunk(ChunkBlockPlacementContext ctx)
    {
        IntBoundingBox bounds = ctx.schematicPlacement.getBoxWithinChunkForRegion(ctx.regionName, ctx.chunkPos.x, ctx.chunkPos.z);
        Vec3i regionSize = ctx.schematicPlacement.getSchematic().getAreaSize(ctx.regionName);

        if (bounds == null || ctx.container == null || ctx.blockEntityMap == null || regionSize == null)
        {
            return false;
        }

        SchematicPlacementBounds.ClampedBox clamped = SchematicPlacementBounds.intersect(
                bounds.minX, bounds.minY, bounds.minZ,
                bounds.maxX, bounds.maxY, bounds.maxZ,
                ctx.world.getBottomY(), ctx.world.getTopY() - 1,
                ctx.layerBoundsSnapshot);

        if (clamped.isEmpty())
        {
            return true;
        }

        LocalRegionBounds local = computeLocalRegionBounds(ctx, bounds, regionSize);

        if (local == null)
        {
            return false;
        }

        ChunkPlacementRunState run = new ChunkPlacementRunState(ctx, clamped);
        boolean allSuccess = true;

        for (int y = local.startY; y <= local.endY; ++y)
        {
            for (int z = local.startZ; z <= local.endZ; ++z)
            {
                for (int x = local.startX; x <= local.endX; ++x)
                {
                    if (placeSingleBlockInChunk(ctx, local, run, x, y, z) == false)
                    {
                        allSuccess = false;
                    }
                }
            }
        }

        if (ctx.world instanceof ServerWorld serverWorld)
        {
            IntBoundingBox box = new IntBoundingBox(local.startX, local.startY, local.startZ,
                    local.endX, local.endY, local.endZ);
            schedulePlacedTicks(serverWorld, serverWorld.getBlockTickScheduler(), ctx.scheduledBlockTicks,
                    ctx, local, clamped, box, run.acceptedLocalPositions, run.posMutable,
                    (w, p, type) -> w.getBlockState(p).getBlock() == type);
            schedulePlacedTicks(serverWorld, serverWorld.getFluidTickScheduler(), ctx.scheduledFluidTicks,
                    ctx, local, clamped, box, run.acceptedLocalPositions, run.posMutable,
                    (w, p, type) -> w.getBlockState(p).getFluidState().getFluid() == type);
        }

        if (ctx.notifyNeighbors)
        {
            notifyPlacedNeighbors(ctx, local, clamped, run.posMutable);
        }

        return allSuccess;
    }

    private static boolean placeSingleBlockInChunk(
            ChunkBlockPlacementContext ctx,
            LocalRegionBounds local,
            ChunkPlacementRunState run,
            int x, int y, int z)
    {
        BlockState state = ctx.container.get(x, y, z);

        if (state.getBlock() == Blocks.STRUCTURE_VOID)
        {
            return true;
        }

        run.posMutable.set(local.posMinRelMinusRegX + x, local.posMinRelMinusRegY + y, local.posMinRelMinusRegZ + z);
        BlockPos pos = PositionUtils.getTransformedPlacementPosition(run.posMutable, ctx.schematicPlacement, ctx.placement)
                .add(local.regionPosTransformed).add(ctx.origin);

        if (run.clamped.containsBlock(pos.getX(), pos.getY(), pos.getZ()) == false)
        {
            return true;
        }

        BlockState stateOld = ctx.world.getBlockState(pos);

        if ((ctx.replace == ReplaceBehavior.NONE && stateOld.getMaterial() != Material.AIR) ||
            (ctx.replace == ReplaceBehavior.WITH_NON_AIR && state.getMaterial() == Material.AIR))
        {
            return true;
        }

        state = transformBlockState(state, run.mirrorMain, run.mirrorSub, run.rotationCombined);
        run.posMutable.set(x, y, z);
        NbtCompound teNBT = ctx.blockEntityMap.get(run.posMutable);

        if (SchematicPlacementBounds.shouldSkipUnchangedBlock(ctx.changedBlocksOnly, stateOld == state, teNBT != null))
        {
            return true;
        }

        ClearResult clear = clearExistingBlockEntityWithBarrier(ctx.world, pos, stateOld);

        if (clear.ok == false)
        {
            return false;
        }

        if (writeAndVerifyBlockState(ctx.world, pos, state, stateOld, clear) == false)
        {
            return false;
        }

        if (teNBT != null && applyBlockEntityNbt(ctx.world, pos, state, stateOld, teNBT, clear, run.ignoreInventories) == false)
        {
            return false;
        }

        if (run.hasScheduledTicks)
        {
            run.acceptedLocalPositions.add(new BlockPos(x, y, z));
        }

        return true;
    }

    private static BlockState transformBlockState(
            BlockState state, BlockMirror mirrorMain, BlockMirror mirrorSub, BlockRotation rotationCombined)
    {
        if (mirrorMain != BlockMirror.NONE) { state = state.mirror(mirrorMain); }
        if (mirrorSub != BlockMirror.NONE)  { state = state.mirror(mirrorSub); }
        if (rotationCombined != BlockRotation.NONE) { state = state.rotate(rotationCombined); }
        return state;
    }

    private static final class ClearResult
    {
        final boolean ok;
        final boolean replacedWithBarrier;
        @Nullable final NbtCompound oldTeNbt;

        ClearResult(boolean ok, boolean replacedWithBarrier, @Nullable NbtCompound oldTeNbt)
        {
            this.ok = ok;
            this.replacedWithBarrier = replacedWithBarrier;
            this.oldTeNbt = oldTeNbt;
        }
    }

    private static ClearResult clearExistingBlockEntityWithBarrier(World world, BlockPos pos, BlockState stateOld)
    {
        BlockEntity te = world.getBlockEntity(pos);

        if (te == null)
        {
            return new ClearResult(true, false, null);
        }

        NbtCompound oldTeNbt;

        try
        {
            oldTeNbt = te.createNbt();
        }
        catch (Exception e)
        {
            Litematica.logger.error("Failed to snapshot existing BlockEntity data for {} @ {}; aborting replacement to preserve data", stateOld, pos, e);
            return new ClearResult(false, false, null);
        }

        boolean wasInventory = te instanceof Inventory;

        try
        {
            if (wasInventory)
            {
                ((Inventory) te).clear();
            }

            if (world.setBlockState(pos, Blocks.BARRIER.getDefaultState(), 0x14))
            {
                return new ClearResult(true, true, oldTeNbt);
            }

            if (wasInventory && oldTeNbt != null)
            {
                restoreBlockEntityNbt(te, pos, oldTeNbt);
            }

            Litematica.logger.error("Failed to clear existing BlockEntity {} @ {} with barrier", stateOld, pos);
            return new ClearResult(false, false, oldTeNbt);
        }
        catch (Exception e)
        {
            Litematica.logger.error("Exception while clearing existing BlockEntity {} @ {}; attempting rollback", stateOld, pos, e);
            restorePreviousBlockAndEntity(world, pos, stateOld, oldTeNbt);
            return new ClearResult(false, false, oldTeNbt);
        }
    }

    private static boolean writeAndVerifyBlockState(
            World world, BlockPos pos, BlockState state, BlockState stateOld, ClearResult clear)
    {
        boolean setOk;
        BlockState resultingState;

        try
        {
            setOk = world.setBlockState(pos, state, 0x12);
            resultingState = world.getBlockState(pos);
        }
        catch (Exception e)
        {
            Litematica.logger.error("Exception while placing block state {} @ {}; attempting rollback", state, pos, e);
            rollbackIfCleared(world, pos, stateOld, clear);
            return false;
        }

        boolean inWorldHeight = pos.getY() >= world.getBottomY() && pos.getY() < world.getTopY();

        if (SchematicPlacementBounds.isBlockWriteFailure(setOk, state.isAir(), resultingState.isAir(), inWorldHeight, resultingState == state))
        {
            Litematica.logger.error("Failed to place block state {} @ {}", state, pos);
            rollbackIfCleared(world, pos, stateOld, clear);
            return false;
        }

        return true;
    }

    private static boolean applyBlockEntityNbt(
            World world, BlockPos pos, BlockState state, BlockState stateOld,
            NbtCompound teNBT, ClearResult clear, boolean ignoreInventories)
    {
        if (state.hasBlockEntity() == false || state.isOf(Blocks.MOVING_PISTON))
        {
            Litematica.logger.warn("Skipping stale/unsupported BlockEntity NBT for {} @ {}", state, pos);
            return true;
        }

        BlockEntity te = world.getBlockEntity(pos);

        if (te == null)
        {
            Litematica.logger.error("Expected BlockEntity missing after placing {} @ {}", state, pos);
            rollbackIfCleared(world, pos, stateOld, clear);
            return false;
        }

        NbtCompound copyTag = teNBT.copy();
        copyTag.putInt("x", pos.getX());
        copyTag.putInt("y", pos.getY());
        copyTag.putInt("z", pos.getZ());

        if (ignoreInventories)
        {
            copyTag.remove("Items");
        }

        try
        {
            te.readNbt(copyTag);

            if (ignoreInventories && te instanceof Inventory)
            {
                ((Inventory) te).clear();
            }
            return true;
        }
        catch (Exception e)
        {
            Litematica.logger.error("Failed to load BlockEntity data for {} @ {}", state, pos, e);
            rollbackIfCleared(world, pos, stateOld, clear);
            return false;
        }
    }

    private static void rollbackIfCleared(World world, BlockPos pos, BlockState stateOld, ClearResult clear)
    {
        if (clear.replacedWithBarrier)
        {
            restorePreviousBlockAndEntity(world, pos, stateOld, clear.oldTeNbt);
        }
    }

    @FunctionalInterface
    private interface TickTargetMatcher<T>
    {
        boolean matches(World world, BlockPos pos, T type);
    }

    private static <T> void schedulePlacedTicks(
            ServerWorld serverWorld,
            WorldTickScheduler<T> scheduler,
            @Nullable Map<BlockPos, OrderedTick<T>> scheduledTicks,
            ChunkBlockPlacementContext ctx,
            LocalRegionBounds local,
            SchematicPlacementBounds.ClampedBox clamped,
            IntBoundingBox box,
            Set<BlockPos> acceptedLocalPositions,
            BlockPos.Mutable posMutable,
            TickTargetMatcher<T> matcher)
    {
        if (scheduledTicks == null || scheduledTicks.isEmpty())
        {
            return;
        }

        for (Map.Entry<BlockPos, OrderedTick<T>> entry : scheduledTicks.entrySet())
        {
            BlockPos localPos = entry.getKey();

            if (box.containsPos(localPos) == false || acceptedLocalPositions.contains(localPos) == false)
            {
                continue;
            }

            posMutable.set(local.posMinRelMinusRegX + localPos.getX(),
                           local.posMinRelMinusRegY + localPos.getY(),
                           local.posMinRelMinusRegZ + localPos.getZ());
            BlockPos pos = toPlacedWorldPos(ctx, local, posMutable);

            if (clamped.containsBlock(pos.getX(), pos.getY(), pos.getZ()) == false)
            {
                continue;
            }

            OrderedTick<T> tick = entry.getValue();

            if (matcher.matches(ctx.world, pos, tick.type()))
            {
                long triggerTick = SchematicPlacementBounds.rebaseScheduledTickTime(serverWorld.getTime(), tick.triggerTick());
                scheduler.scheduleTick(new OrderedTick<>(tick.type(), pos, triggerTick, tick.priority(), tick.subTickOrder()));
            }
        }
    }

    private static void notifyPlacedNeighbors(
            ChunkBlockPlacementContext ctx,
            LocalRegionBounds local,
            SchematicPlacementBounds.ClampedBox clamped,
            BlockPos.Mutable posMutable)
    {
        for (int y = local.startY; y <= local.endY; ++y)
        {
            for (int z = local.startZ; z <= local.endZ; ++z)
            {
                for (int x = local.startX; x <= local.endX; ++x)
                {
                    posMutable.set(local.posMinRelMinusRegX + x,
                                   local.posMinRelMinusRegY + y,
                                   local.posMinRelMinusRegZ + z);
                    BlockPos pos = toPlacedWorldPos(ctx, local, posMutable);

                    if (clamped.containsBlock(pos.getX(), pos.getY(), pos.getZ()))
                    {
                        ctx.world.updateNeighbors(pos, ctx.world.getBlockState(pos).getBlock());
                    }
                }
            }
        }
    }

    private static BlockPos toPlacedWorldPos(ChunkBlockPlacementContext ctx, LocalRegionBounds local, BlockPos.Mutable posMutable)
    {
        return PositionUtils.getTransformedPlacementPosition(posMutable, ctx.schematicPlacement, ctx.placement)
                .add(local.regionPosTransformed).add(ctx.origin);
    }

    public static void restoreBlockEntityNbt(BlockEntity te, BlockPos pos, NbtCompound oldTeNbt, String contextLabel)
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
            Litematica.logger.error("Failed to restore BlockEntity data @ {} {}", pos, contextLabel, e);
        }
    }

    private static void restoreBlockEntityNbt(BlockEntity te, BlockPos pos, NbtCompound oldTeNbt)
    {
        restoreBlockEntityNbt(te, pos, oldTeNbt, "after failed clear");
    }

    public static void restorePreviousBlockAndEntity(World world, BlockPos pos, BlockState oldState, @Nullable NbtCompound oldTeNbt,
                                                     int barrierFlags, int restoreFlags, String contextLabel)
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
                    Litematica.logger.warn("Failed to clear partial Inventory @ {} during {}; continuing state restore", pos, contextLabel, e);
                }
            }

            if (world.getBlockState(pos) == oldState && oldTeNbt != null)
            {
                world.setBlockState(pos, Blocks.BARRIER.getDefaultState(), barrierFlags);
            }

            world.setBlockState(pos, oldState, restoreFlags);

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
            Litematica.logger.error("Failed to restore previous block {} @ {} after failed {}", oldState, pos, contextLabel, e);
        }
    }

    private static void restorePreviousBlockAndEntity(World world, BlockPos pos, BlockState oldState, @Nullable NbtCompound oldTeNbt)
    {
        restorePreviousBlockAndEntity(world, pos, oldState, oldTeNbt, 0x14, 0x12, "rollback");
    }

    public static void placeEntitiesToWorldWithinChunk(World world, ChunkPos chunkPos,
                                                       List<EntityInfo> entityList,
                                                       BlockPos origin,
                                                       SchematicPlacement schematicPlacement,
                                                       SubRegionPlacement placement)
    {
        placeEntitiesToWorldWithinChunkForLayer(world, chunkPos, entityList, origin, schematicPlacement, placement, null);
    }

    public static void placeEntitiesToWorldWithinChunk(World world, ChunkPos chunkPos,
                                                       List<EntityInfo> entityList,
                                                       BlockPos origin,
                                                       SchematicPlacement schematicPlacement,
                                                       SubRegionPlacement placement,
                                                       @Nullable SchematicPlacementBounds.ClampedBox clamped)
    {
        if (entityList == null || entityList.isEmpty() || (clamped != null && clamped.isEmpty()))
        {
            return;
        }

        placeEntitiesFiltered(world, chunkPos, entityList, origin, schematicPlacement, placement, clamped, null, false);
    }

    public static boolean placeEntitiesToWorldWithinChunkForLayer(World world, ChunkPos chunkPos,
                                                                  List<EntityInfo> entityList,
                                                                  BlockPos origin,
                                                                  SchematicPlacement schematicPlacement,
                                                                  SubRegionPlacement placement,
                                                                  @Nullable SchematicPlacementBounds.LayerBoundsSnapshot layerBoundsSnapshot)
    {
        if (entityList == null || entityList.isEmpty() || SchematicPlacementBounds.hasEmptyLayerRange(layerBoundsSnapshot))
        {
            return true;
        }

        return placeEntitiesFiltered(world, chunkPos, entityList, origin, schematicPlacement, placement, null, layerBoundsSnapshot, true);
    }

    public static BlockPos getTransformedEntityOrigin(BlockPos origin, BlockPos regionPos, SchematicPlacement schematicPlacement)
    {
        BlockPos regionPosRelTransformed = PositionUtils.getTransformedBlockPos(regionPos, schematicPlacement.getMirror(), schematicPlacement.getRotation());
        return regionPosRelTransformed.add(origin);
    }

    public static Vec3d getTransformedEntityWorldPos(Vec3d pos, BlockPos originOffset,
                                                     SchematicPlacement schematicPlacement, SubRegionPlacement placement)
    {
        pos = PositionUtils.getTransformedPosition(pos, schematicPlacement.getMirror(), schematicPlacement.getRotation());
        pos = PositionUtils.getTransformedPosition(pos, placement.getMirror(), placement.getRotation());
        return pos.add(originOffset.getX(), originOffset.getY(), originOffset.getZ());
    }

    private static boolean placeEntitiesFiltered(World world, ChunkPos chunkPos,
                                                 List<EntityInfo> entityList,
                                                 BlockPos origin,
                                                 SchematicPlacement schematicPlacement,
                                                 SubRegionPlacement placement,
                                                 @Nullable SchematicPlacementBounds.ClampedBox clamped,
                                                 @Nullable SchematicPlacementBounds.LayerBoundsSnapshot layerBoundsSnapshot,
                                                 boolean useLayerOnlyFilter)
    {
        BlockPos originOffset = getTransformedEntityOrigin(origin, placement.getPos(), schematicPlacement);
        final BlockRotation rotationCombined = schematicPlacement.getRotation().rotate(placement.getRotation());
        final BlockMirror mirrorMain = schematicPlacement.getMirror();
        final BlockMirror mirrorSub = PositionUtils.getEffectiveSubRegionMirror(schematicPlacement.getRotation(), placement.getMirror());
        boolean allSuccess = true;

        for (EntityInfo info : entityList)
        {
            if (info == null || info.posVec == null || info.nbt == null)
            {
                continue;
            }

            Vec3d worldPos = getTransformedEntityWorldPos(info.posVec, originOffset, schematicPlacement, placement);
            double x = worldPos.x;
            double y = worldPos.y;
            double z = worldPos.z;

            boolean eligible = useLayerOnlyFilter
                    ? SchematicPlacementBounds.isEntityWithinChunkAndLayer(x, y, z, chunkPos.x, chunkPos.z, layerBoundsSnapshot)
                    : SchematicPlacementBounds.isPointWithinChunkAndBox(x, y, z, chunkPos.x, chunkPos.z, clamped);

            if (eligible == false)
            {
                continue;
            }

            Entity entity;
            EntityUtils.EntityCreationResult creationResult;

            try
            {
                creationResult = EntityUtils.createEntityAndPassengersWithStatus(info.nbt, world);
                entity = creationResult.entity;
            }
            catch (Exception e)
            {
                Litematica.logger.error("Failed to create entity from NBT @ ({}, {}, {})", x, y, z, e);
                allSuccess = false;
                continue;
            }

            if (creationResult.complete == false)
            {
                allSuccess = false;
            }

            if (entity == null)
            {
                Litematica.logger.warn("Entity NBT '{}' deserialized to null @ ({}, {}, {})", info.nbt.getString("id"), x, y, z);
                allSuccess = false;
                continue;
            }

            rotateEntity(entity, x, y, z, rotationCombined, mirrorMain, mirrorSub);
            //System.out.printf("post: %.1f - rot: %s, mm: %s, ms: %s\n", rotationYaw, rotationCombined, mirrorMain, mirrorSub);

            // Update the sleeping position to the current position
            if (entity instanceof LivingEntity living && living.isSleeping())
            {
                living.setSleepingPosition(new BlockPos(x, y, z));
            }

            // Hack fix to fix the painting position offsets.
            // The vanilla code will end up moving the position by one in two of the orientations,
            // because it sets the hanging position to the given position (floored)
            // and then it offsets the position from the hanging position
            // by 0.5 or 1.0 blocks depending on the painting size.
            if (entity instanceof PaintingEntity paintingEntity)
            {
                Direction right = paintingEntity.getHorizontalFacing().rotateYCounterclockwise();

                if ((paintingEntity.getWidthPixels() % 32) == 0 &&
                    right.getDirection() == AxisDirection.POSITIVE)
                {
                    x -= 1.0 * right.getOffsetX();
                    z -= 1.0 * right.getOffsetZ();
                }

                if ((paintingEntity.getHeightPixels() % 32) == 0)
                {
                    y -= 1.0;
                }

                entity.setPosition(x, y, z);
            }

            if (EntityUtils.spawnEntityAndPassengersInWorld(entity, world) == false)
            {
                allSuccess = false;
            }
        }

        return allSuccess;
    }

    public static void rotateEntity(Entity entity, double x, double y, double z,
                                    BlockRotation rotationCombined, BlockMirror mirrorMain, BlockMirror mirrorSub)
    {
        float rotationYaw = entity.getYaw();

        if (mirrorMain != BlockMirror.NONE)         { rotationYaw = entity.applyMirror(mirrorMain); }
        if (mirrorSub != BlockMirror.NONE)          { rotationYaw = entity.applyMirror(mirrorSub); }
        if (rotationCombined != BlockRotation.NONE) { rotationYaw += entity.getYaw() - entity.applyRotation(rotationCombined); }

        entity.refreshPositionAndAngles(x, y, z, rotationYaw, entity.getPitch());
        EntityUtils.setEntityRotations(entity, rotationYaw, entity.getPitch());
    }
}
