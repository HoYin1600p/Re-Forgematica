package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.config.Hotkeys;
import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.materials.MaterialCache;
import fi.dy.masa.litematica.util.PrinterPlacementMath.LookAngles;
import fi.dy.masa.litematica.util.PrinterPlacementPlanner.PlacementPlan;
import fi.dy.masa.litematica.util.PrinterPlacementPlanner.PlacementTarget;
import fi.dy.masa.litematica.util.PrinterSpoofState.RestoreAngles;
import fi.dy.masa.litematica.util.PrinterSpoofState.Route;
import fi.dy.masa.litematica.util.PrinterSpoofState.StepResult;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import fi.dy.masa.malilib.hotkeys.IKeybind;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.enums.SlabType;
import net.minecraft.client.MinecraftClient;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.network.packet.c2s.play.ClientCommandC2SPacket;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class SchematicPrinter
{
    private static final PrinterPositionCache POSITION_CACHE = new PrinterPositionCache();
    private static final PrinterSpoofState SPOOF_STATE = new PrinterSpoofState();
    private static int ticksUntilNextPlacement;
    private static long printerTickCounter;
    private static long lastServerJoinGeneration = Long.MIN_VALUE;
    @Nullable private static PendingSpoof pendingSpoof;

    private enum AttemptOutcome
    {
        SKIPPED,
        NEEDS_BACKPACK_PULL,
        CONSUMED_TICK_BUDGET
    }

    public static boolean hasPendingSpoof()
    {
        return pendingSpoof != null || SPOOF_STATE.isWaiting();
    }

    public static void resetSessionState()
    {
        long currentGeneration = NetworkServerStorageScope.getServerJoinGeneration();

        if (SPOOF_STATE.consumeRestoreNeeded(currentGeneration))
        {
            MinecraftClient mc = MinecraftClient.getInstance();
            restoreCurrentLookPacket(mc);
        }

        SPOOF_STATE.clear();
        pendingSpoof = null;
        POSITION_CACHE.reset();
        ticksUntilNextPlacement = 0;
        printerTickCounter = 0L;
        lastServerJoinGeneration = currentGeneration;
    }

    public static void tick(MinecraftClient mc)
    {
        long currentGeneration = NetworkServerStorageScope.getServerJoinGeneration();

        if (currentGeneration != lastServerJoinGeneration)
        {
            SPOOF_STATE.clear();
            pendingSpoof = null;
            resetSessionState();
        }

        if (mc == null || mc.player == null || mc.world == null ||
            mc.interactionManager == null || mc.player.networkHandler == null)
        {
            clearPendingSpoof(mc, currentGeneration);
            ticksUntilNextPlacement = 0;
            return;
        }

        if (isActive() == false || mc.player.isSpectator())
        {
            clearPendingSpoof(mc, currentGeneration);
            ticksUntilNextPlacement = 0;
            return;
        }

        if (mc.currentScreen != null || SophisticatedBackpacksCompat.hasPendingTransfer())
        {
            clearPendingSpoof(mc, currentGeneration);
            return;
        }

        ++printerTickCounter;

        if (pendingSpoof != null || SPOOF_STATE.isWaiting())
        {
            tickPendingSpoof(mc, currentGeneration);
            return;
        }

        if (ticksUntilNextPlacement > 0)
        {
            --ticksUntilNextPlacement;
            return;
        }

        if (WorldUtils.easyPlaceIsTooFast())
        {
            return;
        }

        if (tryPlaceOne(mc, currentGeneration))
        {
            if (pendingSpoof == null)
            {
                ticksUntilNextPlacement = Math.max(1, Configs.Generic.PRINTER_INTERVAL.getIntegerValue());
            }
        }
        else
        {
            ticksUntilNextPlacement = 1;
        }
    }

    private static void clearPendingSpoof(@Nullable MinecraftClient mc, long currentGeneration)
    {
        pendingSpoof = null;

        if (SPOOF_STATE.consumeRestoreNeeded(currentGeneration))
        {
            restoreCurrentLookPacket(mc);
        }
    }

    private static void restoreCurrentLookPacket(@Nullable MinecraftClient mc)
    {
        if (mc != null && mc.player != null && mc.player.networkHandler != null)
        {
            RestoreAngles current = PrinterSpoofState.computeRestoreAngles(mc.player.getYaw(), mc.player.getPitch());
            sendRotation(mc, current.yaw(), current.pitch());
        }
    }

    private static void tickPendingSpoof(MinecraftClient mc, long currentGeneration)
    {
        PendingSpoof spoof = pendingSpoof;

        if (spoof == null)
        {
            clearPendingSpoof(mc, currentGeneration);
            return;
        }

        boolean cooldownBlocked = WorldUtils.easyPlaceIsTooFast();
        Hand hand = resolveValidPendingSpoofHand(mc, spoof);
        boolean targetValid = hand != null;
        StepResult step = SPOOF_STATE.tickWaiting(
                mc.player.getYaw(),
                mc.player.getPitch(),
                currentGeneration,
                mc.player.hasVehicle(),
                targetValid,
                cooldownBlocked
        );

        if (step == StepResult.WAIT_MORE)
        {
            if (SPOOF_STATE.shouldResendSpoof())
            {
                sendRotation(mc, SPOOF_STATE.getTargetYaw(), SPOOF_STATE.getTargetPitch());
            }

            return;
        }

        pendingSpoof = null;
        int interval = Math.max(1, Configs.Generic.PRINTER_INTERVAL.getIntegerValue());

        if (step != StepResult.READY || hand == null)
        {
            if (SPOOF_STATE.consumeRestoreNeeded(currentGeneration))
            {
                restoreCurrentLookPacket(mc);
            }

            POSITION_CACHE.recordFailure(spoof.targetPos.getX(), spoof.targetPos.getY(), spoof.targetPos.getZ(), printerTickCounter, interval);
            ticksUntilNextPlacement = 1;
            return;
        }

        ActionResult result = finishSpoofedPlacement(mc, hand, spoof, currentGeneration);
        boolean accepted = result != null && result.isAccepted();

        if (accepted)
        {
            POSITION_CACHE.recordPlaced(spoof.targetPos.getX(), spoof.targetPos.getY(), spoof.targetPos.getZ(), printerTickCounter, interval);
        }
        else
        {
            POSITION_CACHE.recordFailure(spoof.targetPos.getX(), spoof.targetPos.getY(), spoof.targetPos.getZ(), printerTickCounter, interval);
        }

        ticksUntilNextPlacement = interval;
    }

    @Nullable
    private static Hand resolveValidPendingSpoofHand(MinecraftClient mc, PendingSpoof spoof)
    {
        WorldSchematic currentSchematicWorld = SchematicWorldHandler.getSchematicWorld();

        if (currentSchematicWorld == null || currentSchematicWorld != spoof.schematicWorld)
        {
            return null;
        }

        if (currentSchematicWorld.getBlockState(spoof.targetPos) != spoof.stateSchematic)
        {
            return null;
        }

        if (DataManager.getRenderLayerRange().isPositionWithinRange(spoof.targetPos) == false)
        {
            return null;
        }

        BlockState stateClient = mc.world.getBlockState(spoof.targetPos);

        if (spoof.stateSchematic == stateClient)
        {
            return null;
        }

        double maxReach = Configs.Generic.PRINTER_RANGE.getDoubleValue();
        Vec3d eyePos = mc.player.getEyePos();
        Vec3d physicalPoint = spoof.plan.physicalHitPos;

        if (PrinterPlacementMath.isWithinReach(
                eyePos.x, eyePos.y, eyePos.z,
                physicalPoint.x, physicalPoint.y, physicalPoint.z,
                maxReach) == false)
        {
            return null;
        }

        Hand hand = InventoryUtils.getPrinterUsedHandForItem(mc.player, spoof.stack);

        if (hand == null)
        {
            return null;
        }

        ItemPlacementContext ctx = new ItemPlacementContext(new ItemUsageContext(mc.player, hand, spoof.plan.hitResult));

        if (ctx.getBlockPos().equals(spoof.targetPos) == false)
        {
            return null;
        }

        if (spoof.plan.sneak && mc.player.hasVehicle())
        {
            return null;
        }

        boolean feasible = spoof.stateSchematic.canPlaceAt(mc.world, spoof.targetPos) &&
                           PrinterPlacementPlanner.canReplaceTarget(mc, hand, spoof.targetPos) &&
                           PrinterPlacementPlanner.hasMultiBlockClearance(mc, hand, spoof.targetPos, spoof.stateSchematic) &&
                           mc.world.canPlace(spoof.stateSchematic, spoof.targetPos, ShapeContext.of(mc.player));
        return feasible ? hand : null;
    }

    private static ActionResult finishSpoofedPlacement(MinecraftClient mc, Hand hand, PendingSpoof spoof, long currentGeneration)
    {
        RestoreAngles currentLook = PrinterSpoofState.computeRestoreAngles(mc.player.getYaw(), mc.player.getPitch());
        boolean allowSneak = spoof.plan.sneak && mc.player.hasVehicle() == false;
        boolean appliedSneak = false;
        LookAngles targetRotation = spoof.plan.rotation;
        ActionResult result = ActionResult.FAIL;

        try
        {
            if (targetRotation != null)
            {
                mc.player.setYaw(targetRotation.yaw());
                mc.player.setPitch(targetRotation.pitch());
                sendRotation(mc, targetRotation.yaw(), targetRotation.pitch());
            }

            appliedSneak = applySneakState(mc, allowSneak);
            result = WorldUtils.interactBlockWithOptionalQuarkRotationLock(mc, hand, spoof.plan.hitResult, spoof.stateSchematic, spoof.protocol);
        }
        finally
        {
            restoreSneakState(mc, appliedSneak);
            mc.player.setYaw(currentLook.yaw());
            mc.player.setPitch(currentLook.pitch());

            if (SPOOF_STATE.consumeRestoreNeeded(currentGeneration))
            {
                sendRotation(mc, currentLook.yaw(), currentLook.pitch());
            }
        }

        return result;
    }

    private static boolean isActive()
    {
        if (Configs.Generic.PRINTER_MODE.getBooleanValue())
        {
            return true;
        }

        IKeybind activationKeybind = Hotkeys.PRINTER_ACTIVATION.getKeybind();
        return activationKeybind.getKeys().isEmpty() == false && activationKeybind.isKeybindHeld();
    }

    private static boolean tryPlaceOne(MinecraftClient mc, long currentGeneration)
    {
        WorldSchematic schematicWorld = SchematicWorldHandler.getSchematicWorld();

        if (schematicWorld == null)
        {
            return false;
        }

        POSITION_CACHE.pruneExpired(printerTickCounter);
        List<BlockPos> candidates = PrinterPlacementPlanner.getReachablePositions(mc, POSITION_CACHE, printerTickCounter);

        if (candidates.isEmpty())
        {
            return false;
        }

        List<BackpackCandidate> backpackCandidates = new ArrayList<>();

        // Pass 1: inventory-ready blocks only (zero backpack opens).
        for (BlockPos pos : candidates)
        {
            AttemptResult result = tryPlaceAt(mc, schematicWorld, pos, false, currentGeneration);

            if (result.outcome == AttemptOutcome.CONSUMED_TICK_BUDGET)
            {
                return true;
            }

            if (result.outcome == AttemptOutcome.NEEDS_BACKPACK_PULL && result.stack != null)
            {
                backpackCandidates.add(new BackpackCandidate(pos, result.stack));
            }
        }

        // Pass 2: fair rotating cursor across candidates requiring backpack pulls,
        // deduplicated by (Item, NbtCompound) per scan.
        int backpackCount = backpackCandidates.size();

        if (backpackCount == 0)
        {
            return false;
        }

        Set<ItemStackKey> attemptedItems = new HashSet<>();
        int start = POSITION_CACHE.getBackpackScanCursor(backpackCount);

        for (int offset = 0; offset < backpackCount; ++offset)
        {
            BackpackCandidate candidate = backpackCandidates.get((start + offset) % backpackCount);
            NbtCompound nbt = candidate.stack.hasNbt() && candidate.stack.getNbt() != null
                    ? candidate.stack.getNbt().copy()
                    : null;
            ItemStackKey key = new ItemStackKey(candidate.stack.getItem(), nbt);

            if (attemptedItems.add(key) == false)
            {
                continue;
            }

            AttemptResult result = tryPlaceAt(mc, schematicWorld, candidate.pos, true, currentGeneration);

            if (result.outcome == AttemptOutcome.CONSUMED_TICK_BUDGET)
            {
                POSITION_CACHE.advanceBackpackScanCursor(offset + 1, backpackCount);
                return true;
            }
        }

        POSITION_CACHE.advanceBackpackScanCursor(1, backpackCount);
        return false;
    }

    private static AttemptResult tryPlaceAt(MinecraftClient mc, WorldSchematic schematicWorld, BlockPos pos,
                                            boolean allowBackpackPull, long currentGeneration)
    {
        PlacementTarget target = PrinterPlacementPlanner.resolvePlacementTarget(schematicWorld, pos);

        if (target == null)
        {
            return AttemptResult.SKIPPED;
        }

        BlockState stateSchematic = target.state;
        BlockState stateClient = mc.world.getBlockState(target.pos);

        if (stateSchematic.isAir() || stateSchematic == stateClient)
        {
            return AttemptResult.SKIPPED;
        }

        ItemStack stack = MaterialCache.getInstance().getRequiredBuildItemForState(stateSchematic, schematicWorld, target.pos);

        if (stack.isEmpty())
        {
            return AttemptResult.SKIPPED;
        }

        boolean placeSecondSlab = PrinterPlacementPlanner.canPlaceSecondSlab(stateSchematic, stateClient);

        if (stateSchematic.canPlaceAt(mc.world, target.pos) == false && placeSecondSlab == false)
        {
            return AttemptResult.SKIPPED;
        }

        if (PrinterPlacementPlanner.canReplaceTarget(mc, Hand.MAIN_HAND, target.pos) == false && placeSecondSlab == false)
        {
            return AttemptResult.SKIPPED;
        }

        if (placeSecondSlab == false && PrinterPlacementPlanner.hasMultiBlockClearance(mc, Hand.MAIN_HAND, target.pos, stateSchematic) == false)
        {
            return AttemptResult.SKIPPED;
        }

        if (placeSecondSlab == false && mc.world.canPlace(stateSchematic, target.pos, ShapeContext.of(mc.player)) == false)
        {
            return AttemptResult.SKIPPED;
        }

        int interval = Math.max(1, Configs.Generic.PRINTER_INTERVAL.getIntegerValue());
        PrinterItemRequestResult itemResult = InventoryUtils.trySelectItemForPrinter(stack, mc, allowBackpackPull);

        if (itemResult == PrinterItemRequestResult.PENDING_TRANSFER ||
            itemResult == PrinterItemRequestResult.REQUESTED_PICK)
        {
            POSITION_CACHE.recordAttempt(target.pos.getX(), target.pos.getY(), target.pos.getZ(), printerTickCounter, interval);
            return AttemptResult.CONSUMED_TICK_BUDGET;
        }

        if (itemResult == PrinterItemRequestResult.MISSING_OR_COOLDOWN && allowBackpackPull == false)
        {
            return AttemptResult.needsBackpackPull(stack);
        }

        if (itemResult != PrinterItemRequestResult.AVAILABLE_IN_HAND)
        {
            POSITION_CACHE.recordFailure(target.pos.getX(), target.pos.getY(), target.pos.getZ(), printerTickCounter, interval);
            return AttemptResult.SKIPPED;
        }

        Hand hand = InventoryUtils.getPrinterUsedHandForItem(mc.player, stack);

        if (hand == null)
        {
            POSITION_CACHE.recordFailure(target.pos.getX(), target.pos.getY(), target.pos.getZ(), printerTickCounter, interval);
            return AttemptResult.SKIPPED;
        }

        EasyPlaceProtocol protocol = PlacementHandler.getEffectiveProtocolVersion();
        Direction side = WorldUtils.applyPlacementFacing(stateSchematic, Direction.UP, stateClient);
        Vec3d hitPos = PrinterPlacementPlanner.getHitPos(target.pos, stateSchematic, protocol);
        PlacementPlan placementPlan = PrinterPlacementPlanner.createPlacementPlan(
                mc, stateSchematic, stack, hand, target.pos, hitPos, side, placeSecondSlab);

        if (placementPlan == null)
        {
            POSITION_CACHE.recordFailure(target.pos.getX(), target.pos.getY(), target.pos.getZ(), printerTickCounter, interval);
            return AttemptResult.SKIPPED;
        }

        if (placementPlan.sneak && mc.player.hasVehicle())
        {
            POSITION_CACHE.recordFailure(target.pos.getX(), target.pos.getY(), target.pos.getZ(), printerTickCounter, interval);
            return AttemptResult.SKIPPED;
        }

        boolean needsRotationSpoof = placementPlan.rotation != null;
        boolean usesProtocolFacing = (protocol == EasyPlaceProtocol.V3 || protocol == EasyPlaceProtocol.V2);
        boolean readsLookDirection = PrinterPlacementPlanner.readsPlayerLookDirection(stateSchematic);
        boolean inVehicle = mc.player.hasVehicle();

        if (PrinterSpoofState.shouldDeferWhileRiding(needsRotationSpoof, usesProtocolFacing, readsLookDirection, inVehicle))
        {
            POSITION_CACHE.recordFailure(target.pos.getX(), target.pos.getY(), target.pos.getZ(), printerTickCounter, interval);
            return AttemptResult.SKIPPED;
        }

        Route route = PrinterSpoofState.chooseRoute(needsRotationSpoof, usesProtocolFacing, readsLookDirection, inVehicle);

        if (route == Route.DEFERRED_HEAD_YAW)
        {
            float cameraYaw = mc.player.getYaw();
            float cameraPitch = mc.player.getPitch();
            sendRotation(mc, placementPlan.rotation.yaw(), placementPlan.rotation.pitch());
            SPOOF_STATE.beginDeferred(
                    placementPlan.rotation.yaw(),
                    placementPlan.rotation.pitch(),
                    cameraYaw,
                    cameraPitch,
                    currentGeneration
            );
            pendingSpoof = new PendingSpoof(
                    schematicWorld,
                    target.pos.toImmutable(),
                    stateSchematic,
                    stack.copy(),
                    placementPlan,
                    protocol
            );
            return AttemptResult.CONSUMED_TICK_BUDGET;
        }

        ActionResult result = interactWithPlacementPlan(mc, hand, placementPlan, stateSchematic, protocol);
        boolean accepted = result != null && result.isAccepted();

        if (accepted)
        {
            if (placeSecondSlab)
            {
                tryPlaceSecondSlab(mc, hand, target.pos, stateSchematic, hitPos, protocol);
            }

            POSITION_CACHE.recordPlaced(target.pos.getX(), target.pos.getY(), target.pos.getZ(), printerTickCounter, interval);
        }
        else
        {
            POSITION_CACHE.recordFailure(target.pos.getX(), target.pos.getY(), target.pos.getZ(), printerTickCounter, interval);
        }

        // Rejected interactions still sent a packet and must consume the placement interval budget.
        return PrinterSpoofState.shouldConsumeInterval(true, accepted)
                ? AttemptResult.CONSUMED_TICK_BUDGET
                : AttemptResult.SKIPPED;
    }

    private static void tryPlaceSecondSlab(MinecraftClient mc, Hand hand, BlockPos targetPos,
                                           BlockState stateSchematic, Vec3d hitPos, EasyPlaceProtocol protocol)
    {
        BlockState updatedClientState = mc.world.getBlockState(targetPos);

        if (updatedClientState.getBlock() instanceof SlabBlock &&
            updatedClientState.get(SlabBlock.TYPE) != SlabType.DOUBLE)
        {
            Direction secondSide = WorldUtils.applyPlacementFacing(stateSchematic, Direction.UP, updatedClientState);
            BlockHitResult secondHitResult = new BlockHitResult(hitPos, secondSide, targetPos, false);
            WorldUtils.interactBlockWithOptionalQuarkRotationLock(mc, hand, secondHitResult, stateSchematic, protocol);
        }
    }

    private static void sendRotation(MinecraftClient mc, float yaw, float pitch)
    {
        if (mc.player != null && mc.player.networkHandler != null)
        {
            mc.player.networkHandler.sendPacket(new PlayerMoveC2SPacket.Full(
                    mc.player.getX(),
                    mc.player.getY(),
                    mc.player.getZ(),
                    yaw,
                    pitch,
                    mc.player.isOnGround()
            ));
        }
    }

    private static ActionResult interactWithPlacementPlan(MinecraftClient mc, Hand hand, PlacementPlan placementPlan,
                                                          BlockState stateSchematic, EasyPlaceProtocol protocol)
    {
        boolean allowSneak = placementPlan.sneak && mc.player.hasVehicle() == false;

        if (placementPlan.rotation == null)
        {
            boolean appliedSneak = applySneakState(mc, allowSneak);

            try
            {
                return WorldUtils.interactBlockWithOptionalQuarkRotationLock(mc, hand, placementPlan.hitResult, stateSchematic, protocol);
            }
            finally
            {
                restoreSneakState(mc, appliedSneak);
            }
        }

        RestoreAngles currentLook = PrinterSpoofState.computeRestoreAngles(mc.player.getYaw(), mc.player.getPitch());
        boolean appliedSneak = false;
        boolean sentSpoofedRotation = false;
        LookAngles targetRotation = placementPlan.rotation;

        try
        {
            mc.player.setYaw(targetRotation.yaw());
            mc.player.setPitch(targetRotation.pitch());
            appliedSneak = applySneakState(mc, allowSneak);
            sendRotation(mc, targetRotation.yaw(), targetRotation.pitch());
            sentSpoofedRotation = true;
            return WorldUtils.interactBlockWithOptionalQuarkRotationLock(mc, hand, placementPlan.hitResult, stateSchematic, protocol);
        }
        finally
        {
            restoreSneakState(mc, appliedSneak);
            mc.player.setYaw(currentLook.yaw());
            mc.player.setPitch(currentLook.pitch());

            if (sentSpoofedRotation)
            {
                sendRotation(mc, currentLook.yaw(), currentLook.pitch());
            }
        }
    }

    private static boolean applySneakState(MinecraftClient mc, boolean sneak)
    {
        if (sneak && mc.player.hasVehicle() == false && mc.player.isSneaking() == false && mc.player.networkHandler != null)
        {
            mc.player.setSneaking(true);
            mc.player.networkHandler.sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.PRESS_SHIFT_KEY));
            return true;
        }

        return false;
    }

    private static void restoreSneakState(MinecraftClient mc, boolean appliedSneak)
    {
        if (appliedSneak && mc.player != null && (mc.player.input == null || mc.player.input.sneaking == false))
        {
            mc.player.setSneaking(false);

            if (mc.player.networkHandler != null)
            {
                mc.player.networkHandler.sendPacket(new ClientCommandC2SPacket(mc.player, ClientCommandC2SPacket.Mode.RELEASE_SHIFT_KEY));
            }
        }
    }

    private static final class AttemptResult
    {
        static final AttemptResult SKIPPED = new AttemptResult(AttemptOutcome.SKIPPED, null);
        static final AttemptResult CONSUMED_TICK_BUDGET = new AttemptResult(AttemptOutcome.CONSUMED_TICK_BUDGET, null);

        final AttemptOutcome outcome;
        @Nullable final ItemStack stack;

        private AttemptResult(AttemptOutcome outcome, @Nullable ItemStack stack)
        {
            this.outcome = outcome;
            this.stack = stack;
        }

        static AttemptResult needsBackpackPull(ItemStack stack)
        {
            return new AttemptResult(AttemptOutcome.NEEDS_BACKPACK_PULL, stack);
        }
    }

    private record BackpackCandidate(BlockPos pos, ItemStack stack)
    {
    }

    private record ItemStackKey(Item item, @Nullable NbtCompound nbt)
    {
    }

    private static final class PendingSpoof
    {
        final WorldSchematic schematicWorld;
        final BlockPos targetPos;
        final BlockState stateSchematic;
        final ItemStack stack;
        final PlacementPlan plan;
        final EasyPlaceProtocol protocol;

        PendingSpoof(WorldSchematic schematicWorld, BlockPos targetPos, BlockState stateSchematic,
                     ItemStack stack, PlacementPlan plan, EasyPlaceProtocol protocol)
        {
            this.schematicWorld = schematicWorld;
            this.targetPos = targetPos;
            this.stateSchematic = stateSchematic;
            this.stack = stack;
            this.plan = plan;
            this.protocol = protocol;
        }
    }
}
