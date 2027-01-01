package fi.dy.masa.litematica.schematic.verifier;

import com.google.common.collect.ArrayListMultimap;
import com.google.common.collect.HashMultimap;
import com.google.common.collect.Lists;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.render.infohud.IInfoHudRenderer;
import fi.dy.masa.litematica.render.infohud.InfoHud;
import fi.dy.masa.litematica.render.infohud.RenderPhase;
import fi.dy.masa.litematica.scheduler.TaskScheduler;
import fi.dy.masa.litematica.scheduler.tasks.TaskBase;
import fi.dy.masa.litematica.scheduler.tasks.TaskPasteSchematicPerChunkBase;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement;
import fi.dy.masa.litematica.util.BlockInfoListType;
import fi.dy.masa.litematica.util.ItemUtils;
import fi.dy.masa.litematica.util.PositionUtils;
import fi.dy.masa.litematica.util.SchematicPlacementBounds;
import fi.dy.masa.litematica.util.WorldUtils;
import fi.dy.masa.litematica.world.WorldSchematic;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.interfaces.ICompletionListener;
import fi.dy.masa.malilib.util.Color4f;
import fi.dy.masa.malilib.util.IntBoundingBox;
import fi.dy.masa.malilib.util.LayerRange;
import fi.dy.masa.malilib.util.StringUtils;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.registry.Registry;
import net.minecraft.world.chunk.Chunk;
import org.apache.commons.lang3.tuple.MutablePair;
import org.apache.commons.lang3.tuple.Pair;

import javax.annotation.Nullable;
import java.util.*;

public class SchematicVerifier extends TaskBase implements IInfoHudRenderer
{
    private static final List<SchematicVerifier> ACTIVE_VERIFIERS = new ArrayList<>();

    private final MutablePair<BlockState, BlockState> mutablePair = new MutablePair<>();
    private final BlockPos.Mutable mutablePos = new BlockPos.Mutable();
    private final PositionUtils.BlockPosComparator blockPosComparator = new PositionUtils.BlockPosComparator();

    private final ArrayListMultimap<Pair<BlockState, BlockState>, BlockPos> missingBlocksPositions = ArrayListMultimap.create();
    private final ArrayListMultimap<Pair<BlockState, BlockState>, BlockPos> extraBlocksPositions = ArrayListMultimap.create();
    private final ArrayListMultimap<Pair<BlockState, BlockState>, BlockPos> wrongBlocksPositions = ArrayListMultimap.create();
    private final ArrayListMultimap<Pair<BlockState, BlockState>, BlockPos> wrongStatesPositions = ArrayListMultimap.create();
    private final Object2IntOpenHashMap<BlockState> correctStateCounts = new Object2IntOpenHashMap<>();
    private final Object2ObjectOpenHashMap<BlockPos, BlockMismatch> blockMismatches = new Object2ObjectOpenHashMap<>();
    private final HashSet<Pair<BlockState, BlockState>> ignoredMismatches = new HashSet<>();
    private final List<BlockPos> missingBlocksPositionsClosest = new ArrayList<>();
    private final List<BlockPos> extraBlocksPositionsClosest = new ArrayList<>();
    private final List<BlockPos> mismatchedBlocksPositionsClosest = new ArrayList<>();
    private final List<BlockPos> mismatchedStatesPositionsClosest = new ArrayList<>();
    private final Set<MismatchType> selectedCategories = new HashSet<>();
    private final HashMultimap<MismatchType, BlockMismatch> selectedEntries = HashMultimap.create();
    private final Set<ChunkPos> requiredChunks = new HashSet<>();
    private final Set<BlockPos> recheckQueue = new HashSet<>();
    private final MinecraftClient mc = MinecraftClient.getInstance();
    private ClientWorld worldClient;
    private WorldSchematic worldSchematic;
    private SchematicPlacement schematicPlacement;
    @Nullable private BlockPos snapshotOrigin;
    @Nullable private BlockRotation snapshotRotation;
    @Nullable private BlockMirror snapshotMirror;
    private Map<String, SubRegionSnapshot> snapshotSubRegions = Collections.emptyMap();
    @Nullable private SchematicPlacementBounds.LayerBoundsSnapshot snapshotLayerRange;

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
    private final List<MismatchRenderPos> mismatchPositionsForRender = new ArrayList<>();
    private final List<BlockPos> mismatchBlockPositionsForRender = new ArrayList<>();
    private SortCriteria sortCriteria = SortCriteria.NAME_EXPECTED;
    private boolean sortReverse;
    private boolean verificationStarted;
    private boolean verificationActive;
    private boolean shouldRenderInfoHud = true;
    private int totalRequiredChunks;
    private int schematicBlocks;
    private int clientBlocks;
    private int correctStatesCount;

    public SchematicVerifier()
    {
        this.name = StringUtils.translate("litematica.gui.label.schematic_verifier.verifier");
    }

