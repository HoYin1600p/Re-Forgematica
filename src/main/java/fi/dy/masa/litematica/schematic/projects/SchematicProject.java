package fi.dy.masa.litematica.schematic.projects;

import com.google.common.collect.ImmutableList;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.scheduler.TaskScheduler;
import fi.dy.masa.litematica.scheduler.tasks.TaskPasteSchematicPerChunkBase;
import fi.dy.masa.litematica.scheduler.tasks.TaskPasteSchematicPerChunkCommand;
import fi.dy.masa.litematica.scheduler.tasks.TaskPasteSchematicPerChunkDirect;
import fi.dy.masa.litematica.scheduler.tasks.TaskSaveSchematic;
import fi.dy.masa.litematica.schematic.LitematicaSchematic;
import fi.dy.masa.litematica.schematic.placement.SchematicPlacement;
import fi.dy.masa.litematica.schematic.placement.SubRegionPlacement;
import fi.dy.masa.litematica.selection.AreaSelection;
import fi.dy.masa.litematica.selection.AreaSelectionSimple;
import fi.dy.masa.litematica.selection.Box;
import fi.dy.masa.litematica.selection.SelectionManager;
import fi.dy.masa.litematica.selection.SelectionMode;
import fi.dy.masa.litematica.util.EntityUtils;
import fi.dy.masa.litematica.util.SchematicPlacementBounds;
import fi.dy.masa.litematica.util.ToolUtils;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.interfaces.ICompletionListener;
import fi.dy.masa.malilib.util.GuiUtils;
import fi.dy.masa.malilib.util.InfoUtils;
import fi.dy.masa.malilib.util.JsonUtils;
import fi.dy.masa.malilib.util.LayerRange;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.apache.commons.io.FileUtils;

import javax.annotation.Nullable;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

public class SchematicProject
{
    private final List<SchematicVersion> versions = new ArrayList<>();
    private final File directory;
    private File projectFile;
    private BlockPos origin = BlockPos.ORIGIN;
    private String projectName = "unnamed";
    private AreaSelection selection = new AreaSelection();
    private AreaSelection lastSeenArea = new AreaSelection();
    private AreaSelectionSimple selectionSimple = new AreaSelectionSimple(true);
    private SelectionMode selectionMode = SelectionMode.SIMPLE;
    private int currentVersionId = -1;
    private boolean saveInProgress;
    private boolean dirty;
    @Nullable
    private SchematicPlacement currentPlacement;

    public SchematicProject(File directory, File projectFile)
    {
        this.directory = directory;
        this.projectFile = projectFile;
    }

    public File getDirectory()
    {
        return this.directory;
    }

    public String getName()
    {
        return this.projectName;
    }

    public int getVersionCount()
    {
        return this.versions.size();
    }

    public int getCurrentVersionId()
    {
        return this.currentVersionId;
    }

    public String getCurrentVersionName()
    {
        SchematicVersion currentVersion = this.getCurrentVersion();
        return currentVersion != null ? currentVersion.getName() : this.getSelection().getName();
    }

