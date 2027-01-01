package fi.dy.masa.litematica.util;

import com.google.common.collect.ImmutableSet;
import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import net.minecraft.block.*;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.ComparatorMode;
import net.minecraft.block.enums.SlabType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.LivingEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class PlacementHandler
{
    public static final ImmutableSet<Property<?>> WHITELISTED_PROPERTIES = ImmutableSet.of(
            // BooleanProperty:
            // INVERTED - DaylightDetector
            // OPEN - Barrel, Door, FenceGate, Trapdoor
            // PERSISTENT - Leaves
            Properties.INVERTED,
            Properties.OPEN,
            Properties.PERSISTENT,
            // EnumProperty:
            // AXIS - Pillar
            // BLOCK_HALF - Stairs, Trapdoor
            // CHEST_TYPE - Chest
            // COMPARATOR_MODE - Comparator
            // DOOR_HINGE - Door
            // SLAB_TYPE - Slab - PARTIAL ONLY: TOP and BOTTOM, not DOUBLE
            // STAIR_SHAPE - Stairs (needed to get the correct state, otherwise the player facing would be a factor)
            // WALL_MOUNT_LOCATION - Button, Grindstone, Lever
            Properties.AXIS,
            Properties.BLOCK_HALF,
            Properties.CHEST_TYPE,
            Properties.COMPARATOR_MODE,
            Properties.DOOR_HINGE,
            Properties.SLAB_TYPE,
            Properties.STAIR_SHAPE,
            Properties.WALL_MOUNT_LOCATION,
            // IntProperty:
            // BITES - Cake
            // DELAY - Repeater
            // NOTE - NoteBlock
            // ROTATION - Banner, Sign, Skull
            Properties.BITES,
            Properties.DELAY,
            Properties.NOTE,
            Properties.ROTATION
    );

    public static EasyPlaceProtocol getEffectiveProtocolVersion()
    {
        MinecraftClient mc = MinecraftClient.getInstance();
        boolean singleplayer = mc != null && mc.isInSingleplayer();
        boolean spHandlingEnabled = Configs.Generic.EASY_PLACE_SP_HANDLING.getBooleanValue();
        EasyPlaceProtocol configured = (EasyPlaceProtocol) Configs.Generic.EASY_PLACE_PROTOCOL.getOptionListValue();

        return resolveEffectiveProtocol(configured, singleplayer, spHandlingEnabled, DataManager.isCarpetServer());
    }

    static EasyPlaceProtocol resolveEffectiveProtocol(EasyPlaceProtocol configured, boolean singleplayer,
                                                      boolean spHandlingEnabled, boolean carpetServer)
    {
        PlacementProtocolRules.ProtocolKind resolved = PlacementProtocolRules.resolveEffectiveProtocol(
                toProtocolKind(configured), singleplayer, spHandlingEnabled, carpetServer);
        return fromProtocolKind(resolved);
    }

    private static PlacementProtocolRules.ProtocolKind toProtocolKind(@Nullable EasyPlaceProtocol protocol)
    {
        if (protocol == null)
        {
            return PlacementProtocolRules.ProtocolKind.AUTO;
        }

        return switch (protocol)
        {
            case AUTO -> PlacementProtocolRules.ProtocolKind.AUTO;
            case V3 -> PlacementProtocolRules.ProtocolKind.V3;
            case V2 -> PlacementProtocolRules.ProtocolKind.V2;
            case SLAB_ONLY -> PlacementProtocolRules.ProtocolKind.SLAB_ONLY;
            case NONE -> PlacementProtocolRules.ProtocolKind.NONE;
        };
    }

    private static EasyPlaceProtocol fromProtocolKind(PlacementProtocolRules.ProtocolKind kind)
    {
        return switch (kind)
        {
            case AUTO -> EasyPlaceProtocol.AUTO;
            case V3 -> EasyPlaceProtocol.V3;
            case V2 -> EasyPlaceProtocol.V2;
            case SLAB_ONLY -> EasyPlaceProtocol.SLAB_ONLY;
            case NONE -> EasyPlaceProtocol.NONE;
        };
    }

    @Nullable
    public static BlockState applyPlacementProtocolToPlacementState(BlockState state, UseContext context)
    {
        if (state == null || context == null)
        {
            return state;
        }

        EasyPlaceProtocol protocol = getEffectiveProtocolVersion();

        if (protocol == EasyPlaceProtocol.V3)
        {
            return applyPlacementProtocolV3(state, context);
        }
        else if (protocol == EasyPlaceProtocol.V2)
        {
            return applyPlacementProtocolV2(state, context);
        }
        else
        {
            return state;
        }
    }

    public static boolean hasPlacementProtocolData(ItemPlacementContext ctx)
    {
        if (ctx == null)
        {
            return false;
        }

        EasyPlaceProtocol protocol = getEffectiveProtocolVersion();

        if (protocol != EasyPlaceProtocol.V3 && protocol != EasyPlaceProtocol.V2)
        {
            return false;
        }

        return getPlacementProtocolValue(ctx.getHitPos(), ctx.getBlockPos()) >= 0;
    }

    private static int getValidProtocolValue(@Nullable BlockState state, @Nullable UseContext context)
    {
        if (state == null || context == null)
        {
            return -1;
        }

        return getPlacementProtocolValue(context.getHitVec(), context.getPos());
    }

    @Nullable
    private static DirectionProperty getProtocolDirectionProperty(BlockState state, boolean excludeVertical)
    {
        DirectionProperty property = fi.dy.masa.malilib.util.BlockUtils.getFirstDirectionProperty(state);
        return (excludeVertical && property == Properties.VERTICAL_DIRECTION) ? null : property;
    }

    public static BlockState applyPlacementProtocolV2(BlockState state, UseContext context)
    {
        int protocolValue = getValidProtocolValue(state, context);

        if (protocolValue < 0)
        {
            return state;
        }

        @Nullable DirectionProperty property = getProtocolDirectionProperty(state, false);

        if (property != null)
        {
            state = applyDirectionProperty(state, context, property, protocolValue);

            if (state == null)
            {
                return null;
            }
        }
        else if (state.contains(Properties.AXIS))
        {
            Direction.Axis axis = Direction.Axis.VALUES[((protocolValue >> 1) & 0x3) % 3];

            if (Properties.AXIS.getValues().contains(axis))
            {
                state = state.with(Properties.AXIS, axis);
            }
        }

        // Divide by two, and then remove the 4 bits used for the facing
        protocolValue >>>= 5;

        if (protocolValue > 0)
        {
            Block block = state.getBlock();

            if (block instanceof RepeaterBlock)
            {
                Integer delay = protocolValue;

                if (RepeaterBlock.DELAY.getValues().contains(delay))
                {
                    state = state.with(RepeaterBlock.DELAY, delay);
                }
            }
            else if (block instanceof ComparatorBlock)
            {
                state = state.with(ComparatorBlock.MODE, ComparatorMode.SUBTRACT);
            }
        }

        if (state.contains(Properties.BLOCK_HALF))
        {
            state = state.with(Properties.BLOCK_HALF, protocolValue > 0 ? BlockHalf.TOP : BlockHalf.BOTTOM);
        }

        return state;
    }

    public static <T extends Comparable<T>> BlockState applyPlacementProtocolV3(BlockState state, UseContext context)
    {
        int protocolValue = getValidProtocolValue(state, context);

        if (protocolValue < 0)
        {
            return state;
        }

        @Nullable DirectionProperty property = getProtocolDirectionProperty(state, true);

        // DirectionProperty - allow all except: VERTICAL_DIRECTION (PointedDripstone)
        if (property != null)
        {
            state = applyDirectionProperty(state, context, property, protocolValue);

            if (state == null)
            {
                return null;
            }

            // Consume the bits used for the facing
            protocolValue >>>= 3;
        }

        // Consume the lowest unused bit
        protocolValue >>>= 1;

        List<Property<?>> propList = getSortedWhitelistedProperties(state.getBlock().getStateManager().getProperties());

        try
        {
            for (Property<?> p : propList)
            {
                @SuppressWarnings("unchecked")
                Property<T> prop = (Property<T>) p;
                List<T> list = getSortedPropertyValues(prop);

                int requiredBits = MathHelper.floorLog2(MathHelper.smallestEncompassingPowerOfTwo(list.size()));
                int bitMask = ~(0xFFFFFFFF << requiredBits);
                int valueIndex = protocolValue & bitMask;

                if (valueIndex >= 0 && valueIndex < list.size())
                {
                    T value = list.get(valueIndex);

                    if (state.get(prop).equals(value) == false &&
                        value != SlabType.DOUBLE) // don't allow duping slabs by forcing a double slab via the protocol
                    {
                        state = state.with(prop, value);
                    }

                    protocolValue >>>= requiredBits;
                }
            }
        }
        catch (Exception e)
        {
            Litematica.logger.warn("Exception trying to apply placement protocol value", e);
        }

        return state;
    }

    static List<Property<?>> getSortedWhitelistedProperties(java.util.Collection<Property<?>> properties)
    {
        List<Property<?>> propList = new ArrayList<>();

        for (Property<?> p : properties)
        {
            if ((p instanceof DirectionProperty) == false && WHITELISTED_PROPERTIES.contains(p))
            {
                propList.add(p);
            }
        }

        propList.sort(Comparator.comparing(Property::getName));
        return propList;
    }

    static <T extends Comparable<T>> List<T> getSortedPropertyValues(Property<T> prop)
    {
        List<T> list = new ArrayList<>(prop.getValues());
        list.sort(Comparable::compareTo);
        return list;
    }

    private static int getPlacementProtocolValue(Vec3d hitVec, BlockPos pos)
    {
        return (int) (hitVec.x - (double) pos.getX()) - 2;
    }

    private static BlockState applyDirectionProperty(BlockState state, UseContext context,
                                                     DirectionProperty property, int protocolValue)
    {
        Direction facingOrig = state.get(property);
        Direction facing = facingOrig;
        int decodedFacingIndex = (protocolValue & 0xF) >> 1;

        if (decodedFacingIndex == 6) // the opposite of the normal facing requested
        {
            facing = facing.getOpposite();
        }
        else if (decodedFacingIndex >= 0 && decodedFacingIndex <= 5)
        {
            facing = Direction.byId(decodedFacingIndex);

            if (property.getValues().contains(facing) == false)
            {
                LivingEntity entity = context.getEntity();
                facing = entity != null ? entity.getHorizontalFacing().getOpposite() : facingOrig;
            }
        }

        if (facing != facingOrig && property.getValues().contains(facing))
        {
            if (state.getBlock() instanceof BedBlock)
            {
                BlockPos headPos = context.pos.offset(facing);
                ItemPlacementContext ctx = context.getItemPlacementContext();
                World world = context.getWorld();

                if (world == null || ctx == null || world.getBlockState(headPos).canReplace(ctx) == false)
                {
                    return null;
                }
            }

            state = state.with(property, facing);
        }

        return state;
    }

    public static class UseContext
    {
        private final World world;
        private final BlockPos pos;
        private final Direction side;
        private final Vec3d hitVec;
        @Nullable private final LivingEntity entity;
        private final Hand hand;
        @Nullable private final ItemPlacementContext itemPlacementContext;

        private UseContext(World world, BlockPos pos, Direction side, Vec3d hitVec,
                           @Nullable LivingEntity entity, Hand hand, @Nullable ItemPlacementContext itemPlacementContext)
        {
            this.world = world;
            this.pos = pos;
            this.side = side;
            this.hitVec = hitVec;
            this.entity = entity;
            this.hand = hand;
            this.itemPlacementContext = itemPlacementContext;
        }

        /*
        public static UseContext of(World world, BlockPos pos, Direction side, Vec3d hitVec, LivingEntity entity, Hand hand)
        {
            return new UseContext(world, pos, side, hitVec, entity, hand, null);
        }
        */

        public static UseContext from(ItemPlacementContext ctx, Hand hand)
        {
            Vec3d pos = ctx.getHitPos();
            return new UseContext(ctx.getWorld(), ctx.getBlockPos(), ctx.getSide(), new Vec3d(pos.x, pos.y, pos.z),
                                  ctx.getPlayer(), hand, ctx);
        }

        public World getWorld()
        {
            return this.world;
        }

        public BlockPos getPos()
        {
            return this.pos;
        }

        public Direction getSide()
        {
            return this.side;
        }

        public Vec3d getHitVec()
        {
            return this.hitVec;
        }

        @Nullable
        public LivingEntity getEntity()
        {
            return this.entity;
        }

        public Hand getHand()
        {
            return this.hand;
        }

        @Nullable
        public ItemPlacementContext getItemPlacementContext()
        {
            return this.itemPlacementContext;
        }
    }
}