    public static void clearActiveVerifiers()
    {
        for (SchematicVerifier verifier : new ArrayList<>(ACTIVE_VERIFIERS))
        {
            verifier.reset();
        }

        ACTIVE_VERIFIERS.clear();
    }

    public static void removeForPlacement(@Nullable SchematicPlacement placement)
    {
        if (placement == null)
        {
            return;
        }

        for (SchematicVerifier verifier : new ArrayList<>(ACTIVE_VERIFIERS))
        {
            if (verifier != null && verifier.schematicPlacement == placement)
            {
                verifier.reset();
            }
        }
    }

    public static void markVerifierBlockChanges(BlockPos pos)
    {
        for (int i = 0; i < ACTIVE_VERIFIERS.size(); ++i)
        {
            ACTIVE_VERIFIERS.get(i).markBlockChanged(pos);
        }
    }

    @Override
    public boolean getShouldRenderText(RenderPhase phase)
    {
        return this.shouldRenderInfoHud && phase == RenderPhase.POST &&
               Configs.InfoOverlays.VERIFIER_OVERLAY_ENABLED.getBooleanValue();
    }

    public void toggleShouldRenderInfoHUD()
    {
        this.shouldRenderInfoHud = ! this.shouldRenderInfoHud;
    }

    public boolean isActive()
    {
        return this.verificationActive;
    }

    public boolean isPaused()
    {
        return this.verificationStarted && this.verificationActive == false && this.finished == false;
    }

    public boolean isFinished()
    {
        return this.finished;
    }

    public int getTotalChunks()
    {
        return this.totalRequiredChunks;
    }

    public int getUnseenChunks()
    {
        return this.requiredChunks.size();
    }

    public int getSchematicTotalBlocks()
    {
        return this.schematicBlocks;
    }

    public int getRealWorldTotalBlocks()
    {
        return this.clientBlocks;
    }

    public int getMissingBlocks()
    {
        return this.missingBlocksPositions.size();
    }

    public int getExtraBlocks()
    {
        return this.extraBlocksPositions.size();
    }

    public int getMismatchedBlocks()
    {
        return this.wrongBlocksPositions.size();
    }

    public int getMismatchedStates()
    {
        return this.wrongStatesPositions.size();
    }

    public int getCorrectStatesCount()
    {
        return this.correctStatesCount;
    }

    public int getTotalErrors()
    {
        return this.getMismatchedBlocks() +
                this.getMismatchedStates() +
                this.getExtraBlocks() +
                this.getMissingBlocks();
    }

    public SortCriteria getSortCriteria()
    {
        return this.sortCriteria;
    }

    public boolean getSortInReverse()
    {
        return this.sortReverse;
    }

    public void setSortCriteria(SortCriteria criteria)
    {
        if (this.sortCriteria == criteria)
        {
            this.sortReverse = ! this.sortReverse;
        }
        else
        {
            this.sortCriteria = criteria;
            this.sortReverse = criteria != SortCriteria.COUNT;
        }
    }

    public void toggleMismatchCategorySelected(MismatchType type)
    {
        if (type == MismatchType.CORRECT_STATE)
        {
            return;
        }

        if (this.selectedCategories.contains(type))
        {
            this.selectedCategories.remove(type);
        }
        else
        {
            this.selectedCategories.add(type);

            // Remove any existing selected individual entries within this category
            this.removeSelectedEntriesOfType(type);
        }

        this.updateMismatchOverlays();
    }

    public void toggleMismatchEntrySelected(BlockMismatch mismatch)
    {
        MismatchType type = mismatch.mismatchType;

        if (this.selectedEntries.containsValue(mismatch))
        {
            this.selectedEntries.remove(type, mismatch);
        }
        else
        {
            this.selectedCategories.remove(type);
            this.selectedEntries.put(type, mismatch);
        }

        this.updateMismatchOverlays();
    }

    private void removeSelectedEntriesOfType(MismatchType type)
    {
        this.selectedEntries.removeAll(type);
    }

    public boolean isMismatchCategorySelected(MismatchType type)
    {
        return this.selectedCategories.contains(type);
    }

    public boolean isMismatchEntrySelected(BlockMismatch mismatch)
    {
        return this.selectedEntries.containsValue(mismatch);
    }

    private void clearActiveMismatchRenderPositions()
    {
        this.mismatchPositionsForRender.clear();
        this.mismatchBlockPositionsForRender.clear();
        this.infoHudLines = Collections.emptyList();
    }

    public List<MismatchRenderPos> getSelectedMismatchPositionsForRender()
    {
        return this.mismatchPositionsForRender;
    }

    public List<BlockPos> getSelectedMismatchBlockPositionsForRender()
    {
        return this.mismatchBlockPositionsForRender;
    }

    @Override
    public boolean canExecute()
    {
        return this.mc != null &&
               this.mc.world != null &&
               this.worldClient != null &&
               this.worldSchematic != null &&
               this.isPlacementValid();
    }