    public void setName(String name)
    {
        File newFile = new File(this.directory, name + ".json");

        if (newFile.exists() == false)
        {
            try
            {
                if (this.projectFile.exists())
                {
                    FileUtils.moveFile(this.projectFile, newFile);
                }

                this.projectName = name;
                this.projectFile = newFile;
                this.selection.setName(name);
                this.selectionSimple.setName(name);
                SelectionManager.renameSubRegionBoxIfSingle(this.selection, name);
                SelectionManager.renameSubRegionBoxIfSingle(this.selectionSimple, name);
                this.dirty = true;
            }
            catch (Exception e)
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_projects.failed_to_rename_project_file_exception", newFile.getAbsolutePath());
            }
        }
        else
        {
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_projects.failed_to_rename_project_file_exists", name);
        }
    }

    public void setOrigin(BlockPos origin)
    {
        BlockPos offset = this.selection.getEffectiveOrigin().subtract(this.origin);
        this.selection.moveEntireSelectionTo(origin.add(offset), false);

        offset = this.selectionSimple.getEffectiveOrigin().subtract(this.origin);
        this.selectionSimple.moveEntireSelectionTo(origin.add(offset), false);

        // Forget the old last seen area, it will be invalid after moving the entire project
        this.lastSeenArea = new AreaSelection();

        this.origin = origin;
        SchematicVersion currentVersion = this.getCurrentVersion();

        if (currentVersion != null)
        {
            BlockPos areaPosition = this.origin.add(currentVersion.getAreaOffset());

            if (this.currentPlacement != null)
            {
                this.currentPlacement.setOrigin(areaPosition, InfoUtils.INFO_MESSAGE_CONSUMER);
            }
        }

        this.dirty = true;
    }

    public File getProjectFile()
    {
        return this.projectFile;
    }

    public BlockPos getOrigin()
    {
        return this.origin;
    }

    public AreaSelection getSelection()
    {
        if (this.selectionMode == SelectionMode.SIMPLE)
        {
            return this.selectionSimple;
        }

        return this.selection;
    }

    public SelectionMode getSelectionMode()
    {
        return this.selectionMode;
    }

    public void switchSelectionMode()
    {
        this.selectionMode = this.selectionMode.cycle(true);
        this.dirty = true;
    }

    public ImmutableList<SchematicVersion> getAllVersions()
    {
        return ImmutableList.copyOf(this.versions);
    }

    @Nullable
    public SchematicVersion getCurrentVersion()
    {
        if (this.currentVersionId >= 0 && this.currentVersionId < this.versions.size())
        {
            return this.versions.get(this.currentVersionId);
        }

        return null;
    }

    @Nullable
    public SchematicPlacement getCurrentPlacement()
    {
        return this.currentPlacement;
    }

    private boolean loadAndSwitchPlacement(int versionIndex)
    {
        SchematicVersion version = this.versions.get(versionIndex);
        LitematicaSchematic schematic = LitematicaSchematic.createFromFile(this.directory, version.getFileName());

        if (schematic == null || schematic.hasIncompleteRegions())
        {
            if (schematic == null)
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_projects.failed_to_load_schematic");
            }
            else
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "Cannot load schematic '%s': one or more sub-regions are missing or incomplete.", schematic.getMetadata().getName());
            }

            return false;
        }

        this.removeCurrentPlacement();
        this.currentVersionId = versionIndex;
        this.dirty = true;

        BlockPos areaPosition = this.origin.add(version.getAreaOffset());
        this.currentPlacement = SchematicPlacement.createFor(schematic, areaPosition, version.getName(), true, true);
        this.currentPlacement.setShouldBeSaved(false);
        DataManager.getSchematicPlacementManager().addSchematicPlacement(this.currentPlacement, false);

        long time = schematic.getMetadata().getTimeCreated();

        if (time != version.getTimeStamp())
        {
            version = new SchematicVersion(version.getName(), version.getFileName(), version.getAreaOffset(), version.getVersion(), time);
            this.versions.set(this.currentVersionId, version);
            this.dirty = true;
        }

        return true;
    }

    private static boolean placementMatchesSnapshot(@Nullable SchematicPlacement live, SchematicPlacement snapshot)
    {
        if (live == null ||
            DataManager.getSchematicPlacementManager().getAllSchematicsPlacements().contains(live) == false ||
            live.getSchematic() != snapshot.getSchematic() ||
            live.getOrigin().equals(snapshot.getOrigin()) == false ||
            live.getRotation() != snapshot.getRotation() ||
            live.getMirror() != snapshot.getMirror() ||
            live.isEnabled() != snapshot.isEnabled() ||
            live.ignoreEntities() != snapshot.ignoreEntities())
        {
            return false;
        }

        Collection<SubRegionPlacement> liveSubs = live.getAllSubRegionsPlacements();
        Collection<SubRegionPlacement> snapSubs = snapshot.getAllSubRegionsPlacements();

        if (liveSubs.size() != snapSubs.size())
        {
            return false;
        }

        for (SubRegionPlacement snapSub : snapSubs)
        {
            SubRegionPlacement liveSub = live.getRelativeSubRegionPlacement(snapSub.getName());

            if (liveSub == null ||
                liveSub.isEnabled() != snapSub.isEnabled() ||
                liveSub.ignoreEntities() != snapSub.ignoreEntities() ||
                liveSub.getPos().equals(snapSub.getPos()) == false ||
                liveSub.getRotation() != snapSub.getRotation() ||
                liveSub.getMirror() != snapSub.getMirror())
            {
                return false;
            }
        }

        return true;
    }

    private static AreaSelection clampAreaSelection(AreaSelection source, LayerRange range, World world)
    {
        AreaSelection result = new AreaSelection();
        result.setName(source.getName());
        SchematicPlacementBounds.LayerBoundsSnapshot snapshot = TaskPasteSchematicPerChunkBase.snapshotLayerRange(range);
        final int worldMinY = world.getBottomY();
        final int worldMaxY = world.getTopY() - 1;

        for (Box box : source.getAllSubRegionBoxes())
        {
            if (box != null && box.getPos1() != null && box.getPos2() != null)
            {
                SchematicPlacementBounds.ClampedBox clamped = SchematicPlacementBounds.intersect(
                        box.getPos1().getX(), box.getPos1().getY(), box.getPos1().getZ(),
                        box.getPos2().getX(), box.getPos2().getY(), box.getPos2().getZ(),
                        worldMinY, worldMaxY, snapshot);

                if (clamped.isEmpty() == false)
                {
                    String boxName = box.getName();
                    String createdName = result.createNewSubRegionBox(
                            new BlockPos(clamped.minX, clamped.minY, clamped.minZ), boxName);
                    Box clampedBox = result.getSubRegionBox(createdName);

                    if (clampedBox != null)
                    {
                        clampedBox.setPos2(new BlockPos(clamped.maxX, clamped.maxY, clamped.maxZ));
                    }
                }
            }
        }

        result.setSelectedSubRegionBox(null);
        return result;
    }

    public void pasteToWorld()
    {
        final SchematicPlacement placement = this.currentPlacement;

        if (placement != null)
        {
            MinecraftClient mc = MinecraftClient.getInstance();

            if (mc.player == null || EntityUtils.isCreativeMode(mc.player) == false)
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.generic.creative_mode_only");
                return;
            }

            if (DataManager.getSchematicPlacementManager().getAllSchematicsPlacements().contains(placement) == false)
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "Cannot paste schematic '%s': placement is no longer registered.", placement.getName());
                return;
            }

            if (placement.isEnabled() == false)
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "Cannot paste schematic '%s': placement is disabled.", placement.getName());
                return;
            }

            LitematicaSchematic schematic = placement.getSchematic();

            if (schematic == null || schematic.hasIncompleteRegions())
            {
                String name = schematic != null ? schematic.getMetadata().getName() : placement.getName();
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "Cannot paste schematic '%s': one or more sub-regions are missing or incomplete.", name);
                return;
            }

            final SchematicPlacementBounds.PasteOperationMode mode = SchematicPlacementBounds.resolvePasteMode(
                    Configs.Generic.PASTE_TO_MCFUNCTION.getBooleanValue(),
                    mc.isIntegratedServerRunning());
            final LayerRange frozenRange = TaskPasteSchematicPerChunkBase.copyLayerRange(DataManager.getRenderLayerRange());
            final SchematicPlacement placementSnapshot = DataManager.getSchematicPlacementManager().createDetachedSnapshot(placement);

            if (SchematicPlacementBounds.shouldDeleteBeforeProjectPaste(mode) == false)
            {
                // Route .mcfunction export straight through pastePlacementToWorld with zero live-world deletion.
                DataManager.getSchematicPlacementManager().pastePlacementToWorld(placementSnapshot, false, true, frozenRange, mode, mc);
                return;
            }

            if (mc.world == null)
            {
                return;
            }

            final AreaSelection areaSnapshot = AreaSelection.fromPlacement(placementSnapshot);
            final AreaSelection clampedAreaSnapshot = clampAreaSelection(areaSnapshot, frozenRange, mc.world);

            if (clampedAreaSnapshot.getAllSubRegionBoxes().isEmpty() ||
                ToolUtils.hasNonEmptyClampedBox(areaSnapshot, frozenRange, mc.world) == false)
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "Selection is outside the current layer range or world height");
                return;
            }

            ToolUtils.deleteSelectionVolumes(areaSnapshot, true, frozenRange, () ->
            {
                if (mc.player == null || EntityUtils.isCreativeMode(mc.player) == false)
                {
                    InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.generic.creative_mode_only");
                    return;
                }

                if (mode == SchematicPlacementBounds.PasteOperationMode.DIRECT_PASTE)
                {
                    if (mc.isIntegratedServerRunning() == false)
                    {
                        InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.message.error.schematic_paste_failed");
                        return;
                    }

                    TaskPasteSchematicPerChunkBase task = new TaskPasteSchematicPerChunkDirect(
                            Collections.singletonList(placementSnapshot), frozenRange, false);
                    TaskScheduler.getInstanceServer().scheduleTask(task, Configs.Generic.COMMAND_TASK_INTERVAL.getIntegerValue());
                    SchematicProject.this.recordLastSeenArea(clampedAreaSnapshot);
                    InfoUtils.showGuiOrActionBarMessage(MessageType.INFO, "litematica.message.scheduled_task_added");
                }
                else
                {
                    if (placementMatchesSnapshot(SchematicProject.this.currentPlacement, placementSnapshot) == false)
                    {
                        InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "Project changed during deletion; aborting command paste to prevent pasting wrong blocks.");
                        return;
                    }

                    TaskPasteSchematicPerChunkBase task = new TaskPasteSchematicPerChunkCommand(
                            Collections.singletonList(placementSnapshot), frozenRange, false);
                    TaskScheduler.getInstanceClient().scheduleTask(task, Configs.Generic.COMMAND_TASK_INTERVAL.getIntegerValue());
                    SchematicProject.this.recordLastSeenArea(clampedAreaSnapshot);
                    InfoUtils.showGuiOrActionBarMessage(MessageType.INFO, "litematica.message.scheduled_task_added");
                }
            }, mc);
        }
    }

    public void deleteLastSeenArea(MinecraftClient mc)
    {
        final AreaSelection target = this.lastSeenArea;

        ToolUtils.deleteSelectionVolumes(target, true, () ->
        {
            if (this.lastSeenArea == target)
            {
                this.lastSeenArea = null;
                this.dirty = true;
            }
        }, mc);
    }

    public void removeCurrentPlacement()
    {
        if (this.currentPlacement != null)
        {
            DataManager.getSchematicPlacementManager().removeSchematicPlacement(this.currentPlacement);
            this.currentPlacement = null;
        }
    }

    private void recordLastSeenArea(AreaSelection clampedAreaSnapshot)
    {
        if (areaEncloses(this.lastSeenArea, clampedAreaSnapshot) == false)
        {
            this.lastSeenArea = clampedAreaSnapshot;
        }

        this.dirty = true;
    }

    private static boolean areaEncloses(@Nullable AreaSelection outer, AreaSelection inner)
    {
        if (outer == null || outer.getAllSubRegionBoxes().isEmpty() || inner.getAllSubRegionBoxes().isEmpty())
        {
            return false;
        }

        for (Box innerBox : inner.getAllSubRegionBoxes())
        {
            if (innerBox == null || innerBox.getPos1() == null || innerBox.getPos2() == null)
            {
                return false;
            }

            int iMinX = Math.min(innerBox.getPos1().getX(), innerBox.getPos2().getX());
            int iMinY = Math.min(innerBox.getPos1().getY(), innerBox.getPos2().getY());
            int iMinZ = Math.min(innerBox.getPos1().getZ(), innerBox.getPos2().getZ());
            int iMaxX = Math.max(innerBox.getPos1().getX(), innerBox.getPos2().getX());
            int iMaxY = Math.max(innerBox.getPos1().getY(), innerBox.getPos2().getY());
            int iMaxZ = Math.max(innerBox.getPos1().getZ(), innerBox.getPos2().getZ());
            boolean covered = false;

            for (Box outerBox : outer.getAllSubRegionBoxes())
            {
                if (outerBox == null || outerBox.getPos1() == null || outerBox.getPos2() == null)
                {
                    continue;
                }

                int oMinX = Math.min(outerBox.getPos1().getX(), outerBox.getPos2().getX());
                int oMinY = Math.min(outerBox.getPos1().getY(), outerBox.getPos2().getY());
                int oMinZ = Math.min(outerBox.getPos1().getZ(), outerBox.getPos2().getZ());
                int oMaxX = Math.max(outerBox.getPos1().getX(), outerBox.getPos2().getX());
                int oMaxY = Math.max(outerBox.getPos1().getY(), outerBox.getPos2().getY());
                int oMaxZ = Math.max(outerBox.getPos1().getZ(), outerBox.getPos2().getZ());

                if (oMinX <= iMinX && oMaxX >= iMaxX &&
                    oMinY <= iMinY && oMaxY >= iMaxY &&
                    oMinZ <= iMinZ && oMaxZ >= iMaxZ)
                {
                    covered = true;
                    break;
                }
            }

            if (covered == false)
            {
                return false;
            }
        }

        return true;
    }

    public boolean cycleVersion(int amount)
    {
        final int count = this.versions.size();

        if (amount == 0 || count <= 0)
        {
            return false;
        }

        int step = amount < 0 ? -1 : 1;
        int candidate = this.currentVersionId < 0
                ? (amount < 0 ? count - 1 : 0)
                : this.currentVersionId + amount;

        for (int tried = 0; tried < count; ++tried)
        {
            if (candidate < 0 || candidate >= count)
            {
                break;
            }

            if (candidate == this.currentVersionId &&
                this.currentPlacement != null &&
                DataManager.getSchematicPlacementManager().getAllSchematicsPlacements().contains(this.currentPlacement))
            {
                candidate += step;
                continue;
            }

            if (this.switchVersion(candidate, true))
            {
                return true;
            }

            candidate += step;
        }

        return false;
    }

    public boolean switchVersion(int version, boolean createPlacement)
    {
        boolean placementMissing = this.currentPlacement == null ||
                DataManager.getSchematicPlacementManager().getAllSchematicsPlacements().contains(this.currentPlacement) == false;
        boolean canRetrySame = createPlacement && placementMissing;

        if ((version != this.currentVersionId || canRetrySame) && version >= 0 && version < this.versions.size())
        {
            if (createPlacement)
            {
                return this.loadAndSwitchPlacement(version);
            }

            this.currentVersionId = version;
            this.dirty = true;
            return true;
        }

        return false;
    }

    public boolean switchVersion(SchematicVersion version, boolean createPlacement)
    {
        int index = this.versions.indexOf(version);

        if (index >= 0)
        {
            return this.switchVersion(index, createPlacement);
        }

        return false;
    }

    private void cacheCurrentAreaFromPlacement()
    {
        if (this.currentPlacement != null)
        {
            this.lastSeenArea = AreaSelection.fromPlacement(this.currentPlacement);
            this.dirty = true;
        }
    }

    public boolean commitNewVersion(String name)
    {
        if (this.checkCanSaveOrPrintError())
        {
            MinecraftClient mc = MinecraftClient.getInstance();
            String author = mc.player.getName().getString();
            String fileName = this.getNextFileName();

            AreaSelection selection = this.getSelection();
            LitematicaSchematic schematic = LitematicaSchematic.createEmptySchematic(selection, author);

            if (schematic == null)
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.message.error.schematic_save_failed", fileName);
                return false;
            }

            schematic.getMetadata().setName(name);
            BlockPos areaOffset = selection.getEffectiveOrigin().subtract(this.origin);
            SaveCompletionListener listener = new SaveCompletionListener(name, fileName, areaOffset);
            LitematicaSchematic.SchematicSaveInfo info = new LitematicaSchematic.SchematicSaveInfo(false, false);

            TaskSaveSchematic task = new TaskSaveSchematic(this.directory, fileName, schematic, selection.copy(), info, false);
            task.setCompletionListener(listener);
            TaskScheduler.getServerInstanceIfExistsOrClient().scheduleTask(task, 2);
            this.saveInProgress = true;
            this.dirty = true;
            this.saveToFile();

            return true;
        }

        return false;
    }

    private String getNextFileName()
    {
        String nameBase = this.projectName + "_";
        int version = 1;
        int failsafe = 10000000;

        while (failsafe-- > 0)
        {
            String name = nameBase + String.format("%05d", version);
            File file = new File(this.directory, name + LitematicaSchematic.FILE_EXTENSION);

            if (file.exists() == false)
            {
                return name;
            }

            ++version;
        }

        return nameBase + "error";
    }

    public void clear()
    {
        this.origin = BlockPos.ORIGIN;
        this.versions.clear();
        this.selection = new AreaSelection();
        this.selectionSimple = new AreaSelectionSimple(true);
        this.lastSeenArea = new AreaSelection();
        this.currentVersionId = -1;
        this.saveInProgress = false;
    }

    public boolean saveToFile()
    {
        if (this.dirty == false || JsonUtils.writeJsonToFile(this.toJson(), this.projectFile))
        {
            this.dirty = false;
            return true;
        }

        return false;
    }

    public JsonObject toJson()
    {
        JsonObject obj = new JsonObject();

        obj.add("name", new JsonPrimitive(this.projectName));
        obj.add("origin", JsonUtils.blockPosToJson(this.origin));
        obj.add("current_version_id", new JsonPrimitive(this.currentVersionId));
        obj.add("selection_normal", this.selection.toJson());
        obj.add("selection_simple", this.selectionSimple.toJson());
        obj.add("last_seen_area", (this.lastSeenArea != null ? this.lastSeenArea : new AreaSelection()).toJson());
        obj.add("selection_mode", new JsonPrimitive(this.selectionMode.name()));

        JsonArray arr = new JsonArray();

        for (int i = 0; i < this.versions.size(); ++i)
        {
            arr.add(this.versions.get(i).toJson());
        }

        if (arr.size() > 0)
        {
            obj.add("versions", arr);
        }

        return obj;
    }

    @Nullable
    public static SchematicProject fromJson(JsonObject obj, File projectFile, boolean createPlacement)
    {
        BlockPos origin = JsonUtils.blockPosFromJson(obj, "origin");

        if (JsonUtils.hasString(obj, "name") && JsonUtils.hasInteger(obj, "current_version_id") && origin != null)
        {
            projectFile = fi.dy.masa.malilib.util.FileUtils.getCanonicalFileIfPossible(projectFile);
            SchematicProject project = new SchematicProject(projectFile.getParentFile(), projectFile);
            project.projectName = JsonUtils.getString(obj, "name");
            project.origin = origin;

            if (JsonUtils.hasObject(obj, "selection_normal"))
            {
                project.selection = AreaSelection.fromJson(JsonUtils.getNestedObject(obj, "selection_normal", false));
            }

            if (JsonUtils.hasObject(obj, "selection_simple"))
            {
                project.selectionSimple = AreaSelectionSimple.fromJson(JsonUtils.getNestedObject(obj, "selection_simple", false));
            }

            if (JsonUtils.hasObject(obj, "last_seen_area"))
            {
                project.lastSeenArea = AreaSelection.fromJson(JsonUtils.getNestedObject(obj, "last_seen_area", false));
            }

            if (JsonUtils.hasString(obj, "selection_mode"))
            {
                project.selectionMode = SelectionMode.fromString(JsonUtils.getString(obj, "selection_mode"));
            }

            if (JsonUtils.hasArray(obj, "versions"))
            {
                JsonArray arr = obj.get("versions").getAsJsonArray();

                for (int i = 0; i < arr.size(); ++i)
                {
                    JsonElement el = arr.get(i);

                    if (el.isJsonObject())
                    {
                        SchematicVersion version = SchematicVersion.fromJson(el.getAsJsonObject());

                        if (version != null)
                        {
                            project.versions.add(version);
                        }
                    }
                }
            }

            int id = project.versions.size() - 1;

            if (JsonUtils.hasInteger(obj, "current_version_id"))
            {
                int tmp = JsonUtils.getInteger(obj, "current_version_id");

                if (tmp >= 0 && tmp < project.versions.size())
                {
                    id = tmp;
                }
            }

            if (id >= 0 && project.switchVersion(id, createPlacement) == false)
            {
                project.currentVersionId = id;
            }

            project.dirty = false;

            return project;
        }

        return null;
    }

    boolean checkCanSaveOrPrintError()
    {
        if (this.saveInProgress)
        {
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_projects.save_already_in_progress");
            return false;
        }

        if (this.directory == null || this.directory.exists() == false || this.directory.isDirectory() == false)
        {
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_projects.invalid_project_directory");
            return false;
        }

        if (this.getSelection().getAllSubRegionBoxes().size() == 0)
        {
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_projects.empty_selection");
            return false;
        }

        if (MinecraftClient.getInstance().player == null)
        {
            InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "litematica.error.schematic_projects.null_player");
            return false;
        }

        return true;
    }

    private class SaveCompletionListener implements ICompletionListener
    {
        private final String name;
        private final String fileName;
        private final BlockPos areaOffset;
        private final int version;

        private SaveCompletionListener(String name, String fileName, BlockPos areaOffset)
        {
            this.name = name;
            this.fileName = fileName;
            this.areaOffset = areaOffset;
            this.version = SchematicProject.this.versions.size() + 1;
        }

        @Override
        public void onTaskCompleted()
        {
            MinecraftClient mc = MinecraftClient.getInstance();

            if (mc.isOnThread())
            {
                this.saveVersion();
            }
            else
            {
                mc.execute(new Runnable()
                {
                    @Override
                    public void run()
                    {
                        SaveCompletionListener.this.saveVersion();
                    }
                });
            }
        }

        @Override
        public void onTaskAborted()
        {
            MinecraftClient mc = MinecraftClient.getInstance();

            if (mc.isOnThread())
            {
                this.abortSave();
            }
            else
            {
                mc.execute(this::abortSave);
            }
        }

        private void abortSave()
        {
            SchematicProject.this.saveInProgress = false;

            if (GuiUtils.getCurrentScreen() instanceof ICompletionListener)
            {
                ((ICompletionListener) GuiUtils.getCurrentScreen()).onTaskAborted();
            }
        }

        private void saveVersion()
        {
            SchematicVersion version = new SchematicVersion(this.name, this.fileName, this.areaOffset, this.version, System.currentTimeMillis());
            SchematicProject.this.versions.add(version);
            SchematicProject.this.dirty = true;
            if (SchematicProject.this.switchVersion(SchematicProject.this.versions.size() - 1, true))
            {
                SchematicProject.this.cacheCurrentAreaFromPlacement();
            }
            SchematicProject.this.saveInProgress = false;

            if (GuiUtils.getCurrentScreen() instanceof ICompletionListener)
            {
                ((ICompletionListener) GuiUtils.getCurrentScreen()).onTaskCompleted();
            }

            InfoUtils.showGuiOrInGameMessage(MessageType.SUCCESS, "litematica.message.schematic_projects.version_saved", this.version, this.name);
        }
    }
}
