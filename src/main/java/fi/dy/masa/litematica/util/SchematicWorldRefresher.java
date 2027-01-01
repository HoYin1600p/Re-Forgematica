package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.world.ChunkSchematic;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import fi.dy.masa.malilib.interfaces.IRangeChangeListener;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.client.MinecraftClient;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;

public class SchematicWorldRefresher implements IRangeChangeListener
{
    public static final SchematicWorldRefresher INSTANCE = new SchematicWorldRefresher();

    private final MinecraftClient mc = MinecraftClient.getInstance();

    @Override
    public void updateAll()
    {
        WorldSchematic world = SchematicWorldHandler.getSchematicWorld();

        if (world != null && this.mc.world != null)
        {
            DataManager.getSchematicPlacementManager().setVisibleSubChunksNeedsUpdate();
            final int minY = world.getBottomY();
            final int maxY = world.getTopY() - 1;
            this.updateBetweenY(minY, maxY);
        }
    }

    @Override
    public void updateBetweenX(int minX, int maxX)
    {
        this.updateBetweenAxis(minX, maxX, true);
    }

    @Override
    public void updateBetweenY(int minY, int maxY)
    {
        WorldSchematic world = this.prepareRangeRefresh();

        if (world != null)
        {
            Long2ObjectMap<ChunkSchematic> schematicChunks = world.getChunkProvider().getLoadedChunks();

            for (ChunkSchematic chunk : schematicChunks.values())
            {
                ChunkPos pos = chunk.getPos();

                // Only mark chunks that are actually rendered (if the schematic world contains more chunks)
                if (chunk.isEmpty() == false && WorldUtils.isClientChunkLoaded(this.mc.world, pos.x, pos.z))
                {
                    world.scheduleChunkRenders((pos.x << 4)     , minY, (pos.z << 4)     ,
                                               (pos.x << 4) + 15, maxY, (pos.z << 4) + 15);
                }
            }
        }
    }

    @Override
    public void updateBetweenZ(int minZ, int maxZ)
    {
        this.updateBetweenAxis(minZ, maxZ, false);
    }

    private WorldSchematic prepareRangeRefresh()
    {
        WorldSchematic world = SchematicWorldHandler.getSchematicWorld();

        if (world != null && this.mc.world != null)
        {
            DataManager.getSchematicPlacementManager().setVisibleSubChunksNeedsUpdate();
            return world;
        }

        return null;
    }

    private void updateBetweenAxis(int minBound, int maxBound, boolean xAxis)
    {
        WorldSchematic world = this.prepareRangeRefresh();

        if (world == null)
        {
            return;
        }

        final int blockMin = Math.min(minBound, maxBound);
        final int blockMax = Math.max(minBound, maxBound);
        final int chunkMin = blockMin >> 4;
        final int chunkMax = blockMax >> 4;
        final int minY = world.getBottomY();
        final int maxY = world.getTopY() - 1;
        Long2ObjectMap<ChunkSchematic> schematicChunks = world.getChunkProvider().getLoadedChunks();

        for (ChunkSchematic chunk : schematicChunks.values())
        {
            ChunkPos pos = chunk.getPos();
            int axisChunk = xAxis ? pos.x : pos.z;

            // Only mark chunks that are actually rendered (if the schematic world contains more chunks)
            if (axisChunk >= chunkMin && axisChunk <= chunkMax && chunk.isEmpty() == false &&
                WorldUtils.isClientChunkLoaded(this.mc.world, pos.x, pos.z))
            {
                int start = Math.max(axisChunk << 4, blockMin);
                int end = Math.min((axisChunk << 4) + 15, blockMax);

                if (xAxis)
                {
                    world.scheduleChunkRenders(start, minY, pos.z << 4, end, maxY, (pos.z << 4) + 15);
                }
                else
                {
                    world.scheduleChunkRenders(pos.x << 4, minY, start, (pos.x << 4) + 15, maxY, end);
                }
            }
        }
    }

    private WorldSchematic getLoadedSchematicWorld(int chunkX, int chunkZ)
    {
        WorldSchematic world = SchematicWorldHandler.getSchematicWorld();

        if (world != null && this.mc.world != null &&
            world.getChunkProvider().isChunkLoaded(chunkX, chunkZ) &&
            WorldUtils.isClientChunkLoaded(this.mc.world, chunkX, chunkZ))
        {
            return world;
        }

        return null;
    }

    public void markSchematicChunksForRenderUpdate(int chunkX, int chunkZ)
    {
        WorldSchematic world = this.getLoadedSchematicWorld(chunkX, chunkZ);

        if (world != null)
        {
            world.scheduleChunkRenders(chunkX, chunkZ);
        }
    }

    public void markSchematicChunksForRenderUpdate(int chunkX, int chunkY, int chunkZ)
    {
        WorldSchematic world = this.getLoadedSchematicWorld(chunkX, chunkZ);

        if (world != null)
        {
            world.scheduleBlockRenders(chunkX, chunkY, chunkZ);
        }
    }

    public void markSchematicChunkForRenderUpdate(BlockPos pos)
    {
        this.markSchematicChunksForRenderUpdate(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
    }
}
