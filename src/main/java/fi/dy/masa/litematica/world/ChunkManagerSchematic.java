package fi.dy.masa.litematica.world;

import fi.dy.masa.litematica.Litematica;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.chunk.ChunkManager;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import net.minecraft.world.chunk.light.LightingProvider;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

public class ChunkManagerSchematic extends ChunkManager
{
    private final WorldSchematic world;
    private final Long2ObjectMap<ChunkSchematic> loadedChunks = new Long2ObjectOpenHashMap<>(8192);
    private final ChunkSchematic blankChunk;
    private final LightingProvider lightingProvider;

    public ChunkManagerSchematic(WorldSchematic world)
    {
        this.world = world;
        this.blankChunk = new ChunkSchematic(world, new ChunkPos(0, 0), true);
        this.lightingProvider = new FakeLightingProvider(this);
    }

    @Override
    public WorldSchematic getWorld()
    {
        return this.world;
    }

    public void loadChunk(int chunkX, int chunkZ)
    {
        ChunkSchematic chunk = new ChunkSchematic(this.world, new ChunkPos(chunkX, chunkZ));
        ChunkSchematic oldChunk = this.loadedChunks.put(ChunkPos.toLong(chunkX, chunkZ), chunk);

        if (oldChunk != null)
        {
            this.clearChunk(oldChunk);
        }
    }

    @Override
    public boolean isChunkLoaded(int chunkX, int chunkZ)
    {
        return this.loadedChunks.containsKey(ChunkPos.toLong(chunkX, chunkZ));
    }

    @Override
    public String getDebugString()
    {
        return "Schematic Chunk Cache: " + this.getLoadedChunkCount();
    }

    @Override
    public int getLoadedChunkCount()
    {
        return this.loadedChunks.size();
    }

    public Long2ObjectMap<ChunkSchematic> getLoadedChunks()
    {
        return this.loadedChunks;
    }

    @Override
    public WorldChunk getChunk(int chunkX, int chunkZ, ChunkStatus status, boolean fallbackToEmpty)
    {
        ChunkSchematic chunk = this.getChunk(chunkX, chunkZ);
        return chunk == null && fallbackToEmpty ? this.blankChunk : chunk;
    }

    @Override
    public ChunkSchematic getChunk(int chunkX, int chunkZ)
    {
        ChunkSchematic chunk = this.loadedChunks.get(ChunkPos.toLong(chunkX, chunkZ));
        return chunk == null ? this.blankChunk : chunk;
    }

    @Nullable
    public ChunkSchematic getChunkIfExists(int chunkX, int chunkZ)
    {
        return this.loadedChunks.get(ChunkPos.toLong(chunkX, chunkZ));
    }

    public void unloadChunk(int chunkX, int chunkZ)
    {
        ChunkSchematic chunk = this.loadedChunks.remove(ChunkPos.toLong(chunkX, chunkZ));

        if (chunk != null)
        {
            this.clearChunk(chunk);
        }
    }

    public void unloadAllChunks()
    {
        if (this.loadedChunks.isEmpty())
        {
            return;
        }

        List<ChunkSchematic> chunks = new ArrayList<>(this.loadedChunks.values());
        this.loadedChunks.clear();

        for (ChunkSchematic chunk : chunks)
        {
            if (chunk != null)
            {
                this.clearChunk(chunk);
            }
        }
    }

    private void clearChunk(ChunkSchematic chunk)
    {
        try
        {
            this.world.unloadedEntities(chunk.getEntityCount());
        }
        catch (Exception e)
        {
            Litematica.logger.warn("Failed to update entity count while unloading schematic chunk {}", chunk.getPos(), e);
        }

        try
        {
            chunk.clear();
        }
        catch (Exception e)
        {
            Litematica.logger.warn("Failed to clear schematic chunk {}", chunk.getPos(), e);
        }
    }

    @Override
    public LightingProvider getLightingProvider()
    {
        return this.lightingProvider;
    }

    @Override
    public void tick(BooleanSupplier shouldKeepTicking, boolean tickChunks)
    {
        // NO-OP
    }
}
