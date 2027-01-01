package fi.dy.masa.litematica.util;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Pure-Java state machine and safety policy for backpack item transfers.
 * Intentionally free of Minecraft and MaFgLib dependencies for hermetic unit testing.
 */
public final class BackpackTransferState
{
    public static final int NO_SYNC_ID = Integer.MIN_VALUE;
    public static final long REQUEST_BUDGET_COOLDOWN_MS = 250L;
    public static final long MISSING_ITEM_CACHE_TTL_MS = 10_000L;
    public static final int DEFAULT_MAX_MISSING_CACHE_SIZE = 256;

    public enum Phase
    {
        IDLE,
        OPEN_REQUESTED,
        HANDLER_BOUND,
        MOVE_SENT,
        WAITING_FOR_NEXT,
        COMPLETED,
        ABORTED_SAFE,
        FAILED_MANUAL_RECOVERY
    }

    public enum CloseAction
    {
        NO_CLOSE_NEEDED,
        CLOSE_OWNED_HANDLER,
        REFUSE_MANUAL_RECOVERY
    }

    public static final class HotbarSlotInfo
    {
        public final int slotIndex;
        public final boolean empty;
        public final boolean blockItem;
        public final boolean backpack;
        public final boolean containerWithData;
        public final boolean toolOrWeaponOrDamageable;
        public final boolean customNamed;
        public final boolean enchanted;

        public HotbarSlotInfo(
                int slotIndex,
                boolean empty,
                boolean blockItem,
                boolean backpack,
                boolean containerWithData,
                boolean toolOrWeaponOrDamageable,
                boolean customNamed,
                boolean enchanted)
        {
            this.slotIndex = slotIndex;
            this.empty = empty;
            this.blockItem = blockItem;
            this.backpack = backpack;
            this.containerWithData = containerWithData;
            this.toolOrWeaponOrDamageable = toolOrWeaponOrDamageable;
            this.customNamed = customNamed;
            this.enchanted = enchanted;
        }

        public boolean isAlwaysProtected()
        {
            return this.backpack || this.containerWithData || this.customNamed || this.enchanted;
        }

        public boolean isProtected()
        {
            return this.isProtected(true);
        }

        public boolean isProtected(boolean protectTools)
        {
            return this.isAlwaysProtected() || (protectTools && this.toolOrWeaponOrDamageable);
        }
    }

    private static final class MissingCacheEntry
    {
        final long recordedAtMs;
        final boolean invalidatesOnFreeSlot;

        MissingCacheEntry(long recordedAtMs, boolean invalidatesOnFreeSlot)
        {
            this.recordedAtMs = recordedAtMs;
            this.invalidatesOnFreeSlot = invalidatesOnFreeSlot;
        }
    }

    private final int maxMissingCacheSize;
    private final LinkedHashMap<String, MissingCacheEntry> missingItemCache = new LinkedHashMap<>();

    private Phase phase = Phase.IDLE;
    private boolean hasOwnedHandler;
    private int ownedSyncId = NO_SYNC_ID;
    private String activeItemKey;
    private int targetHotbarSlot = -1;
    private long startedJoinGeneration;
    private boolean hasRequestTimestamp;
    private long lastRequestTimeMs;
    private boolean hasInventorySnapshot;
    private Map<Integer, Integer> lastItemCounts = Collections.emptyMap();
    private Set<UUID> lastBackpackUuids = Collections.emptySet();
    private int lastEmptyMainSlotCount;

    public BackpackTransferState()
    {
        this(DEFAULT_MAX_MISSING_CACHE_SIZE);
    }

    public BackpackTransferState(int maxMissingCacheSize)
    {
        if (maxMissingCacheSize <= 0)
        {
            throw new IllegalArgumentException("maxMissingCacheSize must be positive");
        }

        this.maxMissingCacheSize = maxMissingCacheSize;
    }

    public synchronized Phase getPhase()
    {
        return this.phase;
    }

    public synchronized boolean isActive()
    {
        return this.phase == Phase.OPEN_REQUESTED ||
               this.phase == Phase.HANDLER_BOUND ||
               this.phase == Phase.MOVE_SENT ||
               this.phase == Phase.WAITING_FOR_NEXT;
    }

    public synchronized boolean isManualRecoveryRequired()
    {
        return this.phase == Phase.FAILED_MANUAL_RECOVERY;
    }

    public synchronized boolean hasOwnedHandler()
    {
        return this.hasOwnedHandler;
    }

    public synchronized int getOwnedSyncId()
    {
        return this.ownedSyncId;
    }

