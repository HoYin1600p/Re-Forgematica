package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.config.Configs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.screen.slot.SlotActionType;
import net.minecraft.util.Identifier;
import net.minecraft.util.registry.Registry;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.items.CapabilityItemHandler;
import net.minecraftforge.items.IItemHandler;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

public class SophisticatedBackpacksCompat
{
    private static final String MOD_ID = "sophisticatedbackpacks";
    private static final String BACKPACK_CONTAINER_CLASS = "net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContainer";
    private static final String MAIN_INVENTORY_HANDLER = "main";
    private static final String CONTENTS_UUID_TAG = "contentsUuid";
    private static final long CONTENTS_REQUEST_INTERVAL_MS = 5_000L;
    private static final long CONTENT_QUEUE_COOLDOWN_MS = 250L;
    private static final int MAX_CONTENT_REQUEST_CACHE_SIZE = 256;
    private static final int TRANSFER_TIMEOUT_TICKS = 240;
    private static final int CONTAINER_SYNC_WAIT_TICKS = 60;
    private static final int TRANSFER_RETRY_COOLDOWN_TICKS = 5;

    private static final BackpackTransferState TRANSFER_STATE = new BackpackTransferState();
    private static final LinkedHashMap<UUID, Long> LAST_CONTENT_REQUESTS = new LinkedHashMap<>();
    private static final Deque<UUID> PENDING_CONTENT_QUEUE = new ArrayDeque<>();
    private static final Set<UUID> PENDING_CONTENT_SET = new HashSet<>();

    @Nullable private static Object packetHandler;
    @Nullable private static Method sendToServerMethod;
    @Nullable private static Constructor<?> blockPickMessageConstructor;
    @Nullable private static Constructor<?> backpackOpenMessageConstructor;
    @Nullable private static Constructor<?> requestContentsMessageConstructor;
    @Nullable private static Method containerGetContextMethod;
    @Nullable private static Method containerGetStorageWrapperMethod;
    @Nullable private static Method containerGetContentsUuidMethod;
    private static boolean initialized;
    private static boolean initializationFailed;
    private static boolean warnedUnverifiableContainer;
    private static boolean hasContentQueueSendTimestamp;
    private static long lastContentQueueSendMs;
    private static boolean hasSnapshotTickGuard;
    private static long lastSnapshotWorldTime;
    @Nullable private static WeakReference<Object> lastSnapshotPlayerRef;
    @Nullable private static WeakReference<Object> lastSnapshotWorldRef;
    @Nullable private static PendingTransfer pendingTransfer;

    private enum BackpackVerification
    {
        MATCH,
        MISMATCH,
        UNVERIFIABLE
    }

    public static void resetSessionState()
    {
        TRANSFER_STATE.reset();
        pendingTransfer = null;
        LAST_CONTENT_REQUESTS.clear();
        PENDING_CONTENT_QUEUE.clear();
        PENDING_CONTENT_SET.clear();
        hasContentQueueSendTimestamp = false;
        lastContentQueueSendMs = 0L;
        hasSnapshotTickGuard = false;
        lastSnapshotWorldTime = 0L;
        lastSnapshotPlayerRef = null;
        lastSnapshotWorldRef = null;
        warnedUnverifiableContainer = false;
    }

    public static boolean requestItemPull(@Nullable ItemStack stack, @Nullable MinecraftClient mc)
    {
        return requestItemPull(
                stack,
                mc,
                Configs.Generic.SOPHISTICATED_BACKPACKS_AVOID_SWAPPING_TOOLS.getBooleanValue(),
                false);
    }

    static boolean requestItemPull(@Nullable ItemStack stack, @Nullable MinecraftClient mc, boolean protectTools)
    {
        return requestItemPull(stack, mc, protectTools, false);
    }

    static boolean tryPullOrBlockPick(@Nullable ItemStack stack, @Nullable MinecraftClient mc)
    {
        return requestItemPull(
                stack,
                mc,
                Configs.Generic.SOPHISTICATED_BACKPACKS_AVOID_SWAPPING_TOOLS.getBooleanValue(),
                true);
    }

    private static boolean requestItemPull(
            @Nullable ItemStack stack,
            @Nullable MinecraftClient mc,
            boolean protectTools,
            boolean allowBlockPickFallback)
    {
        if (mc == null || mc.player == null || mc.world == null)
        {
            return false;
        }

        if (pendingTransfer != null)
        {
            if (isTransferJoinGenerationValid(pendingTransfer) == false ||
                TRANSFER_STATE.isJoinGenerationMismatch(NetworkServerStorageScope.getServerJoinGeneration()))
            {
                resetSessionState();
            }
            else if (TRANSFER_STATE.isActive() || pendingTransfer.waitingForClose)
            {
                return true;
            }
            else
            {
                pendingTransfer = null;
            }
        }

        if (TRANSFER_STATE.isManualRecoveryRequired())
        {
            return false;
        }

        if (stack == null || stack.isEmpty() || mc.currentScreen != null || init() == false || backpackOpenMessageConstructor == null)
        {
            return false;
        }

        PlayerInventory inventory = mc.player.getInventory();
        updateInventorySnapshot(mc, inventory);

        long now = nowMs();
        String itemKey = getItemKey(stack);

        if (TRANSFER_STATE.isItemMissing(itemKey, now) || TRANSFER_STATE.canSendRequest(now) == false)
        {
            return false;
        }

        int targetHotbarSlot = InventoryUtils.selectSafeHotbarSlot(inventory, protectTools);

        if (PlayerInventory.isValidHotbarIndex(targetHotbarSlot) == false)
        {
            return false;
        }

        List<CandidateBackpack> backpackCandidates = findCandidateBackpacks(inventory, stack, now);

        if (backpackCandidates.isEmpty())
        {
            if (allowBlockPickFallback)
            {
                if (tryRequestBlockPick(stack))
                {
                    return true;
                }
            }

            TRANSFER_STATE.markItemMissing(itemKey, now);
            return false;
        }

        long joinGeneration = NetworkServerStorageScope.getServerJoinGeneration();

        if (TRANSFER_STATE.beginOpenRequest(itemKey, targetHotbarSlot, joinGeneration, now) == false)
        {
            return false;
        }

        pendingTransfer = new PendingTransfer(stack.copy(), itemKey, targetHotbarSlot, backpackCandidates, joinGeneration, protectTools);
        inventory.selectedSlot = targetHotbarSlot;

        if (openNextBackpack(mc) == false)
        {
            pendingTransfer = null;
            return false;
        }

        WorldUtils.setEasyPlaceLastPickBlockTime();
        return true;
    }

