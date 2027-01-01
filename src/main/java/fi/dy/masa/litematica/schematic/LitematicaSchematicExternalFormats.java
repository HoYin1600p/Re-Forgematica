package fi.dy.masa.litematica.schematic;

import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.schematic.LitematicaSchematic.EntityInfo;
import fi.dy.masa.litematica.schematic.container.ILitematicaBlockStatePalette;
import fi.dy.masa.litematica.schematic.container.LitematicaBlockStateContainer;
import fi.dy.masa.litematica.util.BlockUtils;
import fi.dy.masa.litematica.util.NbtUtils;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.util.Constants;
import fi.dy.masa.malilib.util.InfoUtils;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.nbt.NbtList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

final class LitematicaSchematicExternalFormats
{
    private LitematicaSchematicExternalFormats()
    {
    }

    static boolean isValidSpongeSchematic(NbtCompound tag)
    {
        if (tag.contains("Width", Constants.NBT.TAG_ANY_NUMERIC) &&
            tag.contains("Height", Constants.NBT.TAG_ANY_NUMERIC) &&
            tag.contains("Length", Constants.NBT.TAG_ANY_NUMERIC) &&
            tag.contains("Version", Constants.NBT.TAG_INT) &&
            tag.contains("Palette", Constants.NBT.TAG_COMPOUND) &&
            tag.contains("BlockData", Constants.NBT.TAG_BYTE_ARRAY))
        {
            return LitematicaSchematic.isSizeValid(readSizeFromTagSponge(tag));
        }

        return false;
    }

    static Vec3i readSizeFromTagSponge(NbtCompound tag)
    {
        return new Vec3i(tag.getInt("Width"), tag.getInt("Height"), tag.getInt("Length"));
    }

    static boolean readSpongePaletteFromTag(NbtCompound tag, ILitematicaBlockStatePalette palette)
    {
        final int size = tag.getKeys().size();
        List<BlockState> list = new ArrayList<>(size);
        BlockState air = Blocks.AIR.getDefaultState();

        for (int i = 0; i < size; ++i)
        {
            list.add(air);
        }

        for (String key : tag.getKeys())
        {
            int id = tag.getInt(key);
            Optional<BlockState> stateOptional = BlockUtils.getBlockStateFromString(key);
            BlockState state;

            if (stateOptional.isPresent())
            {
                state = stateOptional.get();
            }
            else
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.WARNING, "Unknown block in the Sponge schematic palette: '" + key + "'");
                state = LitematicaBlockStateContainer.AIR_BLOCK_STATE;
            }