    private boolean isPlacementValid()
    {
        if (this.schematicPlacement == null || this.schematicPlacement.isEnabled() == false)
        {
            return false;
        }

        if (DataManager.getSchematicPlacementManager().getAllSchematicsPlacements().contains(this.schematicPlacement) == false)
        {
            return false;
        }

        if (Objects.equals(this.snapshotOrigin, this.schematicPlacement.getOrigin()) == false ||
            this.snapshotRotation != this.schematicPlacement.getRotation() ||
            this.snapshotMirror != this.schematicPlacement.getMirror())
        {
            return false;
        }

        if (this.snapshotLayerRange != null)
        {
            if (this.schematicPlacement.getSchematicVerifierType() != BlockInfoListType.RENDER_LAYERS ||
                Objects.equals(this.snapshotLayerRange, TaskPasteSchematicPerChunkBase.snapshotLayerRange(DataManager.getRenderLayerRange())) == false)
            {
                return false;
            }
        }
        else if (this.schematicPlacement.getSchematicVerifierType() == BlockInfoListType.RENDER_LAYERS)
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

    private void snapshotPlacement(@Nullable SchematicPlacement placement)
    {
        if (placement == null)
        {
            this.snapshotOrigin = null;
            this.snapshotRotation = null;
            this.snapshotMirror = null;
            this.snapshotSubRegions = Collections.emptyMap();
            this.snapshotLayerRange = null;
            return;
        }

        this.snapshotOrigin = placement.getOrigin();
        this.snapshotRotation = placement.getRotation();
        this.snapshotMirror = placement.getMirror();
        this.snapshotLayerRange = placement.getSchematicVerifierType() == BlockInfoListType.RENDER_LAYERS
                ? TaskPasteSchematicPerChunkBase.snapshotLayerRange(DataManager.getRenderLayerRange())
                : null;
        Map<String, SubRegionSnapshot> snapshots = new HashMap<>();

        for (SubRegionPlacement subRegion : placement.getAllSubRegionsPlacements())
        {
            if (subRegion != null && subRegion.isEnabled())
            {
                snapshots.put(subRegion.getName(), new SubRegionSnapshot(subRegion));
            }
        }

        this.snapshotSubRegions = Collections.unmodifiableMap(snapshots);
    }

    @Override
    public boolean shouldRemove()
    {
        return this.canExecute() == false;
    }

    @Override
    public boolean execute()
    {
        this.verifyChunks();
        this.checkChangedPositions();
        return false;
    }

    @Override
    public void stop()
    {
        // Don't call notifyListeners; unregister cleanly without recursive removeTask().
        this.clearDataInternal();
        this.clearReferences();
    }

    public void startVerification(ClientWorld worldClient, WorldSchematic worldSchematic,
            SchematicPlacement schematicPlacement, ICompletionListener completionListener)
    {
        this.reset();
        this.clearCancelled();

        this.worldClient = worldClient;
        this.worldSchematic = worldSchematic;
        this.schematicPlacement = schematicPlacement;
        this.snapshotPlacement(schematicPlacement);

        this.setCompletionListener(completionListener);
        this.requiredChunks.addAll(schematicPlacement.getTouchedChunks());
        this.totalRequiredChunks = this.requiredChunks.size();
        this.verificationStarted = true;

        TaskScheduler.getInstanceClient().scheduleTask(this, 10);
        InfoHud.getInstance().addInfoHudRenderer(this, true);
        ACTIVE_VERIFIERS.add(this);

        this.verificationActive = true;

        this.updateRequiredChunksStringList();
    }

    public void resume()
    {
        if (this.verificationStarted)
        {
            this.verificationActive = true;
            this.updateRequiredChunksStringList();
        }
    }

    public void stopVerification()
    {
        this.verificationActive = false;
    }

    public void reset()
    {
        this.stopVerification();
        this.clearReferences();
        this.clearData();
    }

    private void clearReferences()
    {
        this.worldClient = null;
        this.worldSchematic = null;
        this.schematicPlacement = null;
        this.snapshotOrigin = null;
        this.snapshotRotation = null;
        this.snapshotMirror = null;
        this.snapshotSubRegions = Collections.emptyMap();
        this.snapshotLayerRange = null;
    }

    private void clearData()
    {
        this.clearDataInternal();
        TaskScheduler.getInstanceClient().removeTask(this);
    }

    private void clearDataInternal()
    {
        this.verificationActive = false;
        this.verificationStarted = false;
        this.finished = false;
        this.totalRequiredChunks = 0;
        this.correctStatesCount = 0;
        this.schematicBlocks = 0;
        this.clientBlocks = 0;
        this.requiredChunks.clear();
        this.recheckQueue.clear();

        this.missingBlocksPositions.clear();
        this.extraBlocksPositions.clear();
        this.wrongBlocksPositions.clear();
        this.wrongStatesPositions.clear();
        this.blockMismatches.clear();
        this.correctStateCounts.clear();
        this.selectedCategories.clear();
        this.selectedEntries.clear();
        this.mismatchBlockPositionsForRender.clear();
        this.mismatchPositionsForRender.clear();

        ACTIVE_VERIFIERS.remove(this);
        InfoHud.getInstance().removeInfoHudRenderer(this, false);
        this.clearActiveMismatchRenderPositions();
    }

    public void markBlockChanged(BlockPos pos)
    {
        if (this.finished && pos != null)
        {
            BlockMismatch mismatch = this.blockMismatches.get(pos);

            if (mismatch != null)
            {
                this.recheckQueue.add(pos.toImmutable());
            }
        }
    }

    private void checkChangedPositions()
    {
        if (this.worldClient == null || this.worldSchematic == null)
        {
            return;
        }

        if (this.finished && this.recheckQueue.isEmpty() == false)
        {
            Iterator<BlockPos> iter = this.recheckQueue.iterator();

            while (iter.hasNext())
            {
                BlockPos pos = iter.next();
                @SuppressWarnings("deprecation")
                boolean isLoadedClient = this.worldClient.isChunkLoaded(pos);
                @SuppressWarnings("deprecation")
                boolean isLoadedSchematic = this.worldSchematic.isChunkLoaded(pos);

                if (isLoadedClient && isLoadedSchematic)
                {
                    BlockMismatch mismatch = this.blockMismatches.get(pos);

                    if (mismatch != null)
                    {
                        this.blockMismatches.remove(pos);

                        BlockState stateFound = this.worldClient.getBlockState(pos);
                        this.mutablePair.setLeft(mismatch.stateExpected);
                        this.mutablePair.setRight(mismatch.stateFound);

                        ArrayListMultimap<Pair<BlockState, BlockState>, BlockPos> map = this.getMapForMismatchType(mismatch.mismatchType);

                        if (map != null)
                        {
                            map.remove(this.mutablePair, pos);
                        }

                        this.checkBlockStates(pos.getX(), pos.getY(), pos.getZ(), mismatch.stateExpected, stateFound);

                        if (stateFound.isAir() == false && mismatch.stateFound.isAir())
                        {
                            this.clientBlocks++;
                        }
                    }
                    else
                    {
                        BlockState stateExpected = this.worldSchematic.getBlockState(pos);
                        BlockState stateFound = this.worldClient.getBlockState(pos);
                        this.checkBlockStates(pos.getX(), pos.getY(), pos.getZ(), stateExpected, stateFound);
                    }

                    iter.remove();
                }
            }

            if (this.recheckQueue.isEmpty())
            {
                this.updateMismatchOverlays();
            }
        }
    }

    private ArrayListMultimap<Pair<BlockState, BlockState>, BlockPos> getMapForMismatchType(MismatchType mismatchType)
    {
        switch (mismatchType)
        {
            case MISSING:
                return this.missingBlocksPositions;
            case EXTRA:
                return this.extraBlocksPositions;
            case WRONG_BLOCK:
                return this.wrongBlocksPositions;
            case WRONG_STATE:
                return this.wrongStatesPositions;
            default:
                return null;
        }
    }

    private boolean verifyChunks()
    {
        if (this.worldClient == null || this.worldSchematic == null || this.schematicPlacement == null)
        {
            return false;
        }

        if (this.verificationActive)
        {
            Iterator<ChunkPos> iter = this.requiredChunks.iterator();
            boolean checkedSome = false;

            while (iter.hasNext())
            {
                if ((System.nanoTime() - DataManager.getClientTickStartTime()) >= 50000000L)
                {
                    break;
                }

                ChunkPos pos = iter.next();

                if (DataManager.getSchematicPlacementManager().hasPendingRebuildFor(pos))
                {
                    continue;
                }
                int count = 0;

                for (int cx = pos.x - 1; cx <= pos.x + 1; ++cx)
                {
                    for (int cz = pos.z - 1; cz <= pos.z + 1; ++cz)
                    {
                        if (WorldUtils.isClientChunkLoaded(this.worldClient, cx, cz))
                        {
                            ++count;
                        }
                    }
                }

                // Require the surrounding chunks in the client world to be loaded as well
                if (count == 9 && this.worldSchematic.getChunkProvider().isChunkLoaded(pos.x, pos.z))
                {
                    Chunk chunkClient = this.worldClient.getChunk(pos.x, pos.z);
                    Chunk chunkSchematic = this.worldSchematic.getChunk(pos.x, pos.z);
                    Map<String, IntBoundingBox> boxes = this.schematicPlacement.getBoxesWithinChunk(pos.x, pos.z);

                    for (IntBoundingBox box : boxes.values())
                    {
                        this.verifyChunk(chunkClient, chunkSchematic, box);
                    }

                    iter.remove();
                    checkedSome = true;
                }
            }

            if (checkedSome)
            {
                this.updateRequiredChunksStringList();
            }

            if (this.requiredChunks.isEmpty())
            {
                this.verificationActive = false;
                this.verificationStarted = false;
                this.finished = true;

                this.notifyListener();
            }
        }

        return this.verificationActive == false; // finished or stopped
    }

    public void ignoreStateMismatch(BlockMismatch mismatch)
    {
        this.ignoreStateMismatch(mismatch, true);
    }

    private void ignoreStateMismatch(BlockMismatch mismatch, boolean updateOverlay)
    {
        Pair<BlockState, BlockState> ignore = Pair.of(mismatch.stateExpected, mismatch.stateFound);

        if (this.ignoredMismatches.contains(ignore) == false)
        {
            this.ignoredMismatches.add(ignore);
            this.getMapForMismatchType(mismatch.mismatchType).removeAll(ignore);

            Iterator<Map.Entry<BlockPos, BlockMismatch>> iter = this.blockMismatches.entrySet().iterator();

            while (iter.hasNext())
            {
                Map.Entry<BlockPos, BlockMismatch> entry = iter.next();

                if (entry.getValue().equals(mismatch))
                {
                    iter.remove();
                }
            }
        }

        if (updateOverlay)
        {
            this.updateMismatchOverlays();
        }
    }

    public void addIgnoredStateMismatches(Collection<BlockMismatch> ignore)
    {
        for (BlockMismatch mismatch : ignore)
        {
            this.ignoreStateMismatch(mismatch, false);
        }

        this.updateMismatchOverlays();
    }

    public void resetIgnoredStateMismatches()
    {
        this.ignoredMismatches.clear();
    }

    public Set<Pair<BlockState, BlockState>> getIgnoredMismatches()
    {
        return this.ignoredMismatches;
    }

    public Object2IntOpenHashMap<BlockState> getCorrectStates()
    {
        return this.correctStateCounts;
    }

    @Nullable
    public BlockMismatch getMismatchForPosition(BlockPos pos)
    {
        return this.blockMismatches.get(pos);
    }

    public List<BlockMismatch> getMismatchOverviewFor(MismatchType type)
    {
        List<BlockMismatch> list = new ArrayList<>();

        if (type == MismatchType.ALL)
        {
            return this.getMismatchOverviewCombined();
        }
        else
        {
            this.addCountFor(type, this.getMapForMismatchType(type), list);
        }

        return list;
    }

    public List<BlockMismatch> getMismatchOverviewCombined()
    {
        List<BlockMismatch> list = new ArrayList<>();

        this.addCountFor(MismatchType.MISSING, this.missingBlocksPositions, list);
        this.addCountFor(MismatchType.EXTRA, this.extraBlocksPositions, list);
        this.addCountFor(MismatchType.WRONG_BLOCK, this.wrongBlocksPositions, list);
        this.addCountFor(MismatchType.WRONG_STATE, this.wrongStatesPositions, list);

        Collections.sort(list);

        return list;
    }

    private void addCountFor(MismatchType mismatchType, ArrayListMultimap<Pair<BlockState, BlockState>, BlockPos> map, List<BlockMismatch> list)
    {
        for (Pair<BlockState, BlockState> pair : map.keySet())
        {
            list.add(new BlockMismatch(mismatchType, pair.getLeft(), pair.getRight(), map.get(pair).size()));
        }
    }

    public List<Pair<BlockState, BlockState>> getIgnoredStateMismatchPairs(GuiBase gui)
    {
        List<Pair<BlockState, BlockState>> list = Lists.newArrayList(this.ignoredMismatches);

        try
        {
            Collections.sort(list, new Comparator<Pair<BlockState, BlockState>>() {
                @Override
                public int compare(Pair<BlockState, BlockState> o1, Pair<BlockState, BlockState> o2)
                {
                    String name1 = Registry.BLOCK.getId(o1.getLeft().getBlock()).toString();
                    String name2 = Registry.BLOCK.getId(o2.getLeft().getBlock()).toString();

                    int val = name1.compareTo(name2);

                    if (val < 0)
                    {
                        return -1;
                    }
                    else if (val > 0)
                    {
                        return 1;
                    }
                    else
                    {
                        name1 = Registry.BLOCK.getId(o1.getRight().getBlock()).toString();
                        name2 = Registry.BLOCK.getId(o2.getRight().getBlock()).toString();

                        return name1.compareTo(name2);
                    }
                }
            });
        }
        catch (Exception e)
        {
            gui.addMessage(MessageType.ERROR, "litematica.error.generic.failed_to_sort_list_of_ignored_states");
        }

        return list;
    }

    private boolean verifyChunk(Chunk chunkClient, Chunk chunkSchematic, IntBoundingBox box)
    {
        LayerRange range = DataManager.getRenderLayerRange();
        Direction.Axis axis = range.getAxis();
        boolean ranged = this.schematicPlacement.getSchematicVerifierType() == BlockInfoListType.RENDER_LAYERS;

        final int startX = ranged && axis == Direction.Axis.X ? Math.max(box.minX, range.getLayerMin()) : box.minX;
        final int startY = ranged && axis == Direction.Axis.Y ? Math.max(box.minY, range.getLayerMin()) : box.minY;
        final int startZ = ranged && axis == Direction.Axis.Z ? Math.max(box.minZ, range.getLayerMin()) : box.minZ;
        final int endX = ranged && axis == Direction.Axis.X ? Math.min(box.maxX, range.getLayerMax()) : box.maxX;
        final int endY = ranged && axis == Direction.Axis.Y ? Math.min(box.maxY, range.getLayerMax()) : box.maxY;
        final int endZ = ranged && axis == Direction.Axis.Z ? Math.min(box.maxZ, range.getLayerMax()) : box.maxZ;

        for (int y = startY; y <= endY; ++y)
        {
            for (int z = startZ; z <= endZ; ++z)
            {
                for (int x = startX; x <= endX; ++x)
                {
                    this.mutablePos.set(x, y, z);
                    BlockState stateClient = chunkClient.getBlockState(this.mutablePos);
                    BlockState stateSchematic = chunkSchematic.getBlockState(this.mutablePos);

                    this.checkBlockStates(x, y, z, stateSchematic, stateClient);

                    if (stateSchematic.isAir() == false)
                    {
                        this.schematicBlocks++;
                    }

                    if (stateClient.isAir() == false)
                    {
                        this.clientBlocks++;
                    }
                }
            }
        }

        return true;
    }

    private void checkBlockStates(int x, int y, int z, BlockState stateSchematic, BlockState stateClient)
    {
        BlockPos pos = new BlockPos(x, y, z);

        if (stateClient != stateSchematic && (stateClient.isAir() == false || stateSchematic.isAir() == false))
        {
            this.mutablePair.setLeft(stateSchematic);
            this.mutablePair.setRight(stateClient);

            if (this.ignoredMismatches.contains(this.mutablePair) == false)
            {
                BlockMismatch mismatch = null;

                if (stateSchematic.isAir() == false)
                {
                    if (stateClient.isAir())
                    {
                        mismatch = new BlockMismatch(MismatchType.MISSING, stateSchematic, stateClient, 1);
                        this.missingBlocksPositions.put(Pair.of(stateSchematic, stateClient), pos);
                    }
                    else
                    {
                        if (stateSchematic.getBlock() != stateClient.getBlock())
                        {
                            mismatch = new BlockMismatch(MismatchType.WRONG_BLOCK, stateSchematic, stateClient, 1);
                            this.wrongBlocksPositions.put(Pair.of(stateSchematic, stateClient), pos);
                        }
                        else
                        {
                            mismatch = new BlockMismatch(MismatchType.WRONG_STATE, stateSchematic, stateClient, 1);
                            this.wrongStatesPositions.put(Pair.of(stateSchematic, stateClient), pos);
                        }
                    }
                }
                else if (Configs.Visuals.IGNORE_EXISTING_FLUIDS.getBooleanValue() == false || stateClient.getMaterial().isLiquid() == false)
                {
                    mismatch = new BlockMismatch(MismatchType.EXTRA, stateSchematic, stateClient, 1);
                    this.extraBlocksPositions.put(Pair.of(stateSchematic, stateClient), pos);
                }

                if (mismatch != null)
                {
                    this.blockMismatches.put(pos, mismatch);

                    if (this.worldClient != null)
                    {
                        ItemUtils.setItemForBlock(this.worldClient, pos, stateClient);
                    }

                    if (this.worldSchematic != null)
                    {
                        ItemUtils.setItemForBlock(this.worldSchematic, pos, stateSchematic);
                    }
                }
            }
        }
        else
        {
            if (this.worldClient != null)
            {
                ItemUtils.setItemForBlock(this.worldClient, pos, stateClient);
            }

            this.correctStateCounts.addTo(stateClient, 1);

            if (stateSchematic.isAir() == false)
            {
                ++this.correctStatesCount;
            }
        }
    }

    private void updateMismatchOverlays()
    {
        if (this.mc.player != null)
        {
            int maxEntries = Configs.InfoOverlays.VERIFIER_ERROR_HILIGHT_MAX_POSITIONS.getIntegerValue();

            // This needs to happen first
            BlockPos centerPos = new BlockPos(this.mc.player.getPos());
            this.updateClosestPositions(centerPos, maxEntries);
            this.combineClosestPositions(centerPos, maxEntries);

            // Only one category selected, show the title
            if (this.selectedCategories.size() == 1 && this.selectedEntries.size() == 0)
            {
                MismatchType type = this.mismatchPositionsForRender.size() > 0 ? this.mismatchPositionsForRender.get(0).type : null;
                this.updateMismatchPositionStringList(type, this.mismatchPositionsForRender);
            }
            else
            {
                this.updateMismatchPositionStringList(null, this.mismatchPositionsForRender);
            }
        }
    }

    private void updateClosestPositions(BlockPos centerPos, int maxEntries)
    {
        this.blockPosComparator.setReferencePosition(centerPos);
        this.blockPosComparator.setClosestFirst(true);

        this.addAndSortPositions(MismatchType.WRONG_BLOCK,  this.wrongBlocksPositions, this.mismatchedBlocksPositionsClosest, maxEntries);
        this.addAndSortPositions(MismatchType.WRONG_STATE,  this.wrongStatesPositions, this.mismatchedStatesPositionsClosest, maxEntries);
        this.addAndSortPositions(MismatchType.EXTRA,        this.extraBlocksPositions, this.extraBlocksPositionsClosest, maxEntries);
        this.addAndSortPositions(MismatchType.MISSING,      this.missingBlocksPositions, this.missingBlocksPositionsClosest, maxEntries);
    }

    private void addAndSortPositions(MismatchType type,
            ArrayListMultimap<Pair<BlockState, BlockState>, BlockPos> sourceMap,
            List<BlockPos> listOut, int maxEntries)
    {
        listOut.clear();

        if (maxEntries <= 0)
        {
            return;
        }

        // Keep only the closest maxEntries positions using a bounded max-heap to avoid sorting/copying huge mismatch sets.
        PriorityQueue<BlockPos> closest = new PriorityQueue<>(Math.min(maxEntries, 1024), this.blockPosComparator.reversed());

        if (this.selectedCategories.contains(type))
        {
            for (BlockPos pos : sourceMap.values())
            {
                this.offerBoundedClosest(closest, pos, maxEntries);
            }
        }
        else
        {
            Collection<BlockMismatch> mismatches = this.selectedEntries.get(type);

            for (BlockMismatch mismatch : mismatches)
            {
                this.mutablePair.setLeft(mismatch.stateExpected);
                this.mutablePair.setRight(mismatch.stateFound);

                for (BlockPos pos : sourceMap.get(this.mutablePair))
                {
                    this.offerBoundedClosest(closest, pos, maxEntries);
                }
            }
        }

        listOut.addAll(closest);
        listOut.sort(this.blockPosComparator);
    }

    private void offerBoundedClosest(PriorityQueue<BlockPos> closest, BlockPos pos, int maxEntries)
    {
        if (closest.size() < maxEntries)
        {
            closest.offer(pos);
        }
        else if (this.blockPosComparator.compare(pos, closest.peek()) < 0)
        {
            closest.poll();
            closest.offer(pos);
        }
    }

    private void combineClosestPositions(BlockPos centerPos, int maxEntries)
    {
        this.mismatchPositionsForRender.clear();
        this.mismatchBlockPositionsForRender.clear();

        List<MismatchRenderPos> tempList = new ArrayList<>();

        this.getMismatchRenderPositionFor(MismatchType.WRONG_BLOCK, tempList);
        this.getMismatchRenderPositionFor(MismatchType.WRONG_STATE, tempList);
        this.getMismatchRenderPositionFor(MismatchType.EXTRA, tempList);
        this.getMismatchRenderPositionFor(MismatchType.MISSING, tempList);

        Collections.sort(tempList, new RenderPosComparator(centerPos, true));

        final int max = Math.min(maxEntries, tempList.size());

        for (int i = 0; i < max; ++i)
        {
            MismatchRenderPos entry = tempList.get(i);
            this.mismatchPositionsForRender.add(entry);
            this.mismatchBlockPositionsForRender.add(entry.pos);
        }
    }

    private void getMismatchRenderPositionFor(MismatchType type, List<MismatchRenderPos> listOut)
    {
        List<BlockPos> list = this.getClosestMismatchedPositionsFor(type);

        for (BlockPos pos : list)
        {
            listOut.add(new MismatchRenderPos(type, pos));
        }
    }

    private List<BlockPos> getClosestMismatchedPositionsFor(MismatchType type)
    {
        switch (type)
        {
            case MISSING:
                return this.missingBlocksPositionsClosest;
            case EXTRA:
                return this.extraBlocksPositionsClosest;
            case WRONG_BLOCK:
                return this.mismatchedBlocksPositionsClosest;
            case WRONG_STATE:
                return this.mismatchedStatesPositionsClosest;
            default:
                return Collections.emptyList();
        }
    }

    private void updateMismatchPositionStringList(@Nullable MismatchType mismatchType, List<MismatchRenderPos> positionList)
    {
        if (positionList.isEmpty())
        {
            this.infoHudLines = Collections.emptyList();
            return;
        }

        List<String> lines = new ArrayList<>();
        String rst = GuiBase.TXT_RST;

        if (mismatchType != null)
        {
            lines.add(String.format("%s%s%s", mismatchType.getFormattingCode(), mismatchType.getDisplayname(), rst));
        }
        else
        {
            String title = StringUtils.translate("litematica.gui.title.schematic_verifier_errors");
            lines.add(String.format("%s%s%s", GuiBase.TXT_BOLD, title, rst));
        }

        final int count = Math.min(positionList.size(), Configs.InfoOverlays.INFO_HUD_MAX_LINES.getIntegerValue());

        for (int i = 0; i < count; ++i)
        {
            MismatchRenderPos entry = positionList.get(i);
            BlockPos pos = entry.pos;
            String pre = entry.type.getColorCode();
            lines.add(String.format("%sx: %5d, y: %3d, z: %5d%s", pre, pos.getX(), pos.getY(), pos.getZ(), rst));
        }

        this.infoHudLines = List.copyOf(lines);
    }

    public void updateRequiredChunksStringList()
    {
        this.updateInfoHudLinesPendingChunks(this.requiredChunks);
    }

    /**
     * Prepares/caches the strings, and returns a provider for the data.<br>
     * <b>NOTE:</b> This is actually the instance of this class, there are no separate providers for different data types atm!
     */
    /*
    public IInfoHudRenderer getClosestMismatchedPositionListProviderFor(MismatchType type)
    {
        return this;
    }
    */

    public static class BlockMismatch implements Comparable<BlockMismatch>
    {
        public final MismatchType mismatchType;
        public final BlockState stateExpected;
        public final BlockState stateFound;
        public final int count;

        public BlockMismatch(MismatchType mismatchType, BlockState stateExpected, BlockState stateFound, int count)
        {
            this.mismatchType = mismatchType;
            this.stateExpected = stateExpected;
            this.stateFound = stateFound;
            this.count = count;
        }

        @Override
        public int compareTo(BlockMismatch other)
        {
            return this.count > other.count ? -1 : (this.count < other.count ? 1 : 0);
        }

        @Override
        public int hashCode()
        {
            final int prime = 31;
            int result = 1;
            result = prime * result + ((mismatchType == null) ? 0 : mismatchType.hashCode());
            result = prime * result + ((stateExpected == null) ? 0 : stateExpected.hashCode());
            result = prime * result + ((stateFound == null) ? 0 : stateFound.hashCode());
            return result;
        }

        @Override
        public boolean equals(Object obj)
        {
            if (this == obj)
                return true;
            if (obj == null)
                return false;
            if (getClass() != obj.getClass())
                return false;
            BlockMismatch other = (BlockMismatch) obj;
            if (mismatchType != other.mismatchType)
                return false;
            if (stateExpected == null)
            {
                if (other.stateExpected != null)
                    return false;
            }
            else if (stateExpected != other.stateExpected)
                return false;
            if (stateFound == null)
            {
                if (other.stateFound != null)
                    return false;
            }
            else if (stateFound != other.stateFound)
                return false;
            return true;
        }
    }

    public static class MismatchRenderPos
    {
        public final MismatchType type;
        public final BlockPos pos;

        public MismatchRenderPos(MismatchType type, BlockPos pos)
        {
            this.type = type;
            this.pos = pos;
        }
    }

    private static class RenderPosComparator implements Comparator<MismatchRenderPos>
    {
        private final BlockPos posReference;
        private final boolean closestFirst;

        public RenderPosComparator(BlockPos posReference, boolean closestFirst)
        {
            this.posReference = posReference;
            this.closestFirst = closestFirst;
        }

        @Override
        public int compare(MismatchRenderPos pos1, MismatchRenderPos pos2)
        {
            double dist1 = pos1.pos.getSquaredDistance(this.posReference);
            double dist2 = pos2.pos.getSquaredDistance(this.posReference);

            if (dist1 == dist2)
            {
                return 0;
            }

            return dist1 < dist2 == this.closestFirst ? -1 : 1;
        }
    }

    public enum MismatchType
    {
        ALL             (0xFF0000, "litematica.gui.label.schematic_verifier_display_type.all", GuiBase.TXT_WHITE),
        MISSING         (0x00FFFF, "litematica.gui.label.schematic_verifier_display_type.missing", GuiBase.TXT_AQUA),
        EXTRA           (0xFF00CF, "litematica.gui.label.schematic_verifier_display_type.extra", GuiBase.TXT_LIGHT_PURPLE),
        WRONG_BLOCK     (0xFF0000, "litematica.gui.label.schematic_verifier_display_type.wrong_blocks", GuiBase.TXT_RED),
        WRONG_STATE     (0xFFAF00, "litematica.gui.label.schematic_verifier_display_type.wrong_state", GuiBase.TXT_GOLD),
        CORRECT_STATE   (0x11FF11, "litematica.gui.label.schematic_verifier_display_type.correct_state", GuiBase.TXT_GREEN);

        private final String unlocName;
        private final String colorCode;
        private final Color4f color;

        private MismatchType(int color, String unlocName, String colorCode)
        {
            this.color = Color4f.fromColor(color, 1f);
            this.unlocName = unlocName;
            this.colorCode = colorCode;
        }

        public Color4f getColor()
        {
            return this.color;
        }

        public String getDisplayname()
        {
            return StringUtils.translate(this.unlocName);
        }

        public String getColorCode()
        {
            return this.colorCode;
        }

        public String getFormattingCode()
        {
            return this.colorCode + GuiBase.TXT_BOLD;
        }
    }

    public enum SortCriteria
    {
        NAME_EXPECTED,
        NAME_FOUND,
        COUNT;
    }
}
