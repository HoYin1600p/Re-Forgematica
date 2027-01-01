package fi.dy.masa.litematica.scheduler.tasks;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.materials.IMaterialList;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement.RequiredEnabled;
import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.litematica.util.BlockInfoListType;
import fi.dy.masa.litematica.util.SchematicPlacementBounds;
import net.minecraft.block.BlockState;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

import javax.annotation.Nullable;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

public class TaskCountBlocksPlacement extends TaskCountBlocksBase
{
    protected final SchematicPlacement schematicPlacement;
    @Nullable private final BlockPos snapshotOrigin;
    @Nullable private final BlockRotation snapshotRotation;
    @Nullable private final BlockMirror snapshotMirror;
    private final boolean snapshotIgnoreEntities;
    private final Map<String, SubRegionSnapshot> snapshotSubRegions;
    private final SchematicPlacementBounds.LayerBoundsSnapshot snapshotLayerRange;

    private static final class SubRegionSnapshot
    {
        private final BlockPos pos;
        private final BlockRotation rotation;
        private final BlockMirror mirror;
        private final boolean enabled;

        SubRegionSnapshot(SubRegionPlacement subRegion)
        {
            this.pos = subRegion.getPos();
            this.rotation = subRegion.getRotation();
            this.mirror = subRegion.getMirror();
            this.enabled = subRegion.isEnabled();
        }

        boolean matches(SubRegionPlacement subRegion)
        {
            return subRegion != null &&
                   Objects.equals(this.pos, subRegion.getPos()) &&
                   this.rotation == subRegion.getRotation() &&
                   this.mirror == subRegion.getMirror() &&
                   this.enabled == subRegion.isEnabled();
        }
    }

    public TaskCountBlocksPlacement(SchematicPlacement schematicPlacement, IMaterialList materialList)
    {
        super(materialList, "litematica.gui.label.task_name.material_list");

        this.schematicPlacement = schematicPlacement;
        this.snapshotLayerRange = TaskPasteSchematicPerChunkBase.snapshotLayerRange(this.layerRange);

        if (schematicPlacement != null)
        {
            this.snapshotOrigin = schematicPlacement.getOrigin();
            this.snapshotRotation = schematicPlacement.getRotation();
            this.snapshotMirror = schematicPlacement.getMirror();
            this.snapshotIgnoreEntities = schematicPlacement.ignoreEntities();
            Map<String, SubRegionSnapshot> snapshots = new HashMap<>();

            for (SubRegionPlacement subRegion : schematicPlacement.getAllSubRegionsPlacements())
            {
                if (subRegion != null && subRegion.isEnabled())
                {
                    snapshots.put(subRegion.getName(), new SubRegionSnapshot(subRegion));
                }
            }

            this.snapshotSubRegions = Collections.unmodifiableMap(snapshots);

            Collection<Box> boxes = schematicPlacement.getSubRegionBoxes(RequiredEnabled.PLACEMENT_ENABLED).values();

            // Filter/clamp the boxes to intersect with the render layer
            if (materialList.getMaterialListType() == BlockInfoListType.RENDER_LAYERS)
            {
                this.addPerChunkBoxes(boxes, DataManager.getRenderLayerRange());
            }
            else
            {
                this.addPerChunkBoxes(boxes);
            }
        }
        else
        {
            this.snapshotOrigin = null;
            this.snapshotRotation = null;
            this.snapshotMirror = null;
            this.snapshotIgnoreEntities = false;
            this.snapshotSubRegions = Collections.emptyMap();
        }
    }

    private boolean matchesPlacementSnapshot()
    {
        if (Objects.equals(this.snapshotOrigin, this.schematicPlacement.getOrigin()) == false ||
            this.snapshotRotation != this.schematicPlacement.getRotation() ||
            this.snapshotMirror != this.schematicPlacement.getMirror() ||
            this.snapshotIgnoreEntities != this.schematicPlacement.ignoreEntities())
        {
            return false;
        }

        int matchedEnabled = 0;

        for (SubRegionPlacement subRegion : this.schematicPlacement.getAllSubRegionsPlacements())
        {
            if (subRegion != null && subRegion.isEnabled())
            {
                SubRegionSnapshot snapshot = this.snapshotSubRegions.get(subRegion.getName());

                if (snapshot == null || snapshot.matches(subRegion) == false)
                {
                    return false;
                }

                ++matchedEnabled;
            }
        }

        return matchedEnabled == this.snapshotSubRegions.size();
    }

    private boolean isPlacementValid()
    {
        return this.schematicPlacement != null &&
               this.schematicPlacement.isEnabled() &&
               DataManager.getSchematicPlacementManager().getAllSchematicsPlacements().contains(this.schematicPlacement) &&
               this.matchesPlacementSnapshot() &&
               Objects.equals(this.snapshotLayerRange, TaskPasteSchematicPerChunkBase.snapshotLayerRange(this.layerRange));
    }

    @Override
    public boolean canExecute()
    {
        return super.canExecute() && this.schematicWorld != null && this.isPlacementValid();
    }

    @Override
    public boolean shouldRemove()
    {
        if (this.isPlacementValid() == false)
        {
            this.finished = false;
            return true;
        }

        return super.shouldRemove();
    }

    @Override
    protected boolean canProcessChunk(ChunkPos pos)
    {
        return super.canProcessChunk(pos) &&
               this.schematicWorld != null &&
               this.schematicWorld.getChunkProvider().isChunkLoaded(pos.x, pos.z) &&
               DataManager.getSchematicPlacementManager().hasPendingRebuildFor(pos) == false;
    }

    @Override
    protected void countAtPosition(BlockPos pos)
    {
        BlockState stateSchematic = this.schematicWorld.getBlockState(pos);

        if (stateSchematic.isAir() == false)
        {
            BlockState stateClient = this.clientWorld.getBlockState(pos);

            this.countsTotal.addTo(stateSchematic, 1);

            if (stateClient.isAir())
            {
                this.countsMissing.addTo(stateSchematic, 1);
            }
            else if (stateClient != stateSchematic)
            {
                this.countsMissing.addTo(stateSchematic, 1);
                this.countsMismatch.addTo(stateSchematic, 1);
            }
        }
    }
}