    public static boolean tryRequestBlockPick(@Nullable ItemStack stack)
    {
        if (stack == null || stack.isEmpty() || init() == false || blockPickMessageConstructor == null)
        {
            return false;
        }

        if (TRANSFER_STATE.isManualRecoveryRequired())
        {
            return false;
        }

        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc != null && mc.player != null && mc.player.getInventory() != null)
        {
            updateInventorySnapshot(mc, mc.player.getInventory());
        }

        long now = nowMs();
        String itemKey = getItemKey(stack);

        if (TRANSFER_STATE.isItemMissing(itemKey, now))
        {
            return false;
        }

        if (TRANSFER_STATE.tryConsumeRequestBudget(now) == false)
        {
            return false;
        }

        try
        {
            Object message = blockPickMessageConstructor.newInstance(stack.copy());
            sendToServerMethod.invoke(packetHandler, message);
            WorldUtils.setEasyPlaceLastPickBlockTime();
            return true;
        }
        catch (Exception e)
        {
            Litematica.logger.warn("Failed to send Sophisticated Backpacks block pick request", e);
            return false;
        }
    }

    public static boolean hasPendingTransfer()
    {
        return pendingTransfer != null &&
               isTransferJoinGenerationValid(pendingTransfer) &&
               (TRANSFER_STATE.isActive() || pendingTransfer.waitingForClose);
    }

    public static void tick(@Nullable MinecraftClient mc)
    {
        if (mc == null || mc.player == null || mc.world == null)
        {
            if (pendingTransfer != null || TRANSFER_STATE.isActive() || TRANSFER_STATE.isManualRecoveryRequired())
            {
                resetSessionState();
            }
            return;
        }

        updateInventorySnapshot(mc, mc.player.getInventory());

        if (TRANSFER_STATE.isManualRecoveryRequired())
        {
            if (isSafePlayerScreenState(mc))
            {
                TRANSFER_STATE.acknowledgeManualRecovery();
            }
            return;
        }

        if (pendingTransfer == null)
        {
            drainNextQueuedContentRequest(nowMs());
            return;
        }

        if (isTransferJoinGenerationValid(pendingTransfer) == false ||
            TRANSFER_STATE.isJoinGenerationMismatch(NetworkServerStorageScope.getServerJoinGeneration()))
        {
            resetSessionState();
            return;
        }

        PendingTransfer transfer = pendingTransfer;

        if (isPlacementStackMatch(mc.player.getInventory().getStack(transfer.targetHotbarSlot), transfer.stack))
        {
            closeBackpackScreenSafely(mc, BackpackTransferState.Phase.COMPLETED);
            pendingTransfer = null;
            return;
        }

        if (--transfer.timeoutTicks <= 0)
        {
            TRANSFER_STATE.markItemMissing(transfer.itemKey, nowMs());
            closeBackpackScreenSafely(mc, BackpackTransferState.Phase.ABORTED_SAFE);
            pendingTransfer = null;
            return;
        }

        ScreenHandler handler = mc.player.currentScreenHandler;

        if (transfer.waitingForClose || TRANSFER_STATE.getPhase() == BackpackTransferState.Phase.WAITING_FOR_NEXT)
        {
            handleWaitingForNextBackpack(mc, transfer);
            return;
        }

        if (handler == null || handler == mc.player.playerScreenHandler || isBackpackContainer(handler) == false)
        {
            return;
        }

        if (verifyAndBindOpenBackpack(handler, mc.player.getInventory(), transfer.currentCandidate) == false)
        {
            pendingTransfer = null;
            return;
        }

        if (transfer.transferRetryCooldownTicks > 0)
        {
            --transfer.transferRetryCooldownTicks;
            return;
        }

        Slot sourceSlot = findMatchingBackpackSlot(handler, mc.player.getInventory(), transfer.stack);
        Slot targetSlot = findPlayerInventorySlot(handler, mc.player.getInventory(), transfer.targetHotbarSlot);

        if (sourceSlot != null && targetSlot != null)
        {
            attemptMoveFromBackpackSlot(mc, handler, transfer, sourceSlot, targetSlot);
        }
        else if (--transfer.containerSyncWaitTicks <= 0)
        {
            advanceOrAbortMissingItem(mc, transfer);
        }
    }

    private static void handleWaitingForNextBackpack(MinecraftClient mc, PendingTransfer transfer)
    {
        if (isSafePlayerScreenState(mc) == false)
        {
            return;
        }

        if (transfer.nextBackpackIndex >= transfer.candidates.size())
        {
            TRANSFER_STATE.markItemMissing(transfer.itemKey, nowMs());
            closeBackpackScreenSafely(mc, BackpackTransferState.Phase.ABORTED_SAFE);
            pendingTransfer = null;
            return;
        }

        if (TRANSFER_STATE.beginOpenRequest(transfer.itemKey, transfer.targetHotbarSlot, transfer.joinGeneration, nowMs()))
        {
            transfer.waitingForClose = false;
            transfer.timeoutTicks = TRANSFER_TIMEOUT_TICKS;
            transfer.containerSyncWaitTicks = CONTAINER_SYNC_WAIT_TICKS;
            transfer.transferRetryCooldownTicks = 0;

            if (openNextBackpack(mc) == false)
            {
                pendingTransfer = null;
            }
        }
    }

    private static boolean verifyAndBindOpenBackpack(
            ScreenHandler handler,
            PlayerInventory inventory,
            @Nullable CandidateBackpack candidate)
    {
        if (candidate == null)
        {
            Litematica.logger.warn("Aborting backpack transfer with no active candidate");
            TRANSFER_STATE.markFailedManualRecovery();
            return false;
        }

        BackpackVerification verification = verifyOpenBackpackMatches(handler, inventory, candidate);

        if (TRANSFER_STATE.getPhase() == BackpackTransferState.Phase.OPEN_REQUESTED)
        {
            if (verification != BackpackVerification.MATCH)
            {
                if (verification == BackpackVerification.UNVERIFIABLE && warnedUnverifiableContainer == false)
                {
                    warnedUnverifiableContainer = true;
                    Litematica.logger.warn("Refusing to bind unverifiable BackpackContainer (syncId={})", handler.syncId);
                }

                TRANSFER_STATE.markFailedManualRecovery();
                return false;
            }

            TRANSFER_STATE.bindHandler(handler.syncId);
            return true;
        }

        if (TRANSFER_STATE.isOwnedHandler(handler.syncId) == false || verification != BackpackVerification.MATCH)
        {
            Litematica.logger.warn("Refusing to interact with unverified or unowned backpack handler (syncId={})", handler.syncId);
            TRANSFER_STATE.markFailedManualRecovery();
            return false;
        }

        return true;
    }

    private static void attemptMoveFromBackpackSlot(
            MinecraftClient mc,
            ScreenHandler handler,
            PendingTransfer transfer,
            Slot sourceSlot,
            Slot targetSlot)
    {
        if (mc.interactionManager == null)
        {
            return;
        }

        if (handler.getCursorStack().isEmpty() == false)
        {
            Litematica.logger.warn("Refusing backpack move with non-empty cursor stack; manual recovery required");
            TRANSFER_STATE.markFailedManualRecovery();
            pendingTransfer = null;
            return;
        }

        ItemStack destinationStack = mc.player.getInventory().getStack(transfer.targetHotbarSlot);

        if (InventoryUtils.isSlotProtected(destinationStack, transfer.protectTools))
        {
            Litematica.logger.warn("Aborting backpack move because target hotbar slot {} is now protected", transfer.targetHotbarSlot);
            closeBackpackScreenSafely(mc, BackpackTransferState.Phase.ABORTED_SAFE);
            pendingTransfer = null;
            return;
        }

        ItemStack sourceStack = sourceSlot.getStack();

        if (isPlacementStackMatch(sourceStack, transfer.stack) == false)
        {
            return;
        }

        boolean targetOccupied = destinationStack != null && destinationStack.isEmpty() == false;
        boolean needsDisplacementSlot = BackpackTransferState.needsDisplacedSlotForSwap(
                sourceStack.getCount(), sourceStack.getMaxCount(), targetOccupied);
        Slot displacementSlot = needsDisplacementSlot
                ? findFreePlayerInventorySlot(handler, mc.player.getInventory(), targetSlot.id)
                : null;

        if (BackpackTransferState.canPerformBackpackSwap(
                handler.getCursorStack().isEmpty(),
                sourceStack.getCount(),
                sourceStack.getMaxCount(),
                targetOccupied,
                displacementSlot != null ? displacementSlot.id : -1) == false)
        {
            Litematica.logger.warn("Aborting over-stacked backpack swap safely because no free player inventory slot exists");
            TRANSFER_STATE.markItemMissingNoSpace(transfer.itemKey, nowMs());
            closeBackpackScreenSafely(mc, BackpackTransferState.Phase.ABORTED_SAFE);
            pendingTransfer = null;
            return;
        }

        moveStackToHotbar(mc, handler, sourceSlot, targetSlot, displacementSlot);
        TRANSFER_STATE.markMoveSent(handler.syncId);
        transfer.transferRetryCooldownTicks = TRANSFER_RETRY_COOLDOWN_TICKS;
    }

    private static void advanceOrAbortMissingItem(MinecraftClient mc, PendingTransfer transfer)
    {
        if (transfer.nextBackpackIndex >= transfer.candidates.size())
        {
            TRANSFER_STATE.markItemMissing(transfer.itemKey, nowMs());
            closeBackpackScreenSafely(mc, BackpackTransferState.Phase.ABORTED_SAFE);
            pendingTransfer = null;
            return;
        }

        BackpackTransferState.CloseAction action = prepareNextBackpackSafely(mc);

        if (action == BackpackTransferState.CloseAction.REFUSE_MANUAL_RECOVERY)
        {
            pendingTransfer = null;
            return;
        }

        transfer.currentCandidate = null;
        transfer.containerSyncWaitTicks = CONTAINER_SYNC_WAIT_TICKS;
        transfer.timeoutTicks = TRANSFER_TIMEOUT_TICKS;
        transfer.waitingForClose = true;
    }

    public static void requestContentsIfNeeded(@Nullable ItemStack stack)
    {
        if (hasPendingTransfer() || TRANSFER_STATE.isManualRecoveryRequired())
        {
            return;
        }

        if (stack == null || stack.isEmpty() || isSophisticatedBackpack(stack) == false)
        {
            return;
        }

        UUID uuid = getContentsUuid(stack);

        if (uuid == null || init() == false || requestContentsMessageConstructor == null)
        {
            return;
        }

        long now = nowMs();

        if (isContentRequestOnCooldown(uuid, now))
        {
            return;
        }

        enqueueContentRequest(uuid);
        drainNextQueuedContentRequest(now);
    }

    private static boolean isContentRequestOnCooldown(UUID uuid, long now)
    {
        Long lastRequest = LAST_CONTENT_REQUESTS.get(uuid);
        return lastRequest != null && now - lastRequest >= 0L && now - lastRequest < CONTENTS_REQUEST_INTERVAL_MS;
    }

    private static void enqueueContentRequest(UUID uuid)
    {
        if (PENDING_CONTENT_SET.contains(uuid))
        {
            return;
        }

        if (PENDING_CONTENT_QUEUE.size() >= MAX_CONTENT_REQUEST_CACHE_SIZE)
        {
            return;
        }

        PENDING_CONTENT_QUEUE.addLast(uuid);
        PENDING_CONTENT_SET.add(uuid);
    }

    private static void drainNextQueuedContentRequest(long now)
    {
        if (hasPendingTransfer() || TRANSFER_STATE.isManualRecoveryRequired() || PENDING_CONTENT_QUEUE.isEmpty())
        {
            return;
        }

        if (hasContentQueueSendTimestamp)
        {
            long elapsed = now - lastContentQueueSendMs;
            if (elapsed >= 0L && elapsed < CONTENT_QUEUE_COOLDOWN_MS)
            {
                return;
            }
        }

        if (init() == false || requestContentsMessageConstructor == null)
        {
            return;
        }

        while (PENDING_CONTENT_QUEUE.isEmpty() == false)
        {
            UUID uuid = PENDING_CONTENT_QUEUE.pollFirst();
            PENDING_CONTENT_SET.remove(uuid);

            if (isContentRequestOnCooldown(uuid, now))
            {
                continue;
            }

            try
            {
                Object message = requestContentsMessageConstructor.newInstance(uuid);
                sendToServerMethod.invoke(packetHandler, message);
                recordContentRequest(uuid, now);
                hasContentQueueSendTimestamp = true;
                lastContentQueueSendMs = now;
                return;
            }
            catch (Exception e)
            {
                Litematica.logger.warn("Failed to send Sophisticated Backpacks contents request", e);
                return;
            }
        }
    }

    private static void recordContentRequest(UUID uuid, long now)
    {
        pruneExpiredContentRequests(now);
        LAST_CONTENT_REQUESTS.remove(uuid);

        while (LAST_CONTENT_REQUESTS.size() >= MAX_CONTENT_REQUEST_CACHE_SIZE)
        {
            Iterator<UUID> it = LAST_CONTENT_REQUESTS.keySet().iterator();
            if (it.hasNext() == false)
            {
                break;
            }
            it.next();
            it.remove();
        }

        LAST_CONTENT_REQUESTS.put(uuid, now);
    }

    private static void pruneExpiredContentRequests(long now)
    {
        Iterator<Map.Entry<UUID, Long>> it = LAST_CONTENT_REQUESTS.entrySet().iterator();

        while (it.hasNext())
        {
            Map.Entry<UUID, Long> entry = it.next();
            long elapsed = now - entry.getValue();

            if (elapsed < 0L || elapsed >= CONTENTS_REQUEST_INTERVAL_MS)
            {
                it.remove();
            }
        }
    }

    private static void updateInventorySnapshot(@Nullable MinecraftClient mc, PlayerInventory inventory)
    {
        if (mc != null && mc.player != null && mc.world != null)
        {
            long worldTime = mc.world.getTime();
            Object prevPlayer = lastSnapshotPlayerRef != null ? lastSnapshotPlayerRef.get() : null;
            Object prevWorld = lastSnapshotWorldRef != null ? lastSnapshotWorldRef.get() : null;

            if (hasSnapshotTickGuard &&
                lastSnapshotWorldTime == worldTime &&
                prevPlayer == mc.player &&
                prevWorld == mc.world)
            {
                return;
            }

            hasSnapshotTickGuard = true;
            lastSnapshotWorldTime = worldTime;
            lastSnapshotPlayerRef = new WeakReference<>(mc.player);
            lastSnapshotWorldRef = new WeakReference<>(mc.world);
        }

        Map<Integer, Integer> itemCounts = new HashMap<>();
        Set<UUID> backpackUuids = new HashSet<>();
        int emptyMainSlotCount = 0;
        final int size = inventory.main.size();

        for (int slot = 0; slot < size; ++slot)
        {
            ItemStack stack = inventory.main.get(slot);
            if (stack == null || stack.isEmpty())
            {
                ++emptyMainSlotCount;
                continue;
            }

            int rawId = Item.getRawId(stack.getItem());
            itemCounts.merge(rawId, stack.getCount(), Integer::sum);

            if (isSophisticatedBackpack(stack))
            {
                UUID uuid = getContentsUuid(stack);
                if (uuid != null)
                {
                    backpackUuids.add(uuid);
                }
            }
        }

        TRANSFER_STATE.updateInventorySnapshot(itemCounts, backpackUuids, emptyMainSlotCount);
    }

    @Nullable
    private static UUID getContentsUuid(ItemStack stack)
    {
        NbtCompound tag = stack.getNbt();

        if (tag != null && tag.containsUuid(CONTENTS_UUID_TAG))
        {
            return tag.getUuid(CONTENTS_UUID_TAG);
        }

        return null;
    }

    private static boolean init()
    {
        if (initialized)
        {
            return initializationFailed == false;
        }

        initialized = true;

        if (ModList.get().isLoaded(MOD_ID) == false)
        {
            initializationFailed = true;
            return false;
        }

        try
        {
            Class<?> packetHandlerClass = Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.network.SBPPacketHandler");
            packetHandler = packetHandlerClass.getField("INSTANCE").get(null);
            sendToServerMethod = findSendToServerMethod(packetHandlerClass);

            Class<?> blockPickMessageClass = Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.network.BlockPickMessage");
            blockPickMessageConstructor = blockPickMessageClass.getConstructor(ItemStack.class);

            Class<?> backpackOpenMessageClass = Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.network.BackpackOpenMessage");
            backpackOpenMessageConstructor = backpackOpenMessageClass.getConstructor(int.class, String.class, String.class);

            Class<?> requestContentsMessageClass = Class.forName("net.p3pp3rf1y.sophisticatedbackpacks.network.RequestBackpackInventoryContentsMessage");
            requestContentsMessageConstructor = requestContentsMessageClass.getConstructor(UUID.class);

            initOptionalContainerAccessors();

            initializationFailed = sendToServerMethod == null;
            return initializationFailed == false;
        }
        catch (Exception e)
        {
            initializationFailed = true;
        }

        return false;
    }

    private static void initOptionalContainerAccessors()
    {
        try
        {
            Class<?> containerClass = Class.forName(BACKPACK_CONTAINER_CLASS);
            containerGetContextMethod = findNoArgMethod(containerClass, "getBackpackContext");
            containerGetStorageWrapperMethod = findNoArgMethod(containerClass, "getStorageWrapper");
            containerGetContentsUuidMethod = findNoArgMethod(containerClass, "getContentsUuid");
            if (containerGetContentsUuidMethod == null)
            {
                containerGetContentsUuidMethod = findNoArgMethod(containerClass, "getBackpackUuid");
            }
        }
        catch (Exception ignore)
        {
            Litematica.logger.debug("Optional Sophisticated Backpacks container accessors unavailable: {}", ignore.getMessage());
        }
    }

    @Nullable
    private static Method findNoArgMethod(Class<?> clazz, String name)
    {
        try
        {
            return clazz.getMethod(name);
        }
        catch (NoSuchMethodException e)
        {
            return null;
        }
    }

    @Nullable
    private static Field findDeclaredField(Class<?> clazz, String name)
    {
        Class<?> current = clazz;
        while (current != null && current != Object.class)
        {
            try
            {
                return current.getDeclaredField(name);
            }
            catch (NoSuchFieldException e)
            {
                current = current.getSuperclass();
            }
        }

        return null;
    }

    @Nullable
    private static Method findSendToServerMethod(Class<?> packetHandlerClass)
    {
        for (Method method : packetHandlerClass.getMethods())
        {
            if (method.getName().equals("sendToServer") && method.getParameterCount() == 1)
            {
                return method;
            }
        }

        return null;
    }

    private static List<CandidateBackpack> findCandidateBackpacks(
            PlayerInventory inventory,
            ItemStack stackReference,
            long now)
    {
        List<CandidateBackpack> knownMatches = new ArrayList<>();
        List<CandidateBackpack> fallbackSlots = new ArrayList<>();

        for (int slot = 0; slot < inventory.main.size(); ++slot)
        {
            ItemStack stack = inventory.main.get(slot);

            if (isSophisticatedBackpack(stack))
            {
                UUID uuid = getContentsUuid(stack);
                CandidateBackpack candidate = new CandidateBackpack(slot, stack.copy(), uuid);

                if (stack.getCapability(CapabilityItemHandler.ITEM_HANDLER_CAPABILITY)
                        .map(itemHandler -> itemHandlerContainsStack(itemHandler, stackReference))
                        .orElse(false))
                {
                    knownMatches.add(candidate);
                }
                else
                {
                    if (uuid != null && isContentRequestOnCooldown(uuid, now) == false)
                    {
                        enqueueContentRequest(uuid);
                    }
                    fallbackSlots.add(candidate);
                }
            }
        }

        knownMatches.addAll(fallbackSlots);
        return knownMatches;
    }

    private static boolean itemHandlerContainsStack(IItemHandler itemHandler, ItemStack stackReference)
    {
        for (int slot = 0; slot < itemHandler.getSlots(); ++slot)
        {
            if (isPlacementStackMatch(itemHandler.getStackInSlot(slot), stackReference))
            {
                return true;
            }
        }

        return false;
    }

    static boolean isSophisticatedBackpack(@Nullable ItemStack stack)
    {
        if (stack == null || stack.isEmpty())
        {
            return false;
        }

        Item item = stack.getItem();
        Identifier id = Registry.ITEM.getId(item);

        return MOD_ID.equals(id.getNamespace()) && id.getPath().contains("backpack");
    }

    private static boolean openNextBackpack(MinecraftClient mc)
    {
        if (pendingTransfer == null)
        {
            return false;
        }

        PendingTransfer transfer = pendingTransfer;

        if (transfer.nextBackpackIndex >= transfer.candidates.size())
        {
            TRANSFER_STATE.markItemMissing(transfer.itemKey, nowMs());
            closeBackpackScreenSafely(mc, BackpackTransferState.Phase.ABORTED_SAFE);
            return false;
        }

        CandidateBackpack candidate = transfer.candidates.get(transfer.nextBackpackIndex++);
        transfer.currentCandidate = candidate;

        try
        {
            Object message = backpackOpenMessageConstructor.newInstance(candidate.slotIndex, "", MAIN_INVENTORY_HANDLER);
            sendToServerMethod.invoke(packetHandler, message);
            return true;
        }
        catch (Exception e)
        {
            transfer.currentCandidate = null;
            Litematica.logger.warn("Failed to send Sophisticated Backpacks open request", e);
            closeBackpackScreenSafely(mc, BackpackTransferState.Phase.ABORTED_SAFE);
            return false;
        }
    }

    private static BackpackVerification verifyOpenBackpackMatches(
            ScreenHandler handler,
            PlayerInventory playerInventory,
            CandidateBackpack candidate)
    {
        ItemStack liveStack = playerInventory.getStack(candidate.slotIndex);

        if (isSophisticatedBackpack(liveStack) == false || liveStack.getItem() != candidate.snapshot.getItem())
        {
            return BackpackVerification.MISMATCH;
        }

        UUID liveUuid = getContentsUuid(liveStack);

        if (candidate.contentsUuid != null && candidate.contentsUuid.equals(liveUuid) == false)
        {
            return BackpackVerification.MISMATCH;
        }

        UUID handlerUuid = extractHandlerContentsUuid(handler);

        if (handlerUuid != null)
        {
            boolean uuidMatched = false;

            if (candidate.contentsUuid != null)
            {
                if (candidate.contentsUuid.equals(handlerUuid) == false)
                {
                    return BackpackVerification.MISMATCH;
                }
                uuidMatched = true;
            }
            else if (liveUuid != null)
            {
                if (liveUuid.equals(handlerUuid) == false)
                {
                    return BackpackVerification.MISMATCH;
                }
                uuidMatched = true;
            }

            if (uuidMatched)
            {
                BackpackVerification contextVerification = verifyHandlerContext(handler, candidate);
                return contextVerification == BackpackVerification.MISMATCH
                        ? BackpackVerification.MISMATCH
                        : BackpackVerification.MATCH;
            }
        }

        BackpackVerification contextVerification = verifyHandlerContext(handler, candidate);

        if (contextVerification != BackpackVerification.UNVERIFIABLE)
        {
            return contextVerification;
        }

        return BackpackVerification.UNVERIFIABLE;
    }

    private static boolean isVerifiedOwnedBackpackHandler(
            @Nullable MinecraftClient mc,
            @Nullable ScreenHandler handler,
            @Nullable CandidateBackpack candidate)
    {
        if (mc == null || mc.player == null || handler == null || handler == mc.player.playerScreenHandler)
        {
            return false;
        }

        if (isBackpackContainer(handler) == false || candidate == null)
        {
            return false;
        }

        return verifyOpenBackpackMatches(handler, mc.player.getInventory(), candidate) == BackpackVerification.MATCH;
    }

    @Nullable
    private static UUID extractHandlerContentsUuid(ScreenHandler handler)
    {
        try
        {
            if (containerGetContentsUuidMethod != null)
            {
                Object raw = containerGetContentsUuidMethod.invoke(handler);
                UUID uuid = unwrapOptionalUuid(raw);
                if (uuid != null)
                {
                    return uuid;
                }
            }

            if (containerGetStorageWrapperMethod != null)
            {
                Object wrapper = containerGetStorageWrapperMethod.invoke(handler);
                if (wrapper != null)
                {
                    Method getUuid = findNoArgMethod(wrapper.getClass(), "getContentsUuid");
                    if (getUuid != null)
                    {
                        return unwrapOptionalUuid(getUuid.invoke(wrapper));
                    }
                }
            }
        }
        catch (Exception ignore)
        {
            Litematica.logger.debug("Failed to read backpack container UUID: {}", ignore.getMessage());
        }

        return null;
    }

    @Nullable
    private static UUID unwrapOptionalUuid(@Nullable Object value)
    {
        if (value instanceof UUID uuid)
        {
            return uuid;
        }

        if (value instanceof Optional<?> opt && opt.isPresent() && opt.get() instanceof UUID uuid)
        {
            return uuid;
        }

        return null;
    }

    private static BackpackVerification verifyHandlerContext(ScreenHandler handler, CandidateBackpack candidate)
    {
        if (containerGetContextMethod == null)
        {
            return BackpackVerification.UNVERIFIABLE;
        }

        try
        {
            Object context = containerGetContextMethod.invoke(handler);
            if (context == null)
            {
                return BackpackVerification.UNVERIFIABLE;
            }

            Method getSlotIndex = findNoArgMethod(context.getClass(), "getBackpackSlotIndex");
            if (getSlotIndex == null)
            {
                return BackpackVerification.UNVERIFIABLE;
            }

            Object slotObj = getSlotIndex.invoke(context);
            if ((slotObj instanceof Integer) == false)
            {
                return BackpackVerification.UNVERIFIABLE;
            }

            int handlerSlotIndex = (Integer) slotObj;
            if (handlerSlotIndex != candidate.slotIndex)
            {
                return BackpackVerification.MISMATCH;
            }

            Method getType = findNoArgMethod(context.getClass(), "getType");
            if (getType == null)
            {
                return BackpackVerification.UNVERIFIABLE;
            }

            Object typeObj = getType.invoke(context);
            if (!(typeObj instanceof Enum<?> enumType))
            {
                return BackpackVerification.UNVERIFIABLE;
            }

            String typeName = enumType.name();
            if ("ITEM_BACKPACK".equals(typeName) == false)
            {
                return BackpackVerification.MISMATCH;
            }

            String handlerName = readContextHandlerName(context);
            if (handlerName == null || handlerName.isEmpty())
            {
                return BackpackVerification.UNVERIFIABLE;
            }

            if (BackpackTransferState.isVerifiedBackpackContext(
                    candidate.slotIndex, handlerSlotIndex, typeName, handlerName, MAIN_INVENTORY_HANDLER))
            {
                return BackpackVerification.MATCH;
            }

            return BackpackVerification.MISMATCH;
        }
        catch (Exception ignore)
        {
            return BackpackVerification.UNVERIFIABLE;
        }
    }

    @Nullable
    private static String readContextHandlerName(Object context)
    {
        try
        {
            Method getHandlerName = findNoArgMethod(context.getClass(), "getHandlerName");
            if (getHandlerName != null)
            {
                Object nameObj = getHandlerName.invoke(context);
                if (nameObj instanceof String handlerName)
                {
                    return handlerName;
                }
            }

            Field handlerNameField = findDeclaredField(context.getClass(), "handlerName");
            if (handlerNameField != null)
            {
                handlerNameField.setAccessible(true);
                Object nameObj = handlerNameField.get(context);
                if (nameObj instanceof String handlerName)
                {
                    return handlerName;
                }
            }
        }
        catch (Exception ignore)
        {
            Litematica.logger.debug("Failed to read backpack handler name: {}", ignore.getMessage());
        }

        return null;
    }

    private static boolean isBackpackContainer(ScreenHandler handler)
    {
        return BACKPACK_CONTAINER_CLASS.equals(handler.getClass().getName());
    }

    private static boolean isSafePlayerScreenState(MinecraftClient mc)
    {
        return mc.player != null &&
               mc.currentScreen == null &&
               (mc.player.currentScreenHandler == null || mc.player.currentScreenHandler == mc.player.playerScreenHandler) &&
               (mc.player.currentScreenHandler == null || mc.player.currentScreenHandler.getCursorStack().isEmpty());
    }

    private static boolean isTransferJoinGenerationValid(PendingTransfer transfer)
    {
        return transfer.joinGeneration == NetworkServerStorageScope.getServerJoinGeneration();
    }

    @Nullable
    private static Slot findMatchingBackpackSlot(ScreenHandler handler, PlayerInventory playerInventory, ItemStack stack)
    {
        for (Slot slot : handler.slots)
        {
            if (slot.inventory != playerInventory && isPlacementStackMatch(slot.getStack(), stack))
            {
                return slot;
            }
        }

        return null;
    }

    private static boolean isPlacementStackMatch(@Nullable ItemStack stack, @Nullable ItemStack stackReference)
    {
        if (stack == null || stackReference == null || stack.isEmpty() || stackReference.isEmpty())
        {
            return false;
        }

        return ItemStack.areItemsEqual(stack, stackReference) &&
               ItemStack.areNbtEqual(stack, stackReference);
    }

    @Nullable
    private static Slot findPlayerInventorySlot(ScreenHandler handler, PlayerInventory playerInventory, int inventorySlot)
    {
        for (Slot slot : handler.slots)
        {
            if (slot.inventory == playerInventory && slot.getIndex() == inventorySlot)
            {
                return slot;
            }
        }

        return null;
    }

    @Nullable
    private static Slot findFreePlayerInventorySlot(ScreenHandler handler, PlayerInventory playerInventory, int excludedSlotId)
    {
        Slot fallbackMainSlot = null;
        final int mainSize = playerInventory.main.size();
        final int hotbarSize = PlayerInventory.getHotbarSize();

        for (Slot slot : handler.slots)
        {
            if (slot.inventory != playerInventory || slot.id == excludedSlotId)
            {
                continue;
            }

            int idx = slot.getIndex();
            if (idx < 0 || idx >= mainSize)
            {
                continue;
            }

            if (slot.getStack().isEmpty() == false)
            {
                continue;
            }

            if (idx < hotbarSize)
            {
                return slot;
            }

            if (fallbackMainSlot == null)
            {
                fallbackMainSlot = slot;
            }
        }

        return fallbackMainSlot;
    }

    private static void moveStackToHotbar(
            MinecraftClient mc,
            ScreenHandler handler,
            Slot sourceSlot,
            Slot targetSlot,
            @Nullable Slot freeDisplacementSlot)
    {
        mc.interactionManager.clickSlot(handler.syncId, sourceSlot.id, 0, SlotActionType.PICKUP, mc.player);
        mc.interactionManager.clickSlot(handler.syncId, targetSlot.id, 0, SlotActionType.PICKUP, mc.player);

        if (handler.getCursorStack().isEmpty() == false)
        {
            Slot putBackSlot = freeDisplacementSlot != null ? freeDisplacementSlot : sourceSlot;
            mc.interactionManager.clickSlot(handler.syncId, putBackSlot.id, 0, SlotActionType.PICKUP, mc.player);
        }
    }

    private static BackpackTransferState.CloseAction prepareNextBackpackSafely(MinecraftClient mc)
    {
        ScreenHandler handler = mc.player != null ? mc.player.currentScreenHandler : null;
        boolean handlerOpen = handler != null && mc.player != null && handler != mc.player.playerScreenHandler;
        int currentSyncId = handler != null ? handler.syncId : BackpackTransferState.NO_SYNC_ID;
        boolean cursorEmpty = handler == null || handler.getCursorStack().isEmpty();
        CandidateBackpack candidate = pendingTransfer != null ? pendingTransfer.currentCandidate : null;
        boolean identityVerified = handlerOpen == false || isVerifiedOwnedBackpackHandler(mc, handler, candidate);

        BackpackTransferState.CloseAction action = TRANSFER_STATE.prepareNextCandidate(
                handlerOpen,
                currentSyncId,
                cursorEmpty,
                identityVerified);

        if (action == BackpackTransferState.CloseAction.CLOSE_OWNED_HANDLER && mc.player != null)
        {
            mc.player.closeHandledScreen();
        }
        else if (action == BackpackTransferState.CloseAction.REFUSE_MANUAL_RECOVERY)
        {
            Litematica.logger.warn(
                    "Refusing to auto-close backpack handler for next candidate (open={}, syncId={}, cursorEmpty={}, identityVerified={}); manual recovery required",
                    handlerOpen, currentSyncId, cursorEmpty, identityVerified);
        }

        return action;
    }

    private static BackpackTransferState.CloseAction closeBackpackScreenSafely(
            MinecraftClient mc,
            BackpackTransferState.Phase targetTerminalPhase)
    {
        ScreenHandler handler = mc.player != null ? mc.player.currentScreenHandler : null;
        boolean handlerOpen = handler != null && mc.player != null && handler != mc.player.playerScreenHandler;
        int currentSyncId = handler != null ? handler.syncId : BackpackTransferState.NO_SYNC_ID;
        boolean cursorEmpty = handler == null || handler.getCursorStack().isEmpty();
        CandidateBackpack candidate = pendingTransfer != null ? pendingTransfer.currentCandidate : null;
        boolean identityVerified = handlerOpen == false || isVerifiedOwnedBackpackHandler(mc, handler, candidate);

        BackpackTransferState.CloseAction action = TRANSFER_STATE.evaluateCloseAndFinish(
                handlerOpen,
                currentSyncId,
                cursorEmpty,
                identityVerified,
                targetTerminalPhase);

        if (action == BackpackTransferState.CloseAction.CLOSE_OWNED_HANDLER && mc.player != null)
        {
            mc.player.closeHandledScreen();
        }
        else if (action == BackpackTransferState.CloseAction.REFUSE_MANUAL_RECOVERY)
        {
            Litematica.logger.warn(
                    "Refusing to auto-close backpack handler (open={}, syncId={}, cursorEmpty={}, identityVerified={}); manual recovery required",
                    handlerOpen, currentSyncId, cursorEmpty, identityVerified);
        }

        return action;
    }

    private static String getItemKey(ItemStack stack)
    {
        Identifier id = Registry.ITEM.getId(stack.getItem());
        String base = id != null ? id.toString() : "";

        if (stack.hasNbt() && stack.getNbt() != null)
        {
            return base + "|" + stack.getNbt();
        }

        return base;
    }

    private static long nowMs()
    {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
    }

    private static final class CandidateBackpack
    {
        private final int slotIndex;
        private final ItemStack snapshot;
        @Nullable private final UUID contentsUuid;

        private CandidateBackpack(int slotIndex, ItemStack snapshot, @Nullable UUID contentsUuid)
        {
            this.slotIndex = slotIndex;
            this.snapshot = snapshot;
            this.contentsUuid = contentsUuid;
        }
    }

    private static class PendingTransfer
    {
        private final ItemStack stack;
        private final String itemKey;
        private final int targetHotbarSlot;
        private final List<CandidateBackpack> candidates;
        private final long joinGeneration;
        private final boolean protectTools;
        @Nullable private CandidateBackpack currentCandidate;
        private int nextBackpackIndex;
        private int timeoutTicks = TRANSFER_TIMEOUT_TICKS;
        private int containerSyncWaitTicks = CONTAINER_SYNC_WAIT_TICKS;
        private int transferRetryCooldownTicks;
        private boolean waitingForClose;

        private PendingTransfer(
                ItemStack stack,
                String itemKey,
                int targetHotbarSlot,
                List<CandidateBackpack> candidates,
                long joinGeneration,
                boolean protectTools)
        {
            this.stack = stack;
            this.stack.setCount(1);
            this.itemKey = itemKey;
            this.targetHotbarSlot = targetHotbarSlot;
            this.candidates = candidates;
            this.joinGeneration = joinGeneration;
            this.protectTools = protectTools;
        }
    }
}