    public synchronized boolean isOwnedHandler(int syncId)
    {
        return this.hasOwnedHandler && this.ownedSyncId == syncId;
    }

    public synchronized String getActiveItemKey()
    {
        return this.activeItemKey;
    }

    public synchronized int getTargetHotbarSlot()
    {
        return this.targetHotbarSlot;
    }

    public synchronized long getStartedJoinGeneration()
    {
        return this.startedJoinGeneration;
    }

    public synchronized boolean isJoinGenerationMismatch(long currentJoinGeneration)
    {
        return this.isActive() && currentJoinGeneration != this.startedJoinGeneration;
    }

    public synchronized boolean canSendRequest(long nowMs)
    {
        if (this.hasRequestTimestamp == false)
        {
            return true;
        }

        long elapsed = nowMs - this.lastRequestTimeMs;
        return elapsed < 0L || elapsed >= REQUEST_BUDGET_COOLDOWN_MS;
    }

    public synchronized boolean tryConsumeRequestBudget(long nowMs)
    {
        if (this.canSendRequest(nowMs) == false)
        {
            return false;
        }

        this.hasRequestTimestamp = true;
        this.lastRequestTimeMs = nowMs;
        return true;
    }

    public synchronized boolean beginOpenRequest(String itemKey, int targetHotbarSlot, long joinGeneration, long nowMs)
    {
        if (this.phase != Phase.IDLE &&
            this.phase != Phase.COMPLETED &&
            this.phase != Phase.ABORTED_SAFE &&
            this.phase != Phase.WAITING_FOR_NEXT)
        {
            return false;
        }

        if (itemKey == null || itemKey.isEmpty() || targetHotbarSlot < 0)
        {
            return false;
        }

        if (this.isItemMissing(itemKey, nowMs))
        {
            return false;
        }

        if (this.tryConsumeRequestBudget(nowMs) == false)
        {
            return false;
        }

        this.phase = Phase.OPEN_REQUESTED;
        this.hasOwnedHandler = false;
        this.ownedSyncId = NO_SYNC_ID;
        this.activeItemKey = itemKey;
        this.targetHotbarSlot = targetHotbarSlot;
        this.startedJoinGeneration = joinGeneration;
        return true;
    }

    public synchronized boolean bindHandler(int syncId)
    {
        if (this.phase != Phase.OPEN_REQUESTED)
        {
            return false;
        }

        this.hasOwnedHandler = true;
        this.ownedSyncId = syncId;
        this.phase = Phase.HANDLER_BOUND;
        return true;
    }

    public synchronized boolean markMoveSent(int syncId)
    {
        if (this.phase != Phase.HANDLER_BOUND && this.phase != Phase.MOVE_SENT)
        {
            return false;
        }

        if (this.isOwnedHandler(syncId) == false)
        {
            return false;
        }

        this.phase = Phase.MOVE_SENT;
        return true;
    }

    public synchronized boolean canCloseHandler(int currentSyncId, boolean cursorEmpty)
    {
        return this.isOwnedHandler(currentSyncId) && cursorEmpty;
    }

    public synchronized CloseAction prepareNextCandidate(
            boolean handlerOpen,
            int currentSyncId,
            boolean cursorEmpty)
    {
        return this.prepareNextCandidate(handlerOpen, currentSyncId, cursorEmpty, true);
    }

    public synchronized CloseAction prepareNextCandidate(
            boolean handlerOpen,
            int currentSyncId,
            boolean cursorEmpty,
            boolean identityVerified)
    {
        if (this.phase == Phase.FAILED_MANUAL_RECOVERY)
        {
            return CloseAction.REFUSE_MANUAL_RECOVERY;
        }

        if (handlerOpen == false)
        {
            if (cursorEmpty == false)
            {
                this.phase = Phase.FAILED_MANUAL_RECOVERY;
                return CloseAction.REFUSE_MANUAL_RECOVERY;
            }

            this.hasOwnedHandler = false;
            this.ownedSyncId = NO_SYNC_ID;
            this.phase = Phase.WAITING_FOR_NEXT;
            return CloseAction.NO_CLOSE_NEEDED;
        }

        if (identityVerified && this.canCloseHandler(currentSyncId, cursorEmpty))
        {
            this.hasOwnedHandler = false;
            this.ownedSyncId = NO_SYNC_ID;
            this.phase = Phase.WAITING_FOR_NEXT;
            return CloseAction.CLOSE_OWNED_HANDLER;
        }

        this.phase = Phase.FAILED_MANUAL_RECOVERY;
        return CloseAction.REFUSE_MANUAL_RECOVERY;
    }

