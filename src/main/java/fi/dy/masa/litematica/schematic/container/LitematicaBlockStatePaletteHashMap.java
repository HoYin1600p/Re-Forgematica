package fi.dy.masa.litematica.schematic.container;

import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.malilib.util.Constants;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.collection.Int2ObjectBiMap;

import javax.annotation.Nullable;
import java.util.List;

public class LitematicaBlockStatePaletteHashMap implements ILitematicaBlockStatePalette
{
    private final Int2ObjectBiMap<BlockState> statePaletteMap;
    private final ILitematicaBlockStatePaletteResizer paletteResizer;
    private final int bits;

    public LitematicaBlockStatePaletteHashMap(int bitsIn, ILitematicaBlockStatePaletteResizer paletteResizer)
    {
        this.bits = bitsIn;
        this.paletteResizer = paletteResizer;
        this.statePaletteMap = Int2ObjectBiMap.create(1 << bitsIn);
    }

    @Override
    public int idFor(BlockState state)
    {
        int i = this.statePaletteMap.getRawId(state);

        if (i == -1)
        {
            i = this.statePaletteMap.add(state);

            if (i >= (1 << this.bits))
            {
                i = this.paletteResizer.onResize(this.bits + 1, state);
            }
        }

        return i;
    }

    @Override
    @Nullable
    public BlockState getBlockState(int indexKey)
    {
        return this.statePaletteMap.get(indexKey);
    }

    @Override
    public int getPaletteSize()
    {
        return this.statePaletteMap.size();
    }

    @Override
    public void readFromNBT(NbtList tagList)
    {
        final int size = tagList.size();

        // Clear any pre-registered AIR at index 0 and preserve exact serialized IDs [0..size-1].
        LitematicaBitArray.loadSerializedPalette(
                size,
                1 << this.bits,
                this.statePaletteMap::clear,
                i ->
                {
                    if (tagList.get(i).getType() != Constants.NBT.TAG_COMPOUND)
                    {
                        throw new IllegalArgumentException("Palette entry " + i + " is not a compound tag");
                    }

                    NbtCompound tag = tagList.getCompound(i);
                    BlockState state = NbtHelper.toBlockState(tag);

                    if (this.statePaletteMap.getRawId(state) != -1 && state != LitematicaBlockStateContainer.AIR_BLOCK_STATE)
                    {
                        Litematica.logger.warn("Duplicate BlockState '{}' in serialized palette at index {}; preserving exact index mapping", state, i);
                    }

                    this.statePaletteMap.put(state, i);
                });
    }

    @Override
    public NbtList writeToNBT()
    {
        NbtList tagList = new NbtList();

        for (int id = 0; id < this.statePaletteMap.size(); ++id)
        {
            BlockState state = this.statePaletteMap.get(id);

            if (state == null)
            {
                state = LitematicaBlockStateContainer.AIR_BLOCK_STATE;
            }

            NbtCompound tag = NbtHelper.fromBlockState(state);
            tagList.add(tag);
        }

        return tagList;
    }

    @Override
    public boolean setMapping(List<BlockState> list)
    {
        final int size = list.size();

        if (size <= (1 << this.bits))
        {
            this.statePaletteMap.clear();

            for (int id = 0; id < size; ++id)
            {
                this.statePaletteMap.put(list.get(id), id);
            }

            return true;
        }

        return false;
    }
}
