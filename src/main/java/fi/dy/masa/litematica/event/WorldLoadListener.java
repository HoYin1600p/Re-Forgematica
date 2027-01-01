package fi.dy.masa.litematica.event;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.schematic.conversion.SchematicConversionMaps;
import fi.dy.masa.litematica.util.NetworkServerStorageScope;
import fi.dy.masa.litematica.util.QuarkRotationCompat;
import fi.dy.masa.litematica.util.SchematicPrinter;
import fi.dy.masa.litematica.util.SophisticatedBackpacksCompat;
import fi.dy.masa.litematica.util.WorldUtils;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.malilib.interfaces.IWorldLoadListener;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.util.Objects;

public class WorldLoadListener implements IWorldLoadListener
{
    @Nullable private WeakReference<ClientWorld> lastLoadedWorldRef;
    @Nullable private String lastLoadedScope;

    @Override
    public void onWorldLoadPre(@Nullable ClientWorld worldBefore, @Nullable ClientWorld worldAfter, MinecraftClient mc)
    {
        // Save the settings before the integrated server gets shut down
        if (worldBefore != null)
        {
            DataManager.save();
        }
    }

    @Override
    public void onWorldLoadPost(@Nullable ClientWorld worldBefore, @Nullable ClientWorld worldAfter, MinecraftClient mc)
    {
        if (worldAfter == null)
        {
            this.lastLoadedWorldRef = null;
            this.lastLoadedScope = null;
            SchematicWorldHandler.recreateSchematicWorld(true, null);
            NetworkServerStorageScope.onWorldLoadPost(null);
            SophisticatedBackpacksCompat.resetSessionState();
            QuarkRotationCompat.resetSessionState();
            SchematicPrinter.resetSessionState();
            WorldUtils.clearEasyPlacePositions();
            DataManager.clear();
            return;
        }

        NetworkServerStorageScope.onWorldLoadPost(worldAfter);
        String currentScope = NetworkServerStorageScope.getActiveStorageScope();
        ClientWorld lastWorld = this.lastLoadedWorldRef != null ? this.lastLoadedWorldRef.get() : null;

        if (lastWorld == worldAfter && Objects.equals(this.lastLoadedScope, currentScope))
        {
            return;
        }

        this.lastLoadedWorldRef = new WeakReference<>(worldAfter);
        this.lastLoadedScope = currentScope;

        SophisticatedBackpacksCompat.resetSessionState();
        QuarkRotationCompat.resetSessionState();
        SchematicPrinter.resetSessionState();
        WorldUtils.clearEasyPlacePositions();
        SchematicWorldHandler.recreateSchematicWorld(false, worldAfter);
        DataManager.load();
        SchematicConversionMaps.computeMaps();
    }
}
