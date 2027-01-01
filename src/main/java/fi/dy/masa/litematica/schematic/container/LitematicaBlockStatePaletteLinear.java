package fi.dy.masa.litematica.schematic.container;

import fi.dy.masa.malilib.util.Constants;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtList;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.List;

public class LitematicaBlockStatePaletteLinear implements ILitematicaBlockStatePalette
{
    private final BlockState[] states;
    private final ILitematicaBlockStatePaletteResizer resizeHandler;
    private final int bits;
    private int currentSize;

    public LitematicaBlockStatePaletteLinear(int bitsIn, ILitematicaBlockStatePaletteResizer resizeHandler)
    {
        this.states = new BlockState[1 << bitsIn];
        this.bits = bitsIn;
        this.resizeHandler = resizeHandler;
    }

    @Override
    public int idFor(BlockState state)
    {
        for (int i = 0; i < this.currentSize; ++i)
        {
            if (this.states[i] == state)
            {
                return i;
            }
        }

        final int size = this.currentSize;

        if (size < this.states.length)
        {
            this.states[size] = state;
            ++this.currentSize;
            return size;
        }
        else
        {
            return this.resizeHandler.onResize(this.bits + 1, state);
        }
    }

    @Override
    @Nullable
    public BlockState getBlockState(int indexKey)
    {
        return indexKey >= 0 && indexKey < this.currentSize ? this.states[indexKey] : null;
    }

    @Override
    public int getPaletteSize()
    {
        return this.currentSize;
    }

    @Override
    public void readFromNBT(NbtList tagList)
    {
        final int size = tagList.size();

        // Clear any pre-registered AIR at index 0 and preserve exact serialized IDs [0..size-1].
        LitematicaBitArray.loadSerializedPalette(
                size,
                this.states.length,
                () ->
                {
                    Arrays.fill(this.states, null);
                    this.currentSize = 0;
                },
                i ->
                {
                    if (tagList.get(i).getType() != Constants.NBT.TAG_COMPOUND)
                    {
                        throw new IllegalArgumentException("Palette entry " + i + " is not a compound tag");
                    }

                    NbtCompound tag = tagList.getCompound(i);
                    BlockState state = NbtHelper.toBlockState(tag);
                    this.states[i] = state;
                    this.currentSize = i + 1;
                });
    }

    static NbtList writePaletteToNBT(int size, java.util.function.IntFunction<BlockState> stateAt)
    {
        NbtList tagList = new NbtList();

        for (int id = 0; id < size; ++id)
        {
            BlockState state = stateAt.apply(id);
            tagList.add(NbtHelper.fromBlockState(state != null ? state : LitematicaBlockStateContainer.AIR_BLOCK_STATE));
        }

        return tagList;
    }

    @Override
    public NbtList writeToNBT()
    {
        return writePaletteToNBT(this.currentSize, id -> this.states[id]);
    }

    @Override
    public boolean setMapping(List<BlockState> list)
    {
        final int size = list.size();

        if (size <= this.states.length)
        {
            Arrays.fill(this.states, null);

            for (int id = 0; id < size; ++id)
            {
                this.states[id] = list.get(id);
            }

            this.currentSize = size;

            return true;
        }

        return false;
    }
}
