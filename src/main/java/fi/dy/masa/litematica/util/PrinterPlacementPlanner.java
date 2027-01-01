package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.util.PrinterPlacementMath.Axis;
import fi.dy.masa.litematica.util.PrinterPlacementMath.DoubleBlockAction;
import fi.dy.masa.litematica.util.PrinterPlacementMath.Facing;
import fi.dy.masa.litematica.util.PrinterPlacementMath.LookAngles;
import fi.dy.masa.litematica.util.PrinterPlacementMath.WallMountMode;
import fi.dy.masa.litematica.world.WorldSchematic;
import net.minecraft.block.BannerBlock;
import net.minecraft.block.BedBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.CocoaBlock;
import net.minecraft.block.ComparatorBlock;
import net.minecraft.block.DeadCoralWallFanBlock;
import net.minecraft.block.DispenserBlock;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.LadderBlock;
import net.minecraft.block.ObserverBlock;
import net.minecraft.block.PistonBlock;
import net.minecraft.block.RepeaterBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.SignBlock;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.TallPlantBlock;
import net.minecraft.block.TripwireHookBlock;
import net.minecraft.block.WallBannerBlock;
import net.minecraft.block.WallRedstoneTorchBlock;
import net.minecraft.block.WallSignBlock;
import net.minecraft.block.WallSkullBlock;
import net.minecraft.block.WallTorchBlock;
import net.minecraft.block.enums.BedPart;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.block.enums.WallMountLocation;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

final class PrinterPlacementPlanner
{
    private static final float ROTATION_YAW_TOLERANCE_DEGREES = 11.24F;
    private static final float ROTATION_PITCH_TOLERANCE_DEGREES = 90.0F;

    private static final Set<String> IGNORED_PLACEMENT_MATCH_PROPERTY_NAMES = Set.of(
            "enabled",
            "extended",
            "lit",
            "locked",
            "powered",
            "triggered"
    );

    private static final List<LookAngles> SIMULATION_ROTATIONS = List.of(
            PrinterPlacementMath.lookAnglesForFacing(Facing.SOUTH),
            PrinterPlacementMath.lookAnglesForFacing(Facing.WEST),
            PrinterPlacementMath.lookAnglesForFacing(Facing.NORTH),
            PrinterPlacementMath.lookAnglesForFacing(Facing.EAST),
            PrinterPlacementMath.lookAnglesForFacing(Facing.UP),
            PrinterPlacementMath.lookAnglesForFacing(Facing.DOWN)
    );

    private PrinterPlacementPlanner()
    {
    }

    static List<BlockPos> getReachablePositions(MinecraftClient mc, PrinterPositionCache cache, long currentTick)
    {
        double range = Configs.Generic.PRINTER_RANGE.getDoubleValue();
        Vec3d playerVec = mc.player.getPos();
        Vec3d eyePos = mc.player.getEyePos();
        int minX = PrinterPositionCache.minReachableBlockCoord(eyePos.x, range);
        int maxX = PrinterPositionCache.maxReachableBlockCoord(eyePos.x, range);
        int minY = PrinterPositionCache.minReachableBlockCoord(eyePos.y, range);
        int maxY = PrinterPositionCache.maxReachableBlockCoord(eyePos.y, range);
        int minZ = PrinterPositionCache.minReachableBlockCoord(eyePos.z, range);
        int maxZ = PrinterPositionCache.maxReachableBlockCoord(eyePos.z, range);
        List<BlockPos> positions = new ArrayList<>();

        for (int y = minY; y <= maxY; ++y)
        {
            for (int x = minX; x <= maxX; ++x)
            {
                for (int z = minZ; z <= maxZ; ++z)
                {
                    if (cache.isOnCooldown(x, y, z, currentTick))
                    {
                        continue;
                    }

                    BlockPos pos = new BlockPos(x, y, z);

                    if (DataManager.getRenderLayerRange().isPositionWithinRange(pos) == false)
                    {
                        continue;
                    }

                    if (PrinterPlacementMath.isBlockCenterWithinReach(
                            eyePos.x, eyePos.y, eyePos.z, x, y, z, range) == false)
                    {
                        continue;
                    }

                    if (PrinterPlacementMath.isTooCloseToPlayer(
                            playerVec.x, playerVec.y, playerVec.z,
                            eyePos.x, eyePos.y, eyePos.z,
                            x, y, z))
                    {
                        continue;
                    }

                    positions.add(pos);
                }
            }
        }

        positions.sort(Comparator.comparingDouble(pos -> PrinterPlacementMath.squaredDistanceEyeToBlockCenter(
                eyePos.x, eyePos.y, eyePos.z, pos.getX(), pos.getY(), pos.getZ())));
        return positions;
    }

