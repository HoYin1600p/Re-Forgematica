package fi.dy.masa.litematica.world;

import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.materials.MaterialCache;
import fi.dy.masa.litematica.render.LitematicaRenderer;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.tag.BlockTags;
import net.minecraft.util.registry.RegistryEntry;
import net.minecraft.world.Difficulty;
import net.minecraft.world.dimension.DimensionType;

import javax.annotation.Nullable;
import java.util.OptionalLong;
import java.util.concurrent.atomic.AtomicLong;

public class SchematicWorldHandler
{
    @Nullable private static WorldSchematic world;
    private static final AtomicLong WORLD_GENERATION = new AtomicLong(0L);
    public static final DimensionType DIMENSIONTYPE = DimensionType.create(OptionalLong.of(6000L), false, false, false, false, 1.0,
                                                                           false, false, false, false, false, -64, 384, 384,
                                                                            BlockTags.INFINIBURN_END, DimensionType.OVERWORLD_ID, 0.0F);

    @Nullable
    public static WorldSchematic getSchematicWorld()
    {
        return world;
    }

    public static long getWorldGeneration()
    {
        return WORLD_GENERATION.get();
    }

    @Nullable
    public static WorldSchematic createSchematicWorld()
    {
        MinecraftClient mc = MinecraftClient.getInstance();
        return mc != null ? createSchematicWorld(mc.world) : null;
    }

    @Nullable
    public static WorldSchematic createSchematicWorld(@Nullable ClientWorld clientWorld)
    {
        if (clientWorld == null)
        {
            return null;
        }

        MinecraftClient mc = MinecraftClient.getInstance();

        if (mc == null)
        {
            return null;
        }

        ClientWorld.Properties levelInfo = new ClientWorld.Properties(Difficulty.PEACEFUL, false, true);
        return new WorldSchematic(levelInfo, RegistryEntry.of(DIMENSIONTYPE), mc::getProfiler, clientWorld);
    }

    public static void recreateSchematicWorld(boolean remove)
    {
        MinecraftClient mc = MinecraftClient.getInstance();
        recreateSchematicWorld(remove, mc != null ? mc.world : null);
    }

    public static void recreateSchematicWorld(boolean remove, @Nullable ClientWorld clientWorld)
    {
        WORLD_GENERATION.incrementAndGet();
        WorldSchematic oldWorld = world;
        world = null;

        if (oldWorld != null)
        {
            try
            {
                ChunkManagerSchematic chunkManager = oldWorld.getChunkManager();

                if (chunkManager != null)
                {
                    chunkManager.unloadAllChunks();
                }
            }
            catch (Exception e)
            {
                Litematica.logger.warn("Failed to unload chunks from previous schematic world", e);
            }
        }

        MaterialCache.getInstance().clearTempWorld();

        if (remove)
        {
            if (Configs.Generic.DEBUG_LOGGING.getBooleanValue())
            {
                Litematica.logger.info("Removing the schematic world...");
            }
        }
        else
        {
            if (Configs.Generic.DEBUG_LOGGING.getBooleanValue())
            {
                Litematica.logger.info("(Re-)creating the schematic world...");
            }

            // Note: The dimension used here must have no skylight, because the custom Chunks don't have those arrays
            world = createSchematicWorld(clientWorld);

            if (Configs.Generic.DEBUG_LOGGING.getBooleanValue())
            {
                Litematica.logger.info("Schematic world created: {}", world);
            }
        }

        LitematicaRenderer renderer = LitematicaRenderer.getInstance();

        if (renderer != null)
        {
            renderer.onSchematicWorldChanged(world);
        }
    }
}