    public synchronized CloseAction evaluateCloseAndFinish(
            boolean handlerOpen,
            int currentSyncId,
            boolean cursorEmpty,
            Phase targetTerminalPhase)
    {
        return this.evaluateCloseAndFinish(handlerOpen, currentSyncId, cursorEmpty, true, targetTerminalPhase);
    }

    public synchronized CloseAction evaluateCloseAndFinish(
            boolean handlerOpen,
            int currentSyncId,
            boolean cursorEmpty,
            boolean identityVerified,
            Phase targetTerminalPhase)
    {
        if (targetTerminalPhase != Phase.COMPLETED && targetTerminalPhase != Phase.ABORTED_SAFE)
        {
            throw new IllegalArgumentException("targetTerminalPhase must be COMPLETED or ABORTED_SAFE");
        }

        if (this.phase == Phase.FAILED_MANUAL_RECOVERY)
        {
            return CloseAction.REFUSE_MANUAL_RECOVERY;
        }

        if (handlerOpen == false)
        {
            if (cursorEmpty == false)
            {
                this.phase = Phase.FAILED_MANUAL_RECOVERY;
                return CloseAction.REFUSE_MANUAL_RECOVERY;
            }

            this.clearActiveTransferFields();
            this.phase = targetTerminalPhase;
            return CloseAction.NO_CLOSE_NEEDED;
        }

        if (identityVerified && this.canCloseHandler(currentSyncId, cursorEmpty))
        {
            this.clearActiveTransferFields();
            this.phase = targetTerminalPhase;
            return CloseAction.CLOSE_OWNED_HANDLER;
        }

        this.phase = Phase.FAILED_MANUAL_RECOVERY;
        return CloseAction.REFUSE_MANUAL_RECOVERY;
    }

    public synchronized void markFailedManualRecovery()
    {
        this.phase = Phase.FAILED_MANUAL_RECOVERY;
    }

    public synchronized boolean acknowledgeManualRecovery()
    {
        if (this.phase != Phase.FAILED_MANUAL_RECOVERY)
        {
            return false;
        }

        this.clearActiveTransferFields();
        this.phase = Phase.IDLE;
        return true;
    }

    public synchronized void updateInventorySnapshot(
            Map<Integer, Integer> itemCounts,
            Set<UUID> backpackUuids,
            int emptyMainSlotCount)
    {
        Map<Integer, Integer> countsCopy = itemCounts != null ? new HashMap<>(itemCounts) : Collections.emptyMap();
        Set<UUID> uuidsCopy = backpackUuids != null ? new HashSet<>(backpackUuids) : Collections.emptySet();

        if (this.hasInventorySnapshot)
        {
            boolean gainedItems = false;

            for (Map.Entry<Integer, Integer> entry : countsCopy.entrySet())
            {
                int prev = this.lastItemCounts.getOrDefault(entry.getKey(), 0);
                if (entry.getValue() > prev)
                {
                    gainedItems = true;
                    break;
                }
            }

            boolean backpacksChanged = this.lastBackpackUuids.equals(uuidsCopy) == false;

            if (gainedItems || backpacksChanged)
            {
                this.missingItemCache.clear();
            }
            else if (emptyMainSlotCount > this.lastEmptyMainSlotCount)
            {
                this.missingItemCache.entrySet().removeIf(entry -> entry.getValue().invalidatesOnFreeSlot);
            }
        }

        this.hasInventorySnapshot = true;
        this.lastItemCounts = countsCopy;
        this.lastBackpackUuids = uuidsCopy;
        this.lastEmptyMainSlotCount = emptyMainSlotCount;
    }

    public synchronized void markItemMissing(String itemKey, long nowMs)
    {
        this.putMissingEntry(itemKey, nowMs, false);
    }

    public synchronized void markItemMissingNoSpace(String itemKey, long nowMs)
    {
        this.putMissingEntry(itemKey, nowMs, true);
    }

    private void putMissingEntry(String itemKey, long nowMs, boolean invalidatesOnFreeSlot)
    {
        if (itemKey == null || itemKey.isEmpty())
        {
            return;
        }

        this.pruneExpiredMissingItems(nowMs);
        this.missingItemCache.remove(itemKey);

        while (this.missingItemCache.size() >= this.maxMissingCacheSize)
        {
            Iterator<String> it = this.missingItemCache.keySet().iterator();
            if (it.hasNext() == false)
            {
                break;
            }
            it.next();
            it.remove();
        }

        this.missingItemCache.put(itemKey, new MissingCacheEntry(nowMs, invalidatesOnFreeSlot));
    }