    static boolean readsPlayerLookDirection(BlockState state)
    {
        if (isSixDirectionRedstoneBlock(state))
        {
            return true;
        }

        if (state.contains(Properties.WALL_MOUNT_LOCATION))
        {
            return true;
        }

        return state.contains(Properties.FACING) && state.contains(Properties.HORIZONTAL_FACING) == false;
    }

    @Nullable
    static PlacementTarget resolvePlacementTarget(WorldSchematic schematicWorld, BlockPos pos)
    {
        BlockState state = schematicWorld.getBlockState(pos);

        if (state.isAir())
        {
            return null;
        }

        Block block = state.getBlock();

        if (state.contains(Properties.DOUBLE_BLOCK_HALF))
        {
            boolean isUpper = state.get(Properties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER;

            if (PrinterPlacementMath.resolveDoubleBlockAction(isUpper) == DoubleBlockAction.SKIP_UPPER_OR_HEAD)
            {
                return null;
            }
        }

        if (block instanceof BedBlock && state.contains(BedBlock.PART))
        {
            boolean isHead = state.get(BedBlock.PART) == BedPart.HEAD;

            if (PrinterPlacementMath.resolveBedAction(isHead) == DoubleBlockAction.SKIP_UPPER_OR_HEAD)
            {
                return null;
            }
        }

        return new PlacementTarget(pos, state);
    }

    static boolean hasMultiBlockClearance(MinecraftClient mc, Hand hand, BlockPos pos, BlockState stateSchematic)
    {
        Block block = stateSchematic.getBlock();

        if (block instanceof DoorBlock || block instanceof TallPlantBlock || stateSchematic.contains(Properties.DOUBLE_BLOCK_HALF))
        {
            return canReplaceTarget(mc, hand, pos.up());
        }

        if (block instanceof BedBlock && stateSchematic.contains(BedBlock.FACING))
        {
            Direction facing = stateSchematic.get(BedBlock.FACING);
            return canReplaceTarget(mc, hand, pos.offset(facing));
        }

        return true;
    }

    static boolean canReplaceTarget(MinecraftClient mc, Hand hand, BlockPos pos)
    {
        BlockHitResult hitResult = new BlockHitResult(Vec3d.ofCenter(pos), Direction.UP, pos, false);
        ItemPlacementContext ctx = new ItemPlacementContext(new ItemUsageContext(mc.player, hand, hitResult));

        return mc.world.getBlockState(pos).canReplace(ctx);
    }

    static boolean canPlaceSecondSlab(BlockState stateSchematic, BlockState stateClient)
    {
        return stateSchematic.getBlock() instanceof SlabBlock &&
               stateSchematic.get(SlabBlock.TYPE) == SlabType.DOUBLE &&
               stateClient.getBlock() instanceof SlabBlock &&
               stateClient.get(SlabBlock.TYPE) != SlabType.DOUBLE &&
               stateSchematic.getBlock() == stateClient.getBlock();
    }

    static Vec3d getHitPos(BlockPos pos, BlockState stateSchematic, EasyPlaceProtocol protocol)
    {
        Vec3d hitPos = Vec3d.ofCenter(pos);

        if (protocol == EasyPlaceProtocol.V3)
        {
            return WorldUtils.applyPlacementProtocolV3(pos, stateSchematic, hitPos);
        }

        if (protocol == EasyPlaceProtocol.V2)
        {
            return WorldUtils.applyCarpetProtocolHitVec(pos, stateSchematic, hitPos);
        }

        if (protocol == EasyPlaceProtocol.SLAB_ONLY)
        {
            return WorldUtils.applyBlockSlabProtocol(pos, stateSchematic, hitPos);
        }

        return hitPos;
    }

    @Nullable
    static PlacementPlan createPlacementPlan(MinecraftClient mc, BlockState state, ItemStack stack, Hand hand,
                                             BlockPos pos, Vec3d hitPos, Direction fallbackSide,
                                             boolean allowCollisionBypass)
    {
        boolean inVehicle = mc.player.hasVehicle();
        double maxReach = Configs.Generic.PRINTER_RANGE.getDoubleValue();
        Vec3d eyePos = mc.player.getEyePos();

        PlacementPlan directPlan = getDirectPlacementPlan(mc, hand, state, pos, hitPos, fallbackSide, inVehicle, eyePos, maxReach);

        if (directPlan != null && (allowCollisionBypass || canPlaceWithCollisionCheck(mc, hand, pos, directPlan.hitResult, state)))
        {
            return directPlan;
        }

        PlacementPlan simulatedPlan = getSimulatedPlacementPlan(mc, state, stack, hand, pos, hitPos, fallbackSide, inVehicle, eyePos, maxReach, allowCollisionBypass);

        if (simulatedPlan != null)
        {
            return simulatedPlan;
        }

        BlockHitResult fallbackHit = new BlockHitResult(hitPos, fallbackSide, pos, false);

        if (isValidPlacementContext(mc, hand, pos, fallbackHit, allowCollisionBypass) == false)
        {
            return null;
        }

        if (allowCollisionBypass == false && mc.world.canPlace(state, pos, ShapeContext.of(mc.player)) == false)
        {
            return null;
        }

        LookAngles rotation = resolveLookAnglesForFallback(mc, state);
        return new PlacementPlan(fallbackHit, Vec3d.ofCenter(pos), rotation, false);
    }

    @Nullable
    private static PlacementPlan getDirectPlacementPlan(MinecraftClient mc, Hand hand, BlockState state,
                                                        BlockPos pos, Vec3d hitPos, Direction fallbackSide,
                                                        boolean inVehicle, Vec3d eyePos, double maxReach)
    {
        WallMountMode wallMountMode = getWallMountMode(state);

        if (wallMountMode != null)
        {
            if (inVehicle)
            {
                return null;
            }

            Facing horizontalFacing = toFacing(getHorizontalSupportFace(state));

            if (horizontalFacing == null || horizontalFacing.isHorizontal() == false)
            {
                return null;
            }

            Facing supportFacing = PrinterPlacementMath.supportFaceForWallMount(wallMountMode, horizontalFacing);
            Direction supportFace = toDirection(supportFacing);

            if (supportFace == null)
            {
                return null;
            }

            BlockHitResult hitResult = getSupportFaceHitResult(pos, supportFace);

            if (isReachableHit(eyePos, hitResult.getPos(), maxReach) == false ||
                isContextTargetingPos(mc, hand, hitResult, pos) == false)
            {
                return null;
            }

            LookAngles rotation = null;

            if (PrinterPlacementMath.matchesWallMountLook(mc.player.getYaw(), mc.player.getPitch(), wallMountMode, horizontalFacing) == false)
            {
                rotation = PrinterPlacementMath.lookAnglesForWallMount(wallMountMode, horizontalFacing);
            }

            return new PlacementPlan(hitResult, hitResult.getPos(), rotation, true);
        }

        if (isWallAttachedBlock(state))
        {
            if (inVehicle)
            {
                return null;
            }

            Direction supportFace = getHorizontalSupportFace(state);

            if (supportFace != null)
            {
                if (state.getBlock() instanceof CocoaBlock)
                {
                    supportFace = supportFace.getOpposite();
                }

                BlockHitResult hitResult = getSupportFaceHitResult(pos, supportFace);

                if (isReachableHit(eyePos, hitResult.getPos(), maxReach) &&
                    isContextTargetingPos(mc, hand, hitResult, pos))
                {
                    Facing desiredLook = toFacing(supportFace.getOpposite());
                    LookAngles rotation = resolveRotationIfNeeded(mc, desiredLook, true);
                    return new PlacementPlan(hitResult, hitResult.getPos(), rotation, true);
                }
            }

            return null;
        }

        Direction redstoneLookDirection = getRedstonePlacementLookDirection(state);

        if (redstoneLookDirection != null)
        {
            BlockHitResult hitResult = new BlockHitResult(hitPos, fallbackSide, pos, false);

            if (isContextTargetingPos(mc, hand, hitResult, pos))
            {
                Facing desiredLook = toFacing(redstoneLookDirection);
                boolean horizontalOnly = isSixDirectionRedstoneBlock(state) == false &&
                                         redstoneLookDirection.getAxis().isHorizontal();
                LookAngles rotation = resolveRotationIfNeeded(mc, desiredLook, horizontalOnly);
                return new PlacementPlan(hitResult, Vec3d.ofCenter(pos), rotation, false);
            }
        }

        return getRotationPropertyPlacementPlan(mc, hand, state, pos, hitPos, inVehicle, eyePos, maxReach);
    }

    @Nullable
    private static PlacementPlan getRotationPropertyPlacementPlan(MinecraftClient mc, Hand hand, BlockState state,
                                                                  BlockPos pos, Vec3d hitPos, boolean inVehicle,
                                                                  Vec3d eyePos, double maxReach)
    {
        if (state.contains(Properties.ROTATION) == false)
        {
            return null;
        }

        if (inVehicle)
        {
            return null;
        }

        int rotationValue = state.get(Properties.ROTATION);
        Block block = state.getBlock();
        boolean invertHalfTurn = block instanceof BannerBlock || block instanceof SignBlock;
        float targetYaw = PrinterPlacementMath.yawForRotationProperty(rotationValue, invertHalfTurn);

        BlockHitResult hitResult = getStandingRotationHitResult(pos, hitPos);
        Vec3d physicalStandingTop = new Vec3d(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D);

        if (isReachableHit(eyePos, physicalStandingTop, maxReach) == false ||
            isContextTargetingPos(mc, hand, hitResult, pos) == false)
        {
            return null;
        }

        LookAngles rotation = null;

        if (PrinterPlacementMath.anglesWithinTolerance(
                mc.player.getYaw(), mc.player.getPitch(),
                targetYaw, 0.0F,
                ROTATION_YAW_TOLERANCE_DEGREES, ROTATION_PITCH_TOLERANCE_DEGREES) == false)
        {
            rotation = PrinterPlacementMath.lookAnglesForYaw(targetYaw);
        }

        return new PlacementPlan(hitResult, physicalStandingTop, rotation, true);
    }

    @Nullable
    private static PlacementPlan getSimulatedPlacementPlan(MinecraftClient mc, BlockState targetState, ItemStack stack,
                                                           Hand hand, BlockPos pos, Vec3d hitPos, Direction fallbackSide,
                                                           boolean inVehicle, Vec3d eyePos, double maxReach,
                                                           boolean allowCollisionBypass)
    {
        if (!(stack.getItem() instanceof BlockItem blockItem) || targetState.getProperties().isEmpty())
        {
            return null;
        }

        List<HitResultCandidate> candidates = getHitResultCandidates(targetState, pos, hitPos, fallbackSide, inVehicle, eyePos, maxReach);
        float originalYaw = mc.player.getYaw();
        float originalPitch = mc.player.getPitch();
        boolean originalSneaking = mc.player.isSneaking();
        LookAngles currentLook = new LookAngles(originalYaw, originalPitch);

        PlacementPlan bestPlan = null;
        int bestScore = 0;
        boolean bestUsesCurrentLook = false;

        try
        {
            for (HitResultCandidate candidate : candidates)
            {
                if (candidate.sneak && inVehicle)
                {
                    continue;
                }

                if (isValidPlacementContext(mc, hand, pos, candidate.hitResult, allowCollisionBypass) == false)
                {
                    continue;
                }

                // Current-look-first rule: check player's existing rotation before sending any spoof packet.
                BlockState currentLookState = simulatePlacementState(mc, blockItem, hand, candidate.hitResult,
                        currentLook, originalSneaking || candidate.sneak);

                if (currentLookState != null &&
                    (allowCollisionBypass || mc.world.canPlace(currentLookState, pos, ShapeContext.of(mc.player))))
                {
                    int currentScore = getPlacementMatchScore(targetState, currentLookState);

                    if (currentScore > bestScore || (currentScore == bestScore && bestUsesCurrentLook == false && currentScore > 0))
                    {
                        bestScore = currentScore;
                        bestPlan = new PlacementPlan(candidate.hitResult, candidate.physicalHitPos, null, candidate.sneak);
                        bestUsesCurrentLook = true;
                    }
                }

                for (LookAngles rotation : SIMULATION_ROTATIONS)
                {
                    BlockState resultState = simulatePlacementState(mc, blockItem, hand, candidate.hitResult,
                            rotation, originalSneaking || candidate.sneak);

                    if (resultState == null)
                    {
                        continue;
                    }

                    if (allowCollisionBypass == false &&
                        mc.world.canPlace(resultState, pos, ShapeContext.of(mc.player)) == false)
                    {
                        continue;
                    }

                    int score = getPlacementMatchScore(targetState, resultState);

                    if (score > bestScore)
                    {
                        bestScore = score;
                        bestPlan = new PlacementPlan(candidate.hitResult, candidate.physicalHitPos, rotation, candidate.sneak);
                        bestUsesCurrentLook = false;
                    }
                }
            }
        }
        finally
        {
            mc.player.setYaw(originalYaw);
            mc.player.setPitch(originalPitch);
            mc.player.setSneaking(originalSneaking);
        }

        return bestScore > 1 ? bestPlan : null;
    }

    @Nullable
    private static BlockState simulatePlacementState(MinecraftClient mc, BlockItem blockItem, Hand hand,
                                                       BlockHitResult hitResult, LookAngles rotation, boolean sneaking)
    {
        mc.player.setYaw(rotation.yaw());
        mc.player.setPitch(rotation.pitch());
        mc.player.setSneaking(sneaking);

        ItemPlacementContext ctx = new ItemPlacementContext(new ItemUsageContext(mc.player, hand, hitResult));
        return blockItem.getBlock().getPlacementState(ctx);
    }

    private static boolean isContextTargetingPos(MinecraftClient mc, Hand hand, BlockHitResult hitResult, BlockPos targetPos)
    {
        ItemPlacementContext ctx = new ItemPlacementContext(new ItemUsageContext(mc.player, hand, hitResult));
        return ctx.getBlockPos().equals(targetPos);
    }

    private static boolean isValidPlacementContext(MinecraftClient mc, Hand hand, BlockPos targetPos,
                                                   BlockHitResult hitResult, boolean allowCollisionBypass)
    {
        if (allowCollisionBypass)
        {
            return hitResult.getBlockPos().equals(targetPos);
        }

        ItemPlacementContext ctx = new ItemPlacementContext(new ItemUsageContext(mc.player, hand, hitResult));
        return ctx.getBlockPos().equals(targetPos) && ctx.canPlace();
    }

    private static boolean canPlaceWithCollisionCheck(MinecraftClient mc, Hand hand, BlockPos targetPos,
                                                      BlockHitResult hitResult, BlockState state)
    {
        return isContextTargetingPos(mc, hand, hitResult, targetPos) &&
               mc.world.canPlace(state, targetPos, ShapeContext.of(mc.player));
    }

    private static boolean isReachableHit(Vec3d eyePos, Vec3d targetPos, double maxReach)
    {
        return PrinterPlacementMath.isWithinReach(
                eyePos.x, eyePos.y, eyePos.z,
                targetPos.x, targetPos.y, targetPos.z,
                maxReach);
    }

    @Nullable
    private static LookAngles resolveLookAnglesForFallback(MinecraftClient mc, BlockState state)
    {
        Direction lookDirection = getPlacementLookDirection(state);

        if (lookDirection == null)
        {
            return null;
        }

        boolean horizontalOnly = state.contains(Properties.HORIZONTAL_FACING) &&
                                 state.contains(Properties.FACING) == false;
        return resolveRotationIfNeeded(mc, toFacing(lookDirection), horizontalOnly);
    }

    @Nullable
    private static LookAngles resolveRotationIfNeeded(MinecraftClient mc, @Nullable Facing desiredLook, boolean horizontalOnly)
    {
        if (desiredLook == null)
        {
            return null;
        }

        if (PrinterPlacementMath.anglesMatchFacing(mc.player.getYaw(), mc.player.getPitch(), desiredLook, horizontalOnly))
        {
            return null;
        }

        return PrinterPlacementMath.lookAnglesForFacing(desiredLook);
    }

    private static BlockHitResult getStandingRotationHitResult(BlockPos pos, Vec3d encodedHitPos)
    {
        BlockPos supportPos = pos.down();
        Vec3d supportHitPos = new Vec3d(encodedHitPos.x, pos.getY(), encodedHitPos.z);

        return new BlockHitResult(supportHitPos, Direction.UP, supportPos, false);
    }

    private static BlockHitResult getSupportFaceHitResult(BlockPos pos, Direction side)
    {
        BlockPos supportPos = pos.offset(side.getOpposite());
        Vec3d supportHitPos = Vec3d.ofCenter(supportPos).add(
                side.getOffsetX() * 0.5D,
                side.getOffsetY() * 0.5D,
                side.getOffsetZ() * 0.5D
        );

        return new BlockHitResult(supportHitPos, side, supportPos, false);
    }

    @Nullable
    private static WallMountMode getWallMountMode(BlockState state)
    {
        if (state.contains(Properties.WALL_MOUNT_LOCATION) == false)
        {
            return null;
        }

        WallMountLocation location = state.get(Properties.WALL_MOUNT_LOCATION);
        return switch (location)
        {
            case FLOOR -> WallMountMode.FLOOR;
            case WALL -> WallMountMode.WALL;
            case CEILING -> WallMountMode.CEILING;
        };
    }

    private static boolean isWallAttachedBlock(BlockState state)
    {
        Block block = state.getBlock();

        return block instanceof LadderBlock ||
               block instanceof WallBannerBlock ||
               block instanceof WallSignBlock ||
               block instanceof WallSkullBlock ||
               block instanceof WallTorchBlock ||
               block instanceof WallRedstoneTorchBlock ||
               block instanceof DeadCoralWallFanBlock ||
               block instanceof TripwireHookBlock ||
               block instanceof CocoaBlock;
    }

    @Nullable
    private static Direction getHorizontalSupportFace(BlockState state)
    {
        if (state.contains(Properties.HORIZONTAL_FACING))
        {
            return state.get(Properties.HORIZONTAL_FACING);
        }

        if (state.contains(Properties.FACING))
        {
            Direction direction = state.get(Properties.FACING);
            return direction.getAxis().isHorizontal() ? direction : null;
        }

        return null;
    }

    @Nullable
    private static Direction getRedstonePlacementLookDirection(BlockState state)
    {
        if (isDirectionalRedstoneBlock(state) == false)
        {
            return null;
        }

        if (state.getBlock() instanceof ObserverBlock && state.contains(Properties.FACING))
        {
            return state.get(Properties.FACING);
        }

        return getPlacementLookDirection(state);
    }

    private static boolean isSixDirectionRedstoneBlock(BlockState state)
    {
        Block block = state.getBlock();

        return block instanceof ObserverBlock ||
               block instanceof DispenserBlock ||
               block instanceof PistonBlock;
    }

    private static boolean isDirectionalRedstoneBlock(BlockState state)
    {
        Block block = state.getBlock();

        return isSixDirectionRedstoneBlock(state) ||
               block instanceof RepeaterBlock ||
               block instanceof ComparatorBlock;
    }

    private static List<HitResultCandidate> getHitResultCandidates(BlockState state, BlockPos pos, Vec3d hitPos,
                                                                   Direction fallbackSide, boolean inVehicle,
                                                                   Vec3d eyePos, double maxReach)
    {
        List<HitResultCandidate> hitResults = new ArrayList<>();
        List<Direction> sides = getSideCandidates(state, fallbackSide);
        Vec3d physicalCenter = Vec3d.ofCenter(pos);

        for (Direction side : sides)
        {
            BlockHitResult directHit = new BlockHitResult(hitPos, side, pos, false);

            if (isReachableHit(eyePos, physicalCenter, maxReach))
            {
                addHitResult(hitResults, directHit, physicalCenter, false);
            }
        }

        if (inVehicle == false && state.contains(Properties.FACING))
        {
            Direction facing = state.get(Properties.FACING);
            BlockHitResult supportHit = getSupportFaceHitResult(pos, facing);

            if (isReachableHit(eyePos, supportHit.getPos(), maxReach))
            {
                addHitResult(hitResults, supportHit, supportHit.getPos(), true);
            }
        }

        return hitResults;
    }

    private static void addHitResult(List<HitResultCandidate> hitResults, BlockHitResult hitResult,
                                     Vec3d physicalHitPos, boolean sneak)
    {
        for (HitResultCandidate existing : hitResults)
        {
            if (existing.hitResult.getBlockPos().equals(hitResult.getBlockPos()) &&
                existing.hitResult.getSide() == hitResult.getSide() &&
                existing.sneak == sneak)
            {
                return;
            }
        }

        hitResults.add(new HitResultCandidate(hitResult, physicalHitPos, sneak));
    }

    private static List<Direction> getSideCandidates(BlockState state, Direction fallbackSide)
    {
        List<Direction> sides = new ArrayList<>();

        if (state.contains(Properties.FACING))
        {
            addSideCandidate(sides, state.get(Properties.FACING));
        }

        if (state.contains(Properties.HORIZONTAL_FACING))
        {
            Direction direction = state.get(Properties.HORIZONTAL_FACING);
            addSideCandidate(sides, direction);
            addSideCandidate(sides, direction.getOpposite());
        }

        addSideCandidate(sides, fallbackSide);

        for (Direction direction : Direction.values())
        {
            addSideCandidate(sides, direction);
        }

        return sides;
    }

    private static void addSideCandidate(List<Direction> sides, Direction side)
    {
        if (sides.contains(side) == false)
        {
            sides.add(side);
        }
    }

    private static int getPlacementMatchScore(BlockState targetState, @Nullable BlockState resultState)
    {
        if (resultState == null || resultState.getBlock() != targetState.getBlock())
        {
            return 0;
        }

        if (resultState.equals(targetState))
        {
            return 1000 + targetState.getProperties().size();
        }

        int score = 1;

        for (Property<?> property : targetState.getProperties())
        {
            if (IGNORED_PLACEMENT_MATCH_PROPERTY_NAMES.contains(property.getName()))
            {
                continue;
            }

            if (resultState.contains(property))
            {
                if (propertyValuesEqual(targetState, resultState, property))
                {
                    ++score;
                }
                else
                {
                    score -= 2;
                }
            }
        }

        return score;
    }

    private static <T extends Comparable<T>> boolean propertyValuesEqual(BlockState targetState, BlockState resultState, Property<T> property)
    {
        return targetState.get(property).equals(resultState.get(property));
    }

    @Nullable
    private static Direction getPlacementLookDirection(BlockState state)
    {
        if (state.contains(Properties.HORIZONTAL_FACING))
        {
            Direction direction = state.get(Properties.HORIZONTAL_FACING);

            if (state.getBlock() instanceof StairsBlock)
            {
                return direction;
            }

            return direction.getOpposite();
        }

        if (state.contains(Properties.FACING))
        {
            if (state.getBlock() instanceof ObserverBlock)
            {
                return state.get(Properties.FACING);
            }

            return state.get(Properties.FACING).getOpposite();
        }

        if (state.contains(Properties.AXIS))
        {
            return toDirection(PrinterPlacementMath.lookDirectionForAxis(toAxis(state.get(Properties.AXIS))));
        }

        if (state.contains(Properties.BLOCK_HALF))
        {
            return state.get(Properties.BLOCK_HALF) == BlockHalf.TOP ? Direction.DOWN : Direction.UP;
        }

        return null;
    }

    private static Axis toAxis(Direction.Axis axis)
    {
        return switch (axis)
        {
            case X -> Axis.X;
            case Y -> Axis.Y;
            case Z -> Axis.Z;
        };
    }

    @Nullable
    private static Facing toFacing(@Nullable Direction direction)
    {
        if (direction == null)
        {
            return null;
        }

        return switch (direction)
        {
            case DOWN -> Facing.DOWN;
            case UP -> Facing.UP;
            case NORTH -> Facing.NORTH;
            case SOUTH -> Facing.SOUTH;
            case WEST -> Facing.WEST;
            case EAST -> Facing.EAST;
        };
    }

    @Nullable
    private static Direction toDirection(@Nullable Facing facing)
    {
        if (facing == null)
        {
            return null;
        }

        return switch (facing)
        {
            case DOWN -> Direction.DOWN;
            case UP -> Direction.UP;
            case NORTH -> Direction.NORTH;
            case SOUTH -> Direction.SOUTH;
            case WEST -> Direction.WEST;
            case EAST -> Direction.EAST;
        };
    }

    static final class PlacementPlan
    {
        final BlockHitResult hitResult;
        final Vec3d physicalHitPos;
        @Nullable final LookAngles rotation;
        final boolean sneak;

        PlacementPlan(BlockHitResult hitResult, Vec3d physicalHitPos, @Nullable LookAngles rotation, boolean sneak)
        {
            this.hitResult = hitResult;
            this.physicalHitPos = physicalHitPos;
            this.rotation = rotation;
            this.sneak = sneak;
        }
    }

    private static final class HitResultCandidate
    {
        final BlockHitResult hitResult;
        final Vec3d physicalHitPos;
        final boolean sneak;

        HitResultCandidate(BlockHitResult hitResult, Vec3d physicalHitPos, boolean sneak)
        {
            this.hitResult = hitResult;
            this.physicalHitPos = physicalHitPos;
            this.sneak = sneak;
        }
    }

    static final class PlacementTarget
    {
        final BlockPos pos;
        final BlockState state;

        PlacementTarget(BlockPos pos, BlockState state)
        {
            this.pos = pos;
            this.state = state;
        }
    }
}
