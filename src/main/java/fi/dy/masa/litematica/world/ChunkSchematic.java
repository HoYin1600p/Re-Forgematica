package fi.dy.masa.litematica.world;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import net.minecraft.block.Block;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.WorldChunk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ChunkSchematic extends WorldChunk
{
    private static final BlockState AIR = Blocks.AIR.getDefaultState();

    private final Int2ObjectOpenHashMap<List<Entity>> entityLists = new Int2ObjectOpenHashMap<>();
    private final long timeCreated;
    private final int bottomY;
    private final int height;
    private final boolean readOnly;
    private int entityCount;
    private boolean isEmpty = true;

    public ChunkSchematic(World worldIn, ChunkPos pos)
    {
        this(worldIn, pos, false);
    }

    public ChunkSchematic(World worldIn, ChunkPos pos, boolean readOnly)
    {
        super(worldIn, pos);

        this.timeCreated = worldIn.getTime();
        this.bottomY = worldIn.getBottomY();
        this.height = worldIn.getHeight();
        this.readOnly = readOnly;
    }

    @Override
    public BlockState getBlockState(BlockPos pos)
    {
        int x = pos.getX() & 0xF;
        int y = pos.getY();
        int z = pos.getZ() & 0xF;
        ChunkSection[] sections = this.getSectionArray();
        int cy = ChunkSectionMath.sectionIndexFromY(y, this.bottomY, this.height);

        if (ChunkSectionMath.isInSectionBounds(cy, sections.length))
        {
            ChunkSection chunkSection = sections[cy];

            if (chunkSection != null && !chunkSection.isEmpty())
            {
                return chunkSection.getBlockState(x, y & 0xF, z);
            }
        }

        return AIR;
    }

    @Override
    public BlockState setBlockState(BlockPos pos, BlockState state, boolean isMoving)
    {
        if (this.readOnly)
        {
            return null;
        }

        int y = pos.getY();
        ChunkSection[] sections = this.getSectionArray();
        int cy = ChunkSectionMath.sectionIndexFromY(y, this.bottomY, this.height);

        if (!ChunkSectionMath.isInSectionBounds(cy, sections.length))
        {
            return null;
        }

        BlockState stateOld = this.getBlockState(pos);

        if (stateOld == state)
        {
            return null;
        }

        int x = pos.getX() & 15;
        int z = pos.getZ() & 15;
        Block blockNew = state.getBlock();
        Block blockOld = stateOld.getBlock();
        ChunkSection section = sections[cy];

        if (section == null || (section.isEmpty() && state.isAir()))
        {
            return null;
        }

        y &= 0xF;

        if (state.isAir() == false)
        {
            this.isEmpty = false;
        }

        section.setBlockState(x, y, z, state);

        if (blockOld != blockNew)
        {
            this.removeBlockEntity(pos);
        }

        if (section.getBlockState(x, y, z).getBlock() != blockNew)
        {
            return null;
        }
        else
        {
            if (state.hasBlockEntity() && blockNew instanceof BlockEntityProvider)
            {
                BlockEntity te = this.getBlockEntity(pos, WorldChunk.CreationType.CHECK);

                if (te == null)
                {
                    te = ((BlockEntityProvider) blockNew).createBlockEntity(pos, state);

                    if (te != null)
                    {
                        this.setBlockEntity(te);
                    }
                }
            }

            this.needsSaving();

            return stateOld;
        }
    }

    @Override
    public void setBlockEntity(BlockEntity blockEntity)
    {
        if (this.readOnly)
        {
            return;
        }

        BlockPos pos = blockEntity.getPos();
        BlockEntity oldBlockEntity = this.getBlockEntity(pos, WorldChunk.CreationType.CHECK);

        if (oldBlockEntity != null && oldBlockEntity != blockEntity)
        {
            this.removeBlockEntity(pos);
        }

        super.setBlockEntity(blockEntity);
    }

    @Override
    public void addBlockEntity(BlockEntity blockEntity)
    {
        if (this.readOnly)
        {
            return;
        }

        super.addBlockEntity(blockEntity);
    }

    @Override
    public void removeBlockEntity(BlockPos pos)
    {
        if (this.readOnly)
        {
            return;
        }

        super.removeBlockEntity(pos);
    }

    @SuppressWarnings("deprecation")
    @Override
    public void addEntity(Entity entity)
    {
        if (this.readOnly)
        {
            return;
        }

        int chunkY = MathHelper.floor(entity.getY()) >> 4;
        List<Entity> list = this.entityLists.computeIfAbsent(chunkY, (y) -> new ArrayList<>());
        list.add(entity);
        ++this.entityCount;
    }

    @Override
    public void clear()
    {
        this.entityLists.clear();
        this.entityCount = 0;
        this.blockEntityNbts.clear();
        this.isEmpty = true;
        super.clear();
    }

    public List<Entity> getEntityListForSectionIfExists(int sectionY)
    {
        return this.entityLists.getOrDefault(sectionY, Collections.emptyList());
    }

    public int getEntityCount()
    {
        return this.entityCount;
    }

    public long getTimeCreated()
    {
        return this.timeCreated;
    }

    @Override
    public boolean isEmpty()
    {
        return this.isEmpty;
    }
}