            if (id < 0 || id >= size)
            {
                String msg = "Invalid ID in the Sponge schematic palette: '" + id + "'";
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, msg);
                Litematica.logger.error(msg);
                return false;
            }

            list.set(id, state);
        }

        return palette.setMapping(list);
    }

    @Nullable
    static LitematicaBlockStateContainer readSpongeBlocksFromTag(NbtCompound tag, Vec3i size)
    {
        if (tag.contains("Palette", Constants.NBT.TAG_COMPOUND) &&
            tag.contains("BlockData", Constants.NBT.TAG_BYTE_ARRAY))
        {
            NbtCompound paletteTag = tag.getCompound("Palette");
            byte[] blockData = tag.getByteArray("BlockData");
            int paletteSize = paletteTag.getKeys().size();
            LitematicaBlockStateContainer container = LitematicaBlockStateContainer.createContainer(paletteSize, blockData, size);

            if (container == null)
            {
                String msg = "Failed to read blocks from Sponge schematic";
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, msg);
                Litematica.logger.error(msg);
                return null;
            }

            return container;
        }

        return null;
    }

    static Map<BlockPos, NbtCompound> readSpongeBlockEntitiesFromTag(NbtCompound tag)
    {
        Map<BlockPos, NbtCompound> blockEntities = new HashMap<>();
        int version = tag.getInt("Version");
        String tagName = version == 1 ? "TileEntities" : "BlockEntities";
        NbtList tagList = tag.getList(tagName, Constants.NBT.TAG_COMPOUND);
        final int size = tagList.size();

        for (int i = 0; i < size; ++i)
        {
            NbtCompound beTag = tagList.getCompound(i);
            BlockPos pos = NbtUtils.readBlockPosFromArrayTag(beTag, "Pos");

            if (pos != null && beTag.isEmpty() == false)
            {
                beTag.putString("id", beTag.getString("Id"));
                beTag.remove("Id");
                beTag.remove("Pos");

                if (version == 1)
                {
                    beTag.remove("ContentVersion");
                }

                blockEntities.put(pos, beTag);
            }
        }

        return blockEntities;
    }

    @FunctionalInterface
    private interface EntityEntryHandler
    {
        void accept(NbtCompound entityData, Vec3d pos, List<EntityInfo> out);
    }

    private static List<EntityInfo> readEntitiesFromTagList(
            NbtCompound tag,
            String listKey,
            String posKey,
            EntityEntryHandler handler)
    {
        List<EntityInfo> entities = new ArrayList<>();
        NbtList tagList = tag.getList(listKey, Constants.NBT.TAG_COMPOUND);
        final int size = tagList.size();

        for (int i = 0; i < size; ++i)
        {
            NbtCompound entityData = tagList.getCompound(i);
            Vec3d pos = NbtUtils.readVec3dFromListTag(entityData, posKey);

            if (pos != null)
            {
                handler.accept(entityData, pos, entities);
            }
        }

        return entities;
    }

    static List<EntityInfo> readSpongeEntitiesFromTag(NbtCompound tag)
    {
        return readEntitiesFromTagList(tag, "Entities", "Pos", (entityData, pos, entities) -> {
            if (entityData.isEmpty() == false)
            {
                entityData.putString("id", entityData.getString("Id"));
                entityData.remove("Id");
                entities.add(new EntityInfo(pos, entityData));
            }
        });
    }

    static int readVanillaStructureBlocks(
            NbtList blockList,
            LitematicaBlockStateContainer container,
            ILitematicaBlockStatePalette palette,
            Map<BlockPos, NbtCompound> tileMap,
            BlockState air,
            BlockState zeroState,
            int airId)
    {
        final int count = blockList.size();
        int totalBlocks = 0;

        for (int i = 0; i < count; ++i)
        {
            NbtCompound blockTag = blockList.getCompound(i);
            BlockPos pos = LitematicaSchematic.readBlockPosFromNbtList(blockTag, "pos");

            if (pos == null)
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.ERROR, "Failed to read block position for vanilla structure");
                return -1;
            }

            int id = blockTag.getInt("state");
            BlockState state = resolveVanillaPaletteState(palette, id, airId, air, zeroState);

            if (state == null)
            {
                state = air;
            }
            else if (state != air)
            {
                ++totalBlocks;
            }

            container.set(pos.getX(), pos.getY(), pos.getZ(), state);

            if (blockTag.contains("nbt", Constants.NBT.TAG_COMPOUND))
            {
                tileMap.put(pos, blockTag.getCompound("nbt"));
            }
        }

        return totalBlocks;
    }

    @Nullable
    private static BlockState resolveVanillaPaletteState(
            ILitematicaBlockStatePalette palette,
            int id,
            int airId,
            BlockState air,
            BlockState zeroState)
    {
        if (airId == -1)
        {
            return palette.getBlockState(id + 1);
        }
        if (airId == 0)
        {
            return palette.getBlockState(id);
        }
        if (id == 0)
        {
            return zeroState;
        }
        if (id == airId)
        {
            return air;
        }
        return palette.getBlockState(id);
    }

    static List<BlockState> buildVanillaPaletteList(NbtList paletteTag)
    {
        int paletteSize = paletteTag.size();
        List<BlockState> list = new ArrayList<>(paletteSize);

        for (int id = 0; id < paletteSize; ++id)
        {
            list.add(NbtHelper.toBlockState(paletteTag.getCompound(id)));
        }

        return list;
    }

    static int normalizeVanillaPaletteAir(List<BlockState> list, BlockState air)
    {
        BlockState zeroState = list.get(0);
        int airId = list.indexOf(air);

        if (airId != 0)
        {
            if (airId == -1)
            {
                list.add(0, air);
            }
            else
            {
                list.set(0, air);
                list.set(airId, zeroState);
            }
        }

        return airId;
    }

    static List<EntityInfo> readEntitiesFromVanillaStructure(NbtCompound tag)
    {
        return readEntitiesFromTagList(tag, "entities", "pos", (entityData, pos, entities) -> {
            if (entityData.contains("nbt", Constants.NBT.TAG_COMPOUND))
            {
                entities.add(new EntityInfo(pos, entityData.getCompound("nbt")));
            }
        });
    }
}
