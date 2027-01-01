package fi.dy.masa.litematica.scheduler.tasks;

import com.google.common.collect.ImmutableList;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.LitematicaSchematic.EntityInfo;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement;
import fi.dy.masa.litematica.util.PositionUtils;
import fi.dy.masa.litematica.util.ReplaceBehavior;
import fi.dy.masa.litematica.util.SchematicPlacementBounds;
import fi.dy.masa.malilib.util.IntBoundingBox;
import fi.dy.masa.malilib.util.LayerMode;
import fi.dy.masa.malilib.util.LayerRange;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Vec3d;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public abstract class TaskPasteSchematicPerChunkBase extends TaskProcessChunkMultiPhase
{
    protected final ImmutableList<SchematicPlacement> placements;
    protected final SchematicPlacementBounds.LayerBoundsSnapshot layerBoundsSnapshot;
    protected final ReplaceBehavior replace;
    protected final boolean changedBlockOnly;
    protected final boolean ignoreBlocks;
    protected final boolean ignoreEntities;
    protected final Set<ChunkPos> entityOnlyChunks = new HashSet<>();

    public TaskPasteSchematicPerChunkBase(Collection<SchematicPlacement> placements,
                                          LayerRange range,
                                          boolean changedBlocksOnly)
    {
        this(placements, range, changedBlocksOnly,
                (ReplaceBehavior) Configs.Generic.PASTE_REPLACE_BEHAVIOR.getOptionListValue());
    }

    public TaskPasteSchematicPerChunkBase(Collection<SchematicPlacement> placements,
                                          LayerRange range,
                                          boolean changedBlocksOnly,
                                          ReplaceBehavior replaceBehavior)
    {
        super("litematica.gui.label.task_name.paste");

        this.placements = ImmutableList.copyOf(placements);
        this.layerBoundsSnapshot = snapshotLayerRange(range);
        this.changedBlockOnly = changedBlocksOnly;
        this.ignoreBlocks = false;
        this.ignoreEntities = Configs.Generic.PASTE_IGNORE_ENTITIES.getBooleanValue();
        this.replace = replaceBehavior != null
                ? replaceBehavior
                : (ReplaceBehavior) Configs.Generic.PASTE_REPLACE_BEHAVIOR.getOptionListValue();
    }

    public static LayerRange copyLayerRange(@Nullable LayerRange range)
    {
        if (range == null)
        {
            return new LayerRange(null);
        }

        return LayerRange.createFromJson(range.toJson(), null);
    }

    public static SchematicPlacementBounds.LayerBoundsSnapshot snapshotLayerRange(@Nullable LayerRange range)
    {
        if (range == null || range.getLayerMode() == LayerMode.ALL)
        {
            return SchematicPlacementBounds.LayerBoundsSnapshot.UNRESTRICTED;
        }

        SchematicPlacementBounds.Axis axis;
        switch (range.getAxis())
        {
            case X:
                axis = SchematicPlacementBounds.Axis.X;
                break;
            case Z:
                axis = SchematicPlacementBounds.Axis.Z;
                break;
            case Y:
            default:
                axis = SchematicPlacementBounds.Axis.Y;
                break;
        }

        return SchematicPlacementBounds.LayerBoundsSnapshot.restricted(
                axis,
                range.getLayerMin(),
                range.getLayerMax(),
                range.getLayerMode().name());
    }

    protected boolean includeEntityOnlyChunks()
    {
        return false;
    }

    @Override
    public void init()
    {
        this.entityOnlyChunks.clear();

        for (SchematicPlacement placement : this.placements)
        {
            this.addPlacement(placement, this.layerBoundsSnapshot);
        }

        this.pendingChunks.clear();
        this.pendingChunks.addAll(this.boxesInChunks.keySet());

        for (ChunkPos entityChunk : this.entityOnlyChunks)
        {
            if (this.boxesInChunks.containsKey(entityChunk) == false)
            {
                this.pendingChunks.add(entityChunk);
            }
        }

        this.sortChunkList();
    }

    @Override
    public boolean canExecute()
    {
        return super.canExecute() && this.schematicWorld != null;
    }

    protected void addPlacement(SchematicPlacement placement, LayerRange range)
    {
        this.addPlacement(placement, snapshotLayerRange(range));
    }

    protected void addPlacement(SchematicPlacement placement,
                                @Nullable SchematicPlacementBounds.LayerBoundsSnapshot snapshot)
    {
        if (this.clientWorld == null)
        {
            return;
        }

        final int worldMinY = this.clientWorld.getBottomY();
        final int worldMaxY = this.clientWorld.getTopY() - 1;
        Set<ChunkPos> touchedChunks = placement.getTouchedChunks();
        Set<ChunkPos> addedChunks = new HashSet<>();

        for (ChunkPos pos : touchedChunks)
        {
            int count = 0;

            for (IntBoundingBox box : placement.getBoxesWithinChunk(pos.x, pos.z).values())
            {
                SchematicPlacementBounds.ClampedBox clamped = SchematicPlacementBounds.intersect(
                        box.minX, box.minY, box.minZ,
                        box.maxX, box.maxY, box.maxZ,
                        worldMinY, worldMaxY,
                        snapshot);

                if (clamped.isEmpty() == false)
                {
                    this.boxesInChunks.put(pos, new IntBoundingBox(
                            clamped.minX, clamped.minY, clamped.minZ,
                            clamped.maxX, clamped.maxY, clamped.maxZ));
                    ++count;
                }
            }

            if (count > 0)
            {
                addedChunks.add(pos);
                this.onChunkAddedForHandling(pos, placement);
            }
        }

        if (this.includeEntityOnlyChunks() &&
            this.ignoreEntities == false &&
            placement.ignoreEntities() == false &&
            SchematicPlacementBounds.hasEmptyLayerRange(snapshot) == false)
        {
            BlockPos origin = placement.getOrigin();

            for (Map.Entry<String, SubRegionPlacement> entry : placement.getEnabledRelativeSubRegionPlacements().entrySet())
            {
                SubRegionPlacement subPlacement = entry.getValue();

                if (subPlacement == null || subPlacement.ignoreEntities())
                {
                    continue;
                }

                List<EntityInfo> entityList = placement.getSchematic().getEntityListForRegion(entry.getKey());

                if (entityList == null || entityList.isEmpty())
                {
                    continue;
                }

                BlockPos regionPosRelTransformed = PositionUtils.getTransformedBlockPos(
                        subPlacement.getPos(), placement.getMirror(), placement.getRotation());
                final int offX = regionPosRelTransformed.getX() + origin.getX();
                final int offY = regionPosRelTransformed.getY() + origin.getY();
                final int offZ = regionPosRelTransformed.getZ() + origin.getZ();

                for (EntityInfo info : entityList)
                {
                    if (info == null || info.posVec == null || info.nbt == null)
                    {
                        continue;
                    }

                    Vec3d pos = PositionUtils.getTransformedPosition(info.posVec, placement.getMirror(), placement.getRotation());
                    pos = PositionUtils.getTransformedPosition(pos, subPlacement.getMirror(), subPlacement.getRotation());
                    double x = pos.x + offX;
                    double y = pos.y + offY;
                    double z = pos.z + offZ;

                    if (Double.isFinite(x) == false || Double.isFinite(z) == false)
                    {
                        continue;
                    }

                    double fx = Math.floor(x);
                    double fz = Math.floor(z);

                    if (fx < Integer.MIN_VALUE || fx > Integer.MAX_VALUE || fz < Integer.MIN_VALUE || fz > Integer.MAX_VALUE)
                    {
                        continue;
                    }

                    int chunkX = ((int) fx) >> 4;
                    int chunkZ = ((int) fz) >> 4;
                    ChunkPos entityChunk = new ChunkPos(chunkX, chunkZ);

                    if (addedChunks.contains(entityChunk) == false &&
                        SchematicPlacementBounds.isEntityWithinChunkAndLayer(x, y, z, chunkX, chunkZ, snapshot))
                    {
                        addedChunks.add(entityChunk);
                        this.entityOnlyChunks.add(entityChunk);
                        this.onChunkAddedForHandling(entityChunk, placement);
                    }
                }
            }
        }
    }

    protected void onChunkAddedForHandling(ChunkPos pos, SchematicPlacement placement)
    {
    }

    @Override
    protected boolean canProcessChunk(ChunkPos pos)
    {
        if (this.schematicWorld.getChunkProvider().isChunkLoaded(pos.x, pos.z) == false ||
            DataManager.getSchematicPlacementManager().hasPendingRebuildFor(pos))
        {
            return false;
        }

        // Chunk exists in the schematic world, and all the surrounding chunks are loaded in the client world, good to go
        return this.areSurroundingChunksLoaded(pos, this.clientWorld, 1);
    }
}
