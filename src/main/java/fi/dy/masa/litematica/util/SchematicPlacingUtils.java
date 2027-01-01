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

                            if (placeBlocksWithinChunk(world, chunkPos, regionName, container, blockEntityMap,
                                                       origin, schematicPlacement, placement, scheduledBlockTicks,
                                                       scheduledFluidTicks, replace, notifyNeighbors,
                                                       layerBoundsSnapshot, changedBlocksOnly) == false)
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
        return placeBlocksWithinChunk(world, chunkPos, regionName, container, blockEntityMap,
                                      origin, schematicPlacement, placement, scheduledBlockTicks,
                                      scheduledFluidTicks, replace, notifyNeighbors,
                                      null, false);
    }

    public static boolean placeBlocksWithinChunk(World world, ChunkPos chunkPos, String regionName,
                                                 LitematicaBlockStateContainer container,
                                                 Map<BlockPos, NbtCompound> blockEntityMap,
                                                 BlockPos origin,
                                                 SchematicPlacement schematicPlacement,
                                                 SubRegionPlacement placement,
                                                 @Nullable Map<BlockPos, OrderedTick<Block>> scheduledBlockTicks,
                                                 @Nullable Map<BlockPos, OrderedTick<Fluid>> scheduledFluidTicks,
                                                 ReplaceBehavior replace, boolean notifyNeighbors,
                                                 @Nullable SchematicPlacementBounds.LayerBoundsSnapshot layerBoundsSnapshot,
                                                 boolean changedBlocksOnly)
    {
        IntBoundingBox bounds = schematicPlacement.getBoxWithinChunkForRegion(regionName, chunkPos.x, chunkPos.z);
        Vec3i regionSize = schematicPlacement.getSchematic().getAreaSize(regionName);

        if (bounds == null || container == null || blockEntityMap == null || regionSize == null)
        {
            return false;
        }

        SchematicPlacementBounds.ClampedBox clamped = SchematicPlacementBounds.intersect(
                bounds.minX, bounds.minY, bounds.minZ,
                bounds.maxX, bounds.maxY, bounds.maxZ,
                world.getBottomY(), world.getTopY() - 1,
                layerBoundsSnapshot);

        if (clamped.isEmpty())
        {
            return true;
        }

        BlockPos regionPos = placement.getPos();

        // These are the untransformed relative positions
        BlockPos posEndRel = (new BlockPos(PositionUtils.getRelativeEndPositionFromAreaSize(regionSize))).add(regionPos);
        BlockPos posMinRel = PositionUtils.getMinCorner(regionPos, posEndRel);

        // The transformed sub-region origin position
        BlockPos regionPosTransformed = PositionUtils.getTransformedBlockPos(regionPos, schematicPlacement.getMirror(), schematicPlacement.getRotation());

        // The relative offset of the affected region's corners, to the sub-region's origin corner
        BlockPos boxMinRel = new BlockPos(bounds.minX - origin.getX() - regionPosTransformed.getX(), 0, bounds.minZ - origin.getZ() - regionPosTransformed.getZ());
        BlockPos boxMaxRel = new BlockPos(bounds.maxX - origin.getX() - regionPosTransformed.getX(), 0, bounds.maxZ - origin.getZ() - regionPosTransformed.getZ());

        // Reverse transform that relative offset, to get the untransformed orientation's offsets
        boxMinRel = PositionUtils.getReverseTransformedBlockPos(boxMinRel, placement.getMirror(), placement.getRotation());
        boxMaxRel = PositionUtils.getReverseTransformedBlockPos(boxMaxRel, placement.getMirror(), placement.getRotation());

        boxMinRel = PositionUtils.getReverseTransformedBlockPos(boxMinRel, schematicPlacement.getMirror(), schematicPlacement.getRotation());
        boxMaxRel = PositionUtils.getReverseTransformedBlockPos(boxMaxRel, schematicPlacement.getMirror(), schematicPlacement.getRotation());

        // Get the offset relative to the sub-region's minimum corner, instead of the origin corner (which can be at any corner)
        boxMinRel = boxMinRel.subtract(posMinRel.subtract(regionPos));
        boxMaxRel = boxMaxRel.subtract(posMinRel.subtract(regionPos));

        BlockPos posMin = PositionUtils.getMinCorner(boxMinRel, boxMaxRel);
        BlockPos posMax = PositionUtils.getMaxCorner(boxMinRel, boxMaxRel);

        final int startX = posMin.getX();
        final int startZ = posMin.getZ();
        final int endX = posMax.getX();
        final int endZ = posMax.getZ();

        final int startY = 0;
        final int endY = Math.abs(regionSize.getY()) - 1;
        BlockPos.Mutable posMutable = new BlockPos.Mutable();

        //System.out.printf("sx: %d, sy: %d, sz: %d => ex: %d, ey: %d, ez: %d\n", startX, startY, startZ, endX, endY, endZ);

        if (startX < 0 || startZ < 0 || endX >= container.getSize().getX() || endZ >= container.getSize().getZ())
        {
            Litematica.logger.warn("Region '{}' paste bounds out of range: sx={}, sz={}, ex={}, ez={}, sizeX={}, sizeZ={}",
                                   regionName, startX, startZ, endX, endZ, container.getSize().getX(), container.getSize().getZ());
            return false;
        }

        final BlockRotation rotationCombined = schematicPlacement.getRotation().rotate(placement.getRotation());
        final BlockMirror mirrorMain = schematicPlacement.getMirror();
        final BlockState barrier = Blocks.BARRIER.getDefaultState();
        BlockMirror mirrorSub = placement.getMirror();
        final boolean ignoreInventories = Configs.Generic.PASTE_IGNORE_INVENTORY.getBooleanValue();

        if (mirrorSub != BlockMirror.NONE &&
            (schematicPlacement.getRotation() == BlockRotation.CLOCKWISE_90 ||
            schematicPlacement.getRotation() == BlockRotation.COUNTERCLOCKWISE_90))
        {
            mirrorSub = mirrorSub == BlockMirror.FRONT_BACK ? BlockMirror.LEFT_RIGHT : BlockMirror.FRONT_BACK;
        }

        final int posMinRelMinusRegX = posMinRel.getX() - regionPos.getX();
        final int posMinRelMinusRegY = posMinRel.getY() - regionPos.getY();
        final int posMinRelMinusRegZ = posMinRel.getZ() - regionPos.getZ();
        final boolean hasScheduledTicks = (world instanceof ServerWorld) &&
                ((scheduledBlockTicks != null && scheduledBlockTicks.isEmpty() == false) ||
                 (scheduledFluidTicks != null && scheduledFluidTicks.isEmpty() == false));
        final Set<BlockPos> acceptedLocalPositions = hasScheduledTicks ? new HashSet<>() : Collections.emptySet();
        boolean allSuccess = true;

        for (int y = startY; y <= endY; ++y)
        {
            for (int z = startZ; z <= endZ; ++z)
            {
                for (int x = startX; x <= endX; ++x)
                {
                    BlockState state = container.get(x, y, z);

                    if (state.getBlock() == Blocks.STRUCTURE_VOID)
                    {
                        continue;
                    }

                    posMutable.set(posMinRelMinusRegX + x,
                                   posMinRelMinusRegY + y,
                                   posMinRelMinusRegZ + z);

                    BlockPos pos = PositionUtils.getTransformedPlacementPosition(posMutable, schematicPlacement, placement);
                    pos = pos.add(regionPosTransformed).add(origin);

                    if (clamped.containsBlock(pos.getX(), pos.getY(), pos.getZ()) == false)
                    {
                        continue;
                    }

                    BlockState stateOld = world.getBlockState(pos);

                    if ((replace == ReplaceBehavior.NONE && stateOld.getMaterial() != Material.AIR) ||
                        (replace == ReplaceBehavior.WITH_NON_AIR && state.getMaterial() == Material.AIR))
                    {
                        continue;
                    }

                    if (mirrorMain != BlockMirror.NONE) { state = state.mirror(mirrorMain); }
                    if (mirrorSub != BlockMirror.NONE)  { state = state.mirror(mirrorSub); }
                    if (rotationCombined != BlockRotation.NONE) { state = state.rotate(rotationCombined); }

                    posMutable.set(x, y, z);
                    NbtCompound teNBT = blockEntityMap.get(posMutable);

                    if (SchematicPlacementBounds.shouldSkipUnchangedBlock(changedBlocksOnly, stateOld == state, teNBT != null))
                    {
                        continue;
                    }

                    BlockEntity te = world.getBlockEntity(pos);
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
                            Litematica.logger.error("Failed to snapshot existing BlockEntity data for {} @ {}; aborting replacement to preserve data", stateOld, pos, e);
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

                            if (world.setBlockState(pos, barrier, 0x14))
                            {
                                replacedWithBarrier = true;
                            }
                            else
                            {
                                if (wasInventory && oldTeNbt != null)
                                {
                                    restoreBlockEntityNbt(te, pos, oldTeNbt);
                                }

                                Litematica.logger.error("Failed to clear existing BlockEntity {} @ {} with barrier", stateOld, pos);
                                allSuccess = false;
                                continue;
                            }
                        }
                        catch (Exception e)
                        {
                            Litematica.logger.error("Exception while clearing existing BlockEntity {} @ {}; attempting rollback", stateOld, pos, e);
                            restorePreviousBlockAndEntity(world, pos, stateOld, oldTeNbt);
                            allSuccess = false;
                            continue;
                        }
                    }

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
                        allSuccess = false;

                        if (replacedWithBarrier)
                        {
                            restorePreviousBlockAndEntity(world, pos, stateOld, oldTeNbt);
                        }
                        continue;
                    }

                    boolean resultingMatches = (resultingState == state);
                    boolean inWorldHeight = pos.getY() >= world.getBottomY() && pos.getY() < world.getTopY();

                    if (SchematicPlacementBounds.isBlockWriteFailure(setOk, state.isAir(), resultingState.isAir(), inWorldHeight, resultingMatches))
                    {
                        Litematica.logger.error("Failed to place block state {} @ {}", state, pos);
                        allSuccess = false;

                        if (replacedWithBarrier)
                        {
                            restorePreviousBlockAndEntity(world, pos, stateOld, oldTeNbt);
                        }
                        continue;
                    }

                    if (teNBT != null)
                    {
                        if (state.hasBlockEntity() == false || state.isOf(Blocks.MOVING_PISTON))
                        {
                            Litematica.logger.warn("Skipping stale/unsupported BlockEntity NBT for {} @ {}", state, pos);
                        }
                        else
                        {
                            te = world.getBlockEntity(pos);

                            if (te == null)
                            {
                                Litematica.logger.error("Expected BlockEntity missing after placing {} @ {}", state, pos);
                                allSuccess = false;

                                if (replacedWithBarrier)
                                {
                                    restorePreviousBlockAndEntity(world, pos, stateOld, oldTeNbt);
                                }
                                continue;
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
                            }
                            catch (Exception e)
                            {
                                Litematica.logger.error("Failed to load BlockEntity data for {} @ {}", state, pos, e);
                                allSuccess = false;

                                if (replacedWithBarrier)
                                {
                                    restorePreviousBlockAndEntity(world, pos, stateOld, oldTeNbt);
                                }
                                continue;
                            }
                        }
                    }

                    if (hasScheduledTicks)
                    {
                        acceptedLocalPositions.add(new BlockPos(x, y, z));
                    }
                }
            }
        }

        if (world instanceof ServerWorld serverWorld)
        {
            IntBoundingBox box = new IntBoundingBox(startX, startY, startZ, endX, endY, endZ);

            if (scheduledBlockTicks != null && scheduledBlockTicks.isEmpty() == false)
            {
                WorldTickScheduler<Block> scheduler = serverWorld.getBlockTickScheduler();

                for (Map.Entry<BlockPos, OrderedTick<Block>> entry : scheduledBlockTicks.entrySet())
                {
                    BlockPos pos = entry.getKey();

                    if (box.containsPos(pos) && acceptedLocalPositions.contains(pos))
                    {
                        posMutable.set(posMinRelMinusRegX + pos.getX(),
                                       posMinRelMinusRegY + pos.getY(),
                                       posMinRelMinusRegZ + pos.getZ());

                        pos = PositionUtils.getTransformedPlacementPosition(posMutable, schematicPlacement, placement);
                        pos = pos.add(regionPosTransformed).add(origin);

                        if (clamped.containsBlock(pos.getX(), pos.getY(), pos.getZ()) == false)
                        {
                            continue;
                        }

                        OrderedTick<Block> tick = entry.getValue();

                        if (world.getBlockState(pos).getBlock() == tick.type())
                        {
                            long triggerTick = SchematicPlacementBounds.rebaseScheduledTickTime(serverWorld.getTime(), tick.triggerTick());
                            scheduler.scheduleTick(new OrderedTick<>(tick.type(), pos, triggerTick, tick.priority(), tick.subTickOrder()));
                        }
                    }
                }
            }

            if (scheduledFluidTicks != null && scheduledFluidTicks.isEmpty() == false)
            {
                WorldTickScheduler<Fluid> scheduler = serverWorld.getFluidTickScheduler();

                for (Map.Entry<BlockPos, OrderedTick<Fluid>> entry : scheduledFluidTicks.entrySet())
                {
                    BlockPos pos = entry.getKey();

                    if (box.containsPos(pos) && acceptedLocalPositions.contains(pos))
                    {
                        posMutable.set(posMinRelMinusRegX + pos.getX(),
                                       posMinRelMinusRegY + pos.getY(),
                                       posMinRelMinusRegZ + pos.getZ());

                        pos = PositionUtils.getTransformedPlacementPosition(posMutable, schematicPlacement, placement);
                        pos = pos.add(regionPosTransformed).add(origin);

                        if (clamped.containsBlock(pos.getX(), pos.getY(), pos.getZ()) == false)
                        {
                            continue;
                        }

                        OrderedTick<Fluid> tick = entry.getValue();

                        if (world.getBlockState(pos).getFluidState().getFluid() == tick.type())
                        {
                            long triggerTick = SchematicPlacementBounds.rebaseScheduledTickTime(serverWorld.getTime(), tick.triggerTick());
                            scheduler.scheduleTick(new OrderedTick<>(tick.type(), pos, triggerTick, tick.priority(), tick.subTickOrder()));
                        }
                    }
                }
            }
        }

        if (notifyNeighbors)
        {
            for (int y = startY; y <= endY; ++y)
            {
                for (int z = startZ; z <= endZ; ++z)
                {
                    for (int x = startX; x <= endX; ++x)
                    {
                        posMutable.set(posMinRelMinusRegX + x,
                                       posMinRelMinusRegY + y,
                                       posMinRelMinusRegZ + z);
                        BlockPos pos = PositionUtils.getTransformedPlacementPosition(posMutable, schematicPlacement, placement);
                        pos = pos.add(regionPosTransformed).add(origin);

                        if (clamped.containsBlock(pos.getX(), pos.getY(), pos.getZ()))
                        {
                            world.updateNeighbors(pos, world.getBlockState(pos).getBlock());
                        }
                    }
                }
            }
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
            Litematica.logger.error("Failed to restore BlockEntity data @ {} after failed clear", pos, e);
        }
    }

    private static void restorePreviousBlockAndEntity(World world, BlockPos pos, BlockState oldState, @Nullable NbtCompound oldTeNbt)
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
                    Litematica.logger.warn("Failed to clear partial Inventory @ {} during rollback; continuing state restore", pos, e);
                }
            }

            if (world.getBlockState(pos) == oldState && oldTeNbt != null)
            {
                world.setBlockState(pos, Blocks.BARRIER.getDefaultState(), 0x14);
            }

            world.setBlockState(pos, oldState, 0x12);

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
            Litematica.logger.error("Failed to restore previous block {} @ {} after failed replacement", oldState, pos, e);
        }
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

    private static boolean placeEntitiesFiltered(World world, ChunkPos chunkPos,
                                                 List<EntityInfo> entityList,
                                                 BlockPos origin,
                                                 SchematicPlacement schematicPlacement,
                                                 SubRegionPlacement placement,
                                                 @Nullable SchematicPlacementBounds.ClampedBox clamped,
                                                 @Nullable SchematicPlacementBounds.LayerBoundsSnapshot layerBoundsSnapshot,
                                                 boolean useLayerOnlyFilter)
    {
        BlockPos regionPos = placement.getPos();
        BlockPos regionPosRelTransformed = PositionUtils.getTransformedBlockPos(regionPos, schematicPlacement.getMirror(), schematicPlacement.getRotation());
        final int offX = regionPosRelTransformed.getX() + origin.getX();
        final int offY = regionPosRelTransformed.getY() + origin.getY();
        final int offZ = regionPosRelTransformed.getZ() + origin.getZ();

        final BlockRotation rotationCombined = schematicPlacement.getRotation().rotate(placement.getRotation());
        final BlockMirror mirrorMain = schematicPlacement.getMirror();
        BlockMirror mirrorSub = placement.getMirror();
        boolean allSuccess = true;

        if (mirrorSub != BlockMirror.NONE &&
            (schematicPlacement.getRotation() == BlockRotation.CLOCKWISE_90 ||
            schematicPlacement.getRotation() == BlockRotation.COUNTERCLOCKWISE_90))
        {
            mirrorSub = mirrorSub == BlockMirror.FRONT_BACK ? BlockMirror.LEFT_RIGHT : BlockMirror.FRONT_BACK;
        }

        for (EntityInfo info : entityList)
        {
            if (info == null || info.posVec == null || info.nbt == null)
            {
                continue;
            }

            Vec3d pos = info.posVec;
            pos = PositionUtils.getTransformedPosition(pos, schematicPlacement.getMirror(), schematicPlacement.getRotation());
            pos = PositionUtils.getTransformedPosition(pos, placement.getMirror(), placement.getRotation());
            double x = pos.x + offX;
            double y = pos.y + offY;
            double z = pos.z + offZ;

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
