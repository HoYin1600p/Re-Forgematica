package fi.dy.masa.litematica.materials;

import com.google.common.collect.ImmutableList;
import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.util.ItemUtils;
import fi.dy.masa.litematica.util.WorldUtils;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.CandleBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.FlowerPotBlock;
import net.minecraft.block.FluidBlock;
import net.minecraft.block.SeaPickleBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.SnowBlock;
import net.minecraft.block.TallPlantBlock;
import net.minecraft.block.TurtleEggBlock;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3i;
import net.minecraft.world.World;

import javax.annotation.Nullable;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class MaterialCache
{
    private static final MaterialCache INSTANCE = new MaterialCache();

    protected final IdentityHashMap<BlockState, ItemStack> buildItemsForStates = new IdentityHashMap<>();
    protected final IdentityHashMap<BlockState, ItemStack> displayItemsForStates = new IdentityHashMap<>();
    private final Set<Block> warnedPickStackBlocks = ConcurrentHashMap.newKeySet();
    @Nullable
    protected WorldSchematic tempWorld;
    protected final BlockPos checkPos;

    private MaterialCache()
    {
        this.checkPos = new BlockPos(8, 0, 8);
    }

    public static MaterialCache getInstance()
    {
        return INSTANCE;
    }

    public void clearCache()
    {
        this.buildItemsForStates.clear();
        this.displayItemsForStates.clear();
    }

    public void clearTempWorld()
    {
        this.buildItemsForStates.clear();
        this.warnedPickStackBlocks.clear();
        ItemUtils.clearPickStackWarnings();

        WorldSchematic oldWorld = this.tempWorld;
        this.tempWorld = null;

        if (oldWorld != null)
        {
            try
            {
                oldWorld.getChunkManager().unloadAllChunks();
            }
            catch (Exception e)
            {
                Litematica.logger.warn("Failed to unload chunks from MaterialCache temporary world", e);
            }
        }
    }

    @Nullable
    protected WorldSchematic getOrCreateTempWorld()
    {
        if (this.tempWorld == null)
        {
            WorldSchematic created = SchematicWorldHandler.createSchematicWorld();

            if (created != null)
            {
                WorldUtils.loadChunksSchematicWorld(created, this.clampPosToWorld(created, this.checkPos), new Vec3i(1, 1, 1));
                this.tempWorld = created;
            }
        }

        return this.tempWorld;
    }

    private BlockPos clampPosToWorld(World world, BlockPos pos)
    {
        if (pos.getY() >= world.getBottomY() && pos.getY() < world.getTopY())
        {
            return pos;
        }

        return new BlockPos(pos.getX(), world.getBottomY(), pos.getZ());
    }

    public ItemStack getRequiredBuildItemForState(BlockState state)
    {
        ItemStack stack = this.buildItemsForStates.get(state);

        if (stack != null)
        {
            return stack.copy();
        }

        return this.getRequiredBuildItemForState(state, this.getOrCreateTempWorld(), this.checkPos);
    }

    public static boolean shouldCacheBuildItem(boolean cacheable, boolean isTempWorld, boolean stackHasNbt)
    {
        return cacheable && (isTempWorld || stackHasNbt == false);
    }

    public ItemStack getRequiredBuildItemForState(BlockState state, @Nullable World world, BlockPos pos)
    {
        boolean isTempWorld = world != null && world == this.tempWorld;

        if (isTempWorld == false && world != null && pos != null && world.getBlockEntity(pos) != null)
        {
            return this.getItemForStateFromWorld(state, world, pos, true);
        }

        ItemStack stack = this.buildItemsForStates.get(state);

        if (stack == null)
        {
            stack = this.getItemForStateFromWorld(state, world, pos, true);
        }

        return stack.copy();
    }

    public ItemStack getItemForDisplayNameForState(BlockState state)
    {
        ItemStack stack = this.displayItemsForStates.get(state);

        if (stack == null)
        {
            stack = this.getItemForStateFromWorld(state, this.getOrCreateTempWorld(), this.checkPos, false);
        }

        return stack.copy();
    }

    protected ItemStack getItemForStateFromWorld(BlockState state, @Nullable World world, BlockPos pos, boolean isBuildItem)
    {
        ItemStack stack = isBuildItem ? this.getStateToItemOverride(state) : null;
        boolean cacheable = true;

        if (stack == null)
        {
            if (world == null || pos == null)
            {
                return ItemStack.EMPTY;
            }

            BlockPos checkPos = this.clampPosToWorld(world, pos);

            try
            {
                world.setBlockState(checkPos, state, 0x14);
                stack = state.getBlock().getPickStack(world, checkPos, state);
            }
            catch (Exception e)
            {
                if (this.warnedPickStackBlocks.add(state.getBlock()))
                {
                    Litematica.logger.warn("Failed to resolve item stack for block state {}", state, e);
                }
                stack = ItemStack.EMPTY;
                cacheable = false;
            }
        }

        if (stack == null || stack.isEmpty())
        {
            stack = ItemStack.EMPTY;
        }
        else
        {
            stack = stack.copy();
            this.overrideStackSize(state, stack);
        }

        boolean isTempWorld = world != null && world == this.tempWorld;

        if (isBuildItem ? shouldCacheBuildItem(cacheable, isTempWorld, stack.hasNbt()) : cacheable)
        {
            if (isBuildItem)
            {
                this.buildItemsForStates.put(state, stack);
            }
            else
            {
                this.displayItemsForStates.put(state, stack);
            }
        }

        return stack.copy();
    }

    public boolean requiresMultipleItems(BlockState state)
    {
        Block block = state.getBlock();
        return block instanceof FlowerPotBlock && block != Blocks.FLOWER_POT;
    }

    public ImmutableList<ItemStack> getItems(BlockState state)
    {
        if (!this.requiresMultipleItems(state))
        {
            return ImmutableList.of(this.getRequiredBuildItemForState(state));
        }

        return this.getItems(state, this.getOrCreateTempWorld(), this.checkPos);
    }

    public ImmutableList<ItemStack> getItems(BlockState state, @Nullable World world, BlockPos pos)
    {
        Block block = state.getBlock();

        if (block instanceof FlowerPotBlock && block != Blocks.FLOWER_POT)
        {
            if (world == null || pos == null)
            {
                return ImmutableList.of(new ItemStack(Blocks.FLOWER_POT));
            }

            BlockPos checkPos = this.clampPosToWorld(world, pos);

            try
            {
                ItemStack content = block.getPickStack(world, checkPos, state);

                if (content != null && !content.isEmpty())
                {
                    return ImmutableList.of(new ItemStack(Blocks.FLOWER_POT), content.copy());
                }
            }
            catch (Exception e)
            {
                if (this.warnedPickStackBlocks.add(block))
                {
                    Litematica.logger.warn("Failed to resolve flower pot contents for block state {}", state, e);
                }
            }

            return ImmutableList.of(new ItemStack(Blocks.FLOWER_POT));
        }

        return ImmutableList.of(this.getRequiredBuildItemForState(state, world, pos));
    }

    @Nullable
    protected ItemStack getStateToItemOverride(BlockState state)
    {
        Block block = state.getBlock();

        if (block == Blocks.PISTON_HEAD ||
            block == Blocks.MOVING_PISTON ||
            block == Blocks.NETHER_PORTAL ||
            block == Blocks.END_PORTAL ||
            block == Blocks.END_GATEWAY)
        {
            return ItemStack.EMPTY;
        }
        else if (block == Blocks.FARMLAND)
        {
            return new ItemStack(Blocks.DIRT);
        }
        else if (block == Blocks.BROWN_MUSHROOM_BLOCK)
        {
            return new ItemStack(Blocks.BROWN_MUSHROOM_BLOCK);
        }
        else if (block == Blocks.RED_MUSHROOM_BLOCK)
        {
            return new ItemStack(Blocks.RED_MUSHROOM_BLOCK);
        }
        else if (block == Blocks.LAVA)
        {
            if (state.get(FluidBlock.LEVEL) == 0)
            {
                return new ItemStack(Items.LAVA_BUCKET);
            }
            else
            {
                return ItemStack.EMPTY;
            }
        }
        else if (block == Blocks.WATER)
        {
            if (state.get(FluidBlock.LEVEL) == 0)
            {
                return new ItemStack(Items.WATER_BUCKET);
            }
            else
            {
                return ItemStack.EMPTY;
            }
        }
        else if (block instanceof DoorBlock && state.get(DoorBlock.HALF) == DoubleBlockHalf.UPPER)
        {
            return ItemStack.EMPTY;
        }
        else if (block instanceof BedBlock && state.get(BedBlock.PART) == BedPart.HEAD)
        {
            return ItemStack.EMPTY;
        }
        else if (block instanceof TallPlantBlock && state.get(TallPlantBlock.HALF) == DoubleBlockHalf.UPPER)
        {
            return ItemStack.EMPTY;
        }

        return null;
    }

    protected void overrideStackSize(BlockState state, ItemStack stack)
    {
        Block block = state.getBlock();

        if (block instanceof SlabBlock && state.get(SlabBlock.TYPE) == SlabType.DOUBLE)
        {
            stack.setCount(2);
        }
        else if (block == Blocks.SNOW)
        {
            stack.setCount(state.get(SnowBlock.LAYERS));
        }
        else if (block instanceof TurtleEggBlock)
        {
            stack.setCount(state.get(TurtleEggBlock.EGGS));
        }
        else if (block instanceof SeaPickleBlock)
        {
            stack.setCount(state.get(SeaPickleBlock.PICKLES));
        }
        else if (block instanceof CandleBlock)
        {
            stack.setCount(state.get(CandleBlock.CANDLES));
        }
    }
}
