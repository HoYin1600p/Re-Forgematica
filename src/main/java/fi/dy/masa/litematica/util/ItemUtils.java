package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.Litematica;
import net.minecraft.block.AbstractSkullBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.enums.SlabType;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.registry.Registry;
import net.minecraft.world.World;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class ItemUtils
{
    private static final IdentityHashMap<BlockState, ItemStack> ITEMS_FOR_STATES = new IdentityHashMap<>();
    private static final Set<Block> WARNED_PICK_STACK_BLOCKS = ConcurrentHashMap.newKeySet();

    public static void clearPickStackWarnings()
    {
        WARNED_PICK_STACK_BLOCKS.clear();
    }

    public static boolean areTagsEqualIgnoreDamage(ItemStack stackReference, ItemStack stackToCheck)
    {
        NbtCompound tagReference = stackReference.getNbt();
        NbtCompound tagToCheck = stackToCheck.getNbt();

        if (tagReference != null && tagToCheck != null)
        {
            Set<String> keysReference = new HashSet<>(tagReference.getKeys());

            for (String key : keysReference)
            {
                if (key.equals("Damage"))
                {
                    continue;
                }

                if (Objects.equals(tagReference.get(key), tagToCheck.get(key)) == false)
                {
                    return false;
                }
            }

            return true;
        }

        return (tagReference == null) && (tagToCheck == null);
    }

    public static ItemStack getItemForState(@Nullable BlockState state)
    {
        if (state == null)
        {
            return ItemStack.EMPTY;
        }

        ItemStack stack = ITEMS_FOR_STATES.get(state);
        return stack != null ? stack.copy() : ItemStack.EMPTY;
    }

    public static void setItemForBlock(@Nullable World world, @Nullable BlockPos pos, @Nullable BlockState state)
    {
        if (world == null || pos == null || state == null)
        {
            return;
        }

        if (ITEMS_FOR_STATES.containsKey(state) == false)
        {
            getItemForBlock(world, pos, state, false);
        }
    }

    public static ItemStack getItemForBlock(@Nullable World world, @Nullable BlockPos pos, @Nullable BlockState state, boolean checkCache)
    {
        if (state == null)
        {
            return ItemStack.EMPTY;
        }

        if (checkCache)
        {
            ItemStack stack = ITEMS_FOR_STATES.get(state);

            if (stack != null)
            {
                return stack.copy();
            }
        }

        if (state.isAir())
        {
            return ItemStack.EMPTY;
        }

        ItemStack stack = getStateToItemOverride(state);
        boolean cacheable = true;

        if (stack.isEmpty())
        {
            if (world == null || pos == null)
            {
                return ItemStack.EMPTY;
            }

            try
            {
                stack = state.getBlock().getPickStack(world, pos, state);
            }
            catch (Exception e)
            {
                if (WARNED_PICK_STACK_BLOCKS.add(state.getBlock()))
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
            overrideStackSize(state, stack);
        }

        if (cacheable)
        {
            ITEMS_FOR_STATES.put(state, stack);
        }

        return stack.copy();
    }

    public static ItemStack getStateToItemOverride(BlockState state)
    {
        if (state.getBlock() == Blocks.LAVA)
        {
            return new ItemStack(Items.LAVA_BUCKET);
        }
        else if (state.getBlock() == Blocks.WATER)
        {
            return new ItemStack(Items.WATER_BUCKET);
        }

        return ItemStack.EMPTY;
    }

    private static void overrideStackSize(BlockState state, ItemStack stack)
    {
        if (state.getBlock() instanceof SlabBlock && state.get(SlabBlock.TYPE) == SlabType.DOUBLE)
        {
            stack.setCount(2);
        }
    }

    public static ItemStack storeTEInStack(ItemStack stack, @Nullable BlockEntity te)
    {
        if (stack == null || stack.isEmpty() || te == null)
        {
            return stack;
        }

        NbtCompound nbt = te.createNbt();

        if (nbt == null)
        {
            return stack;
        }

        if (nbt.contains("Owner") && stack.getItem() instanceof BlockItem &&
            ((BlockItem) stack.getItem()).getBlock() instanceof AbstractSkullBlock)
        {
            NbtCompound tagOwner = nbt.getCompound("Owner");
            NbtCompound tagSkull = new NbtCompound();

            tagSkull.put("SkullOwner", tagOwner);
            stack.setNbt(tagSkull);

            return stack;
        }
        else
        {
            NbtCompound tagLore = new NbtCompound();
            NbtList tagList = new NbtList();

            tagList.add(NbtString.of("(+NBT)"));
            tagLore.put("Lore", tagList);
            stack.setSubNbt("display", tagLore);
            stack.setSubNbt("BlockEntityTag", nbt);

            return stack;
        }
    }

    public static String getStackString(@Nullable ItemStack stack)
    {
        if (stack != null && stack.isEmpty() == false)
        {
            Identifier rl = Registry.ITEM.getId(stack.getItem());

            return String.format("[%s - display: %s - NBT: %s] (%s)",
                                 rl != null ? rl.toString() : "null", stack.getName().getString(),
                                 stack.getNbt() != null ? stack.getNbt().toString() : "<no NBT>", stack);
        }

        return "<empty>";
    }
}