    public synchronized boolean isItemMissing(String itemKey, long nowMs)
    {
        if (itemKey == null || itemKey.isEmpty())
        {
            return false;
        }

        MissingCacheEntry entry = this.missingItemCache.get(itemKey);

        if (entry == null)
        {
            return false;
        }

        long elapsed = nowMs - entry.recordedAtMs;

        if (elapsed < 0L || elapsed >= MISSING_ITEM_CACHE_TTL_MS)
        {
            this.missingItemCache.remove(itemKey);
            return false;
        }

        return true;
    }

    public synchronized int getMissingCacheSize()
    {
        return this.missingItemCache.size();
    }

    public synchronized void reset()
    {
        this.clearActiveTransferFields();
        this.phase = Phase.IDLE;
        this.hasRequestTimestamp = false;
        this.lastRequestTimeMs = 0L;
        this.hasInventorySnapshot = false;
        this.lastItemCounts = Collections.emptyMap();
        this.lastBackpackUuids = Collections.emptySet();
        this.lastEmptyMainSlotCount = 0;
        this.missingItemCache.clear();
    }

    private void clearActiveTransferFields()
    {
        this.hasOwnedHandler = false;
        this.ownedSyncId = NO_SYNC_ID;
        this.activeItemKey = null;
        this.targetHotbarSlot = -1;
        this.startedJoinGeneration = 0L;
    }

    private void pruneExpiredMissingItems(long nowMs)
    {
        Iterator<Map.Entry<String, MissingCacheEntry>> it = this.missingItemCache.entrySet().iterator();

        while (it.hasNext())
        {
            Map.Entry<String, MissingCacheEntry> entry = it.next();
            long elapsed = nowMs - entry.getValue().recordedAtMs;

            if (elapsed < 0L || elapsed >= MISSING_ITEM_CACHE_TTL_MS)
            {
                it.remove();
            }
        }
    }

    /**
     * Allowlist check determining whether a stack carries ONLY harmless cosmetic NBT
     * (patterned banners via {@code BlockEntityTag.Patterns/Base} and textured player
     * heads via {@code SkullOwner}). Bee nests ({@code Bees}), {@code BlockStateTag},
     * container contents, custom names, enchantments, backpacks, and unknown modded
     * NBT keys are all treated as protected.
     */
    public static boolean isCosmeticOnlyNbt(
            boolean isBackpack,
            boolean hasCustomName,
            boolean hasEnchantments,
            boolean hasNbt,
            boolean nbtIsEmpty,
            Set<String> rootKeys,
            boolean hasBlockEntityTag,
            Set<String> beTagKeys,
            boolean blockEntityItemsEmpty)
    {
        if (isBackpack || hasCustomName || hasEnchantments)
        {
            return false;
        }

        if (hasNbt == false || nbtIsEmpty)
        {
            return true;
        }

        if (rootKeys == null || rootKeys.isEmpty())
        {
            return true;
        }

        for (String key : rootKeys)
        {
            if ("SkullOwner".equals(key))
            {
                continue;
            }

            if ("BlockEntityTag".equals(key))
            {
                if (hasBlockEntityTag == false)
                {
                    return false;
                }

                if (beTagKeys == null || beTagKeys.isEmpty())
                {
                    continue;
                }

                for (String beKey : beTagKeys)
                {
                    if ("id".equals(beKey) || "Patterns".equals(beKey) || "Base".equals(beKey))
                    {
                        continue;
                    }

                    if ("Items".equals(beKey) && blockEntityItemsEmpty)
                    {
                        continue;
                    }

                    return false;
                }

                continue;
            }

            return false;
        }

        return true;
    }

    /**
     * Checks whether a held stack safely matches a target placement stack.
     * Targets with explicit NBT require exact NBT equality. Plain targets allow
     * clean or non-protected NBT (such as patterned banners or textured heads),
     * while rejecting stacks flagged with {@code heldHasProtectedData}
     * (filled containers, backpacks, custom-named, or enchanted items).
     */
    public static boolean isPrinterStackMatch(
            boolean sameItemIgnoreDamage,
            boolean targetHasNbt,
            boolean exactNbtEqual,
            boolean heldHasProtectedData)
    {
        if (sameItemIgnoreDamage == false)
        {
            return false;
        }

        if (targetHasNbt)
        {
            return exactNbtEqual;
        }

        return heldHasProtectedData == false;
    }

    public static boolean canOverwriteContainerSlot(
            boolean creativeMode,
            boolean slotIsShulker,
            boolean incomingIsShulker,
            boolean hasVerifiedSurvivalSourceSlot)
    {
        if (creativeMode)
        {
            return false;
        }

        return hasVerifiedSurvivalSourceSlot && slotIsShulker && incomingIsShulker;
    }

    public static boolean isVerifiedBackpackContext(
            int expectedSlotIndex,
            int actualSlotIndex,
            String typeName,
            String handlerName,
            String expectedHandlerName)
    {
        if (actualSlotIndex != expectedSlotIndex)
        {
            return false;
        }

        if ("ITEM_BACKPACK".equals(typeName) == false)
        {
            return false;
        }

        return handlerName != null &&
               handlerName.isEmpty() == false &&
               expectedHandlerName != null &&
               expectedHandlerName.equals(handlerName);
    }

    public static boolean needsDisplacedSlotForSwap(
            int sourceCount,
            int sourceMaxCount,
            boolean targetOccupied)
    {
        return targetOccupied && sourceCount > sourceMaxCount;
    }

    public static boolean canPerformBackpackSwap(
            boolean cursorEmpty,
            int sourceCount,
            int sourceMaxCount,
            boolean targetOccupied,
            int freeDisplacementSlotId)
    {
        if (cursorEmpty == false)
        {
            return false;
        }

        if (needsDisplacedSlotForSwap(sourceCount, sourceMaxCount, targetOccupied))
        {
            return freeDisplacementSlotId >= 0;
        }

        return true;
    }

    public static int selectSafeHotbarSlot(
            int selectedSlot,
            HotbarSlotInfo[] hotbarSlots,
            List<Integer> allowedSlots)
    {
        return selectSafeHotbarSlot(selectedSlot, hotbarSlots, allowedSlots, true);
    }

    public static int selectSafeHotbarSlot(
            int selectedSlot,
            HotbarSlotInfo[] hotbarSlots,
            List<Integer> allowedSlots,
            boolean protectTools)
    {
        if (hotbarSlots == null || hotbarSlots.length == 0 || allowedSlots == null || allowedSlots.isEmpty())
        {
            return -1;
        }

        if (isAllowedSafeEmpty(selectedSlot, hotbarSlots, allowedSlots, protectTools))
        {
            return selectedSlot;
        }

        for (Integer slotNum : allowedSlots)
        {
            if (isValidSafeSlot(slotNum, hotbarSlots, protectTools) && hotbarSlots[slotNum].empty)
            {
                return slotNum;
            }
        }

        if (isAllowedSafeBlock(selectedSlot, hotbarSlots, allowedSlots, protectTools))
        {
            return selectedSlot;
        }

        for (Integer slotNum : allowedSlots)
        {
            if (isValidSafeSlot(slotNum, hotbarSlots, protectTools) && hotbarSlots[slotNum].blockItem)
            {
                return slotNum;
            }
        }

        if (isAllowedSafeSlot(selectedSlot, hotbarSlots, allowedSlots, protectTools))
        {
            return selectedSlot;
        }

        for (Integer slotNum : allowedSlots)
        {
            if (isValidSafeSlot(slotNum, hotbarSlots, protectTools))
            {
                return slotNum;
            }
        }

        return -1;
    }

    private static boolean isAllowedSafeEmpty(
            int slot,
            HotbarSlotInfo[] slots,
            List<Integer> allowedSlots,
            boolean protectTools)
    {
        return isAllowedSafeSlot(slot, slots, allowedSlots, protectTools) && slots[slot].empty;
    }

    private static boolean isAllowedSafeBlock(
            int slot,
            HotbarSlotInfo[] slots,
            List<Integer> allowedSlots,
            boolean protectTools)
    {
        return isAllowedSafeSlot(slot, slots, allowedSlots, protectTools) && slots[slot].blockItem;
    }

    private static boolean isAllowedSafeSlot(
            int slot,
            HotbarSlotInfo[] slots,
            List<Integer> allowedSlots,
            boolean protectTools)
    {
        return allowedSlots.contains(slot) && isValidSafeSlot(slot, slots, protectTools);
    }

    private static boolean isValidSafeSlot(Integer slotNum, HotbarSlotInfo[] slots, boolean protectTools)
    {
        if (slotNum == null)
        {
            return false;
        }

        int slot = slotNum;
        if (slot < 0 || slot >= slots.length)
        {
            return false;
        }

        HotbarSlotInfo info = slots[slot];
        return info != null && info.isProtected(protectTools) == false;
    }
}
