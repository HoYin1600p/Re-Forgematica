package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.util.BackpackTransferState.CloseAction;
import fi.dy.masa.litematica.util.BackpackTransferState.HotbarSlotInfo;
import fi.dy.masa.litematica.util.BackpackTransferState.Phase;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BackpackTransferStateTest
{
    @Test
    void happyPathTransitionsThroughOwnedCloseToCompleted()
    {
        BackpackTransferState state = new BackpackTransferState();

        assertEquals(Phase.IDLE, state.getPhase());
        assertFalse(state.isActive());

        assertTrue(state.beginOpenRequest("minecraft:stone", 2, 7L, 1_000L));
        assertEquals(Phase.OPEN_REQUESTED, state.getPhase());
        assertTrue(state.isActive());
        assertEquals("minecraft:stone", state.getActiveItemKey());
        assertEquals(2, state.getTargetHotbarSlot());
        assertEquals(7L, state.getStartedJoinGeneration());

        assertTrue(state.bindHandler(42));
        assertEquals(Phase.HANDLER_BOUND, state.getPhase());
        assertTrue(state.isOwnedHandler(42));
        assertFalse(state.isOwnedHandler(99));

        assertTrue(state.markMoveSent(42));
        assertEquals(Phase.MOVE_SENT, state.getPhase());

        assertEquals(
                CloseAction.CLOSE_OWNED_HANDLER,
                state.evaluateCloseAndFinish(true, 42, true, true, Phase.COMPLETED));
        assertEquals(Phase.COMPLETED, state.getPhase());
        assertFalse(state.isActive());
        assertFalse(state.hasOwnedHandler());
        assertEquals(BackpackTransferState.NO_SYNC_ID, state.getOwnedSyncId());
    }

    @Test
    void waitingForNextRemainsActiveExhaustsCleanlyAndChecksJoinGenerationAndBudget()
    {
        BackpackTransferState state = new BackpackTransferState();

        assertTrue(state.beginOpenRequest("minecraft:stone", 1, 5L, 1_000L));
        assertTrue(state.bindHandler(14));

        assertEquals(CloseAction.CLOSE_OWNED_HANDLER, state.prepareNextCandidate(true, 14, true, true));
        assertEquals(Phase.WAITING_FOR_NEXT, state.getPhase());
        assertTrue(state.isActive());
        assertFalse(state.hasOwnedHandler());
        assertTrue(state.isJoinGenerationMismatch(6L));
        assertFalse(state.isJoinGenerationMismatch(5L));

        assertEquals(
                CloseAction.NO_CLOSE_NEEDED,
                state.evaluateCloseAndFinish(false, BackpackTransferState.NO_SYNC_ID, true, true, Phase.ABORTED_SAFE));
        assertEquals(Phase.ABORTED_SAFE, state.getPhase());
        assertFalse(state.isActive());

        assertTrue(state.beginOpenRequest("minecraft:stone", 1, 5L, 1_250L));
        assertTrue(state.bindHandler(15));
        assertEquals(CloseAction.CLOSE_OWNED_HANDLER, state.prepareNextCandidate(true, 15, true, true));
        assertEquals(Phase.WAITING_FOR_NEXT, state.getPhase());
        assertFalse(state.beginOpenRequest("minecraft:stone", 1, 5L, 1_499L));
        assertEquals(Phase.WAITING_FOR_NEXT, state.getPhase());

        assertTrue(state.beginOpenRequest("minecraft:stone", 1, 5L, 1_500L));
        assertEquals(Phase.OPEN_REQUESTED, state.getPhase());
        assertTrue(state.bindHandler(16));

        assertEquals(CloseAction.REFUSE_MANUAL_RECOVERY, state.prepareNextCandidate(true, 99, true, true));
        assertEquals(Phase.FAILED_MANUAL_RECOVERY, state.getPhase());
        assertFalse(state.isActive());
    }

    @Test
    void identityMismatchRefusesAutoCloseEvenWhenSyncIdMatches()
    {
        BackpackTransferState state = new BackpackTransferState();

        assertTrue(state.beginOpenRequest("minecraft:stone", 1, 2L, 1_000L));
        assertTrue(state.bindHandler(18));
        assertEquals(
                CloseAction.REFUSE_MANUAL_RECOVERY,
                state.evaluateCloseAndFinish(true, 18, true, false, Phase.COMPLETED));
        assertEquals(Phase.FAILED_MANUAL_RECOVERY, state.getPhase());
        assertTrue(state.isManualRecoveryRequired());

        state.reset();
        assertTrue(state.beginOpenRequest("minecraft:stone", 1, 2L, 1_500L));
        assertTrue(state.bindHandler(19));
        assertEquals(
                CloseAction.REFUSE_MANUAL_RECOVERY,
                state.prepareNextCandidate(true, 19, true, false));
        assertEquals(Phase.FAILED_MANUAL_RECOVERY, state.getPhase());
    }

    @Test
    void strictBackpackContextAcceptsOnlyItemBackpackWithMainHandlerAndMatchingSlot()
    {
        assertTrue(BackpackTransferState.isVerifiedBackpackContext(9, 9, "ITEM_BACKPACK", "main", "main"));
        assertFalse(BackpackTransferState.isVerifiedBackpackContext(9, 10, "ITEM_BACKPACK", "main", "main"));
        assertFalse(BackpackTransferState.isVerifiedBackpackContext(9, 9, "ITEM", "main", "main"));
        assertFalse(BackpackTransferState.isVerifiedBackpackContext(9, 9, "ITEM_SUB_BACKPACK", "main", "main"));
        assertFalse(BackpackTransferState.isVerifiedBackpackContext(9, 9, null, "main", "main"));
        assertFalse(BackpackTransferState.isVerifiedBackpackContext(9, 9, "ITEM_BACKPACK", null, "main"));
        assertFalse(BackpackTransferState.isVerifiedBackpackContext(9, 9, "ITEM_BACKPACK", "", "main"));
        assertFalse(BackpackTransferState.isVerifiedBackpackContext(9, 9, "ITEM_BACKPACK", "curios", "main"));
    }

    @Test
    void cosmeticNbtAllowlistAcceptsOnlyBannerPatternsAndSkullOwner()
    {
        // Clean / empty NBT
        assertTrue(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, false, true, Set.of(), false, Set.of(), false));
        assertTrue(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, true, Set.of(), false, Set.of(), false));

        // Empty BlockEntityTag / empty Items list (clean empty shulker boxes, incl. vanilla-written "id")
        assertTrue(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("BlockEntityTag"), true, Set.of(), false));
        assertTrue(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("BlockEntityTag"), true, Set.of("Items"), true));
        assertTrue(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("BlockEntityTag"), true, Set.of("Items", "id"), true));

        // Patterned banner (incl. loom-written "id") & textured skull
        assertTrue(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("BlockEntityTag"), true, Set.of("Patterns"), false));
        assertTrue(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("BlockEntityTag"), true, Set.of("Patterns", "id"), false));
        assertTrue(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("BlockEntityTag"), true, Set.of("Patterns", "Base", "id"), false));
        assertTrue(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("SkullOwner"), false, Set.of(), false));

        // Reject backpacks, custom names, enchantments
        assertFalse(BackpackTransferState.isCosmeticOnlyNbt(true, false, false, false, true, Set.of(), false, Set.of(), false));
        assertFalse(BackpackTransferState.isCosmeticOnlyNbt(false, true, false, true, false, Set.of("SkullOwner"), false, Set.of(), false));
        assertFalse(BackpackTransferState.isCosmeticOnlyNbt(false, false, true, true, false, Set.of("SkullOwner"), false, Set.of(), false));

        // Reject bee nests (with or without "id"), BlockStateTag, non-empty container Items (with or without "id"), LootTable, unknown modded keys
        assertFalse(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("BlockEntityTag"), true, Set.of("Bees"), false));
        assertFalse(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("BlockEntityTag"), true, Set.of("Bees", "id"), false));
        assertFalse(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("BlockEntityTag"), true, Set.of("Items"), false));
        assertFalse(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("BlockEntityTag"), true, Set.of("Items", "id"), false));
        assertFalse(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("BlockEntityTag"), true, Set.of("Patterns", "Items"), false));
        assertFalse(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("BlockEntityTag"), true, Set.of("LootTable"), false));
        assertFalse(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("BlockStateTag"), false, Set.of(), false));
        assertFalse(BackpackTransferState.isCosmeticOnlyNbt(false, false, false, true, false, Set.of("ModdedContents"), false, Set.of(), false));
    }

    @Test
    void printerStackMatchAllowsCleanShulkersAndCosmeticNbtWhileProtectingValuables()
    {
        // Plain target matches clean empty shulker boxes and cosmetic NBT (patterned banners / textured heads)
        assertTrue(BackpackTransferState.isPrinterStackMatch(true, false, false, false));
        assertFalse(BackpackTransferState.isPrinterStackMatch(false, false, false, false));
        // Plain target rejects protected data (filled containers, backpacks, custom names, enchantments)
        assertFalse(BackpackTransferState.isPrinterStackMatch(true, false, false, true));

        // NBT target requires exact NBT equality
        assertTrue(BackpackTransferState.isPrinterStackMatch(true, true, true, true));
        assertFalse(BackpackTransferState.isPrinterStackMatch(true, true, false, true));
    }

    @Test
    void creativePickBlockNeverOverwritesOccupiedShulkerOrContainerSlot()
    {
        assertFalse(BackpackTransferState.canOverwriteContainerSlot(true, true, true, true));
        assertFalse(BackpackTransferState.canOverwriteContainerSlot(true, true, false, false));
        assertFalse(BackpackTransferState.canOverwriteContainerSlot(false, true, true, false));
        assertFalse(BackpackTransferState.canOverwriteContainerSlot(false, true, false, true));
        assertFalse(BackpackTransferState.canOverwriteContainerSlot(false, false, true, true));
        assertTrue(BackpackTransferState.canOverwriteContainerSlot(false, true, true, true));
    }

    @Test
    void overStackedSwapRequiresVerifiedFreeDisplacementSlot()
    {
        assertFalse(BackpackTransferState.needsDisplacedSlotForSwap(64, 64, true));
        assertFalse(BackpackTransferState.needsDisplacedSlotForSwap(256, 64, false));
        assertTrue(BackpackTransferState.needsDisplacedSlotForSwap(256, 64, true));

        assertTrue(BackpackTransferState.canPerformBackpackSwap(true, 64, 64, true, -1));
        assertTrue(BackpackTransferState.canPerformBackpackSwap(true, 256, 64, false, -1));
        assertFalse(BackpackTransferState.canPerformBackpackSwap(true, 256, 64, true, -1));
        assertTrue(BackpackTransferState.canPerformBackpackSwap(true, 256, 64, true, 12));
        assertFalse(BackpackTransferState.canPerformBackpackSwap(false, 64, 64, false, 12));
    }

    @Test
    void abortPathTransitionsSafelyFromEveryActivePhase()
    {
        BackpackTransferState state = new BackpackTransferState();

        assertTrue(state.beginOpenRequest("minecraft:oak_planks", 0, 1L, 0L));
        assertEquals(
                CloseAction.NO_CLOSE_NEEDED,
                state.evaluateCloseAndFinish(false, BackpackTransferState.NO_SYNC_ID, true, true, Phase.ABORTED_SAFE));
        assertEquals(Phase.ABORTED_SAFE, state.getPhase());

        assertTrue(state.beginOpenRequest("minecraft:oak_planks", 0, 1L, 250L));
        assertTrue(state.bindHandler(10));
        assertEquals(
                CloseAction.CLOSE_OWNED_HANDLER,
                state.evaluateCloseAndFinish(true, 10, true, true, Phase.ABORTED_SAFE));
        assertEquals(Phase.ABORTED_SAFE, state.getPhase());

        assertTrue(state.beginOpenRequest("minecraft:oak_planks", 0, 1L, 500L));
        assertTrue(state.bindHandler(11));
        assertTrue(state.markMoveSent(11));
        assertEquals(
                CloseAction.CLOSE_OWNED_HANDLER,
                state.evaluateCloseAndFinish(true, 11, true, true, Phase.ABORTED_SAFE));
        assertEquals(Phase.ABORTED_SAFE, state.getPhase());
    }

    @Test
    void rejectsInvalidStateTransitionsAndTerminalPhaseArguments()
    {
        BackpackTransferState state = new BackpackTransferState();

        assertFalse(state.bindHandler(1));
        assertFalse(state.markMoveSent(1));
        assertFalse(state.beginOpenRequest("", 0, 1L, 0L));
        assertFalse(state.beginOpenRequest("minecraft:stone", -1, 1L, 0L));

        assertTrue(state.beginOpenRequest("minecraft:stone", 1, 1L, 100L));
        assertFalse(state.beginOpenRequest("minecraft:dirt", 1, 1L, 1_000L));
        assertFalse(state.markMoveSent(1));

        assertTrue(state.bindHandler(5));
        assertFalse(state.bindHandler(6));
        assertFalse(state.markMoveSent(6));

        assertThrows(
                IllegalArgumentException.class,
                () -> state.evaluateCloseAndFinish(true, 5, true, true, Phase.IDLE));
    }

    @Test
    void refusesToCloseUnownedHandlerAndEntersManualRecovery()
    {
        BackpackTransferState state = new BackpackTransferState();

        assertTrue(state.beginOpenRequest("minecraft:cobblestone", 0, 1L, 1_000L));
        assertEquals(
                CloseAction.REFUSE_MANUAL_RECOVERY,
                state.evaluateCloseAndFinish(true, 7, true, true, Phase.ABORTED_SAFE));
        assertEquals(Phase.FAILED_MANUAL_RECOVERY, state.getPhase());
        assertTrue(state.isManualRecoveryRequired());
        assertFalse(state.beginOpenRequest("minecraft:dirt", 0, 1L, 5_000L));

        assertTrue(state.acknowledgeManualRecovery());
        assertEquals(Phase.IDLE, state.getPhase());

        assertTrue(state.beginOpenRequest("minecraft:dirt", 0, 1L, 5_000L));
        assertTrue(state.bindHandler(12));
        assertEquals(
                CloseAction.REFUSE_MANUAL_RECOVERY,
                state.evaluateCloseAndFinish(true, 99, true, true, Phase.COMPLETED));
        assertEquals(Phase.FAILED_MANUAL_RECOVERY, state.getPhase());
    }

    @Test
    void refusesToCloseOwnedHandlerWhenCursorIsNotEmpty()
    {
        BackpackTransferState state = new BackpackTransferState();

        assertTrue(state.beginOpenRequest("minecraft:glass", 3, 2L, 1_000L));
        assertTrue(state.bindHandler(21));
        assertTrue(state.markMoveSent(21));
        assertFalse(state.canCloseHandler(21, false));

        assertEquals(
                CloseAction.REFUSE_MANUAL_RECOVERY,
                state.evaluateCloseAndFinish(true, 21, false, true, Phase.COMPLETED));
        assertEquals(Phase.FAILED_MANUAL_RECOVERY, state.getPhase());
        assertTrue(state.isManualRecoveryRequired());
        assertFalse(state.beginOpenRequest("minecraft:sand", 3, 2L, 10_000L));
    }

    @Test
    void refusesFinishWithNonEmptyCursorEvenIfHandlerReportedClosed()
    {
        BackpackTransferState state = new BackpackTransferState();

        assertTrue(state.beginOpenRequest("minecraft:glass", 3, 2L, 1_000L));
        assertEquals(
                CloseAction.REFUSE_MANUAL_RECOVERY,
                state.evaluateCloseAndFinish(false, BackpackTransferState.NO_SYNC_ID, false, true, Phase.ABORTED_SAFE));
        assertEquals(Phase.FAILED_MANUAL_RECOVERY, state.getPhase());
    }

    @Test
    void selectSafeHotbarSlotProtectsShulkersContainersToolsCustomNamedEnchantedAndBackpacks()
    {
        HotbarSlotInfo[] slots = new HotbarSlotInfo[] {
                new HotbarSlotInfo(0, false, false, false, false, true, false, false),  // pickaxe/tool
                new HotbarSlotInfo(1, false, false, false, false, false, true, false),  // custom named
                new HotbarSlotInfo(2, false, false, false, false, false, false, true),  // enchanted
                new HotbarSlotInfo(3, false, false, true, false, false, false, false),  // backpack
                new HotbarSlotInfo(4, false, true, false, true, false, false, false),   // shulker / filled container
                new HotbarSlotInfo(5, false, false, false, false, false, false, false), // plain non-block
                new HotbarSlotInfo(6, false, true, false, false, false, false, false),  // plain block
                new HotbarSlotInfo(7, true, false, false, false, false, false, false)   // empty
        };

        assertEquals(7, BackpackTransferState.selectSafeHotbarSlot(0, slots, List.of(0, 1, 2, 3, 4, 5, 6, 7)));
        assertEquals(6, BackpackTransferState.selectSafeHotbarSlot(0, slots, List.of(0, 1, 2, 3, 4, 5, 6)));
        assertEquals(5, BackpackTransferState.selectSafeHotbarSlot(0, slots, List.of(0, 1, 2, 3, 4, 5)));
        assertEquals(-1, BackpackTransferState.selectSafeHotbarSlot(0, slots, List.of(0, 1, 2, 3, 4)));
        assertEquals(-1, BackpackTransferState.selectSafeHotbarSlot(4, slots, List.of(4), false));
        assertEquals(-1, BackpackTransferState.selectSafeHotbarSlot(3, slots, List.of(3), false));
        assertEquals(-1, BackpackTransferState.selectSafeHotbarSlot(1, slots, List.of(1), false));
        assertEquals(-1, BackpackTransferState.selectSafeHotbarSlot(2, slots, List.of(2), false));
        assertEquals(-1, BackpackTransferState.selectSafeHotbarSlot(0, slots, List.of(0), true));
        assertEquals(0, BackpackTransferState.selectSafeHotbarSlot(0, slots, List.of(0), false));
        assertEquals(-1, BackpackTransferState.selectSafeHotbarSlot(6, slots, List.of()));
        assertEquals(-1, BackpackTransferState.selectSafeHotbarSlot(6, slots, null));
    }

    @Test
    void selectSafeHotbarSlotPrefersSelectedWhenSafeAndEmptyOrBlock()
    {
        HotbarSlotInfo[] slots = new HotbarSlotInfo[] {
                new HotbarSlotInfo(0, false, true, false, false, false, false, false),
                new HotbarSlotInfo(1, false, true, false, false, false, false, false),
                new HotbarSlotInfo(2, true, false, false, false, false, false, false),
                new HotbarSlotInfo(3, true, false, false, false, false, false, false)
        };

        assertEquals(3, BackpackTransferState.selectSafeHotbarSlot(3, slots, List.of(0, 1, 2, 3)));
        assertEquals(2, BackpackTransferState.selectSafeHotbarSlot(1, slots, List.of(0, 1, 2)));
        assertEquals(1, BackpackTransferState.selectSafeHotbarSlot(1, slots, List.of(0, 1)));
    }

    @Test
    void sharedRequestBudgetEnforces250MsCooldownAcrossRequests()
    {
        BackpackTransferState state = new BackpackTransferState();

        assertTrue(state.tryConsumeRequestBudget(0L));
        assertFalse(state.canSendRequest(249L));
        assertFalse(state.beginOpenRequest("minecraft:stone", 0, 1L, 249L));
        assertEquals(Phase.IDLE, state.getPhase());

        assertTrue(state.canSendRequest(250L));
        assertTrue(state.beginOpenRequest("minecraft:stone", 0, 1L, 250L));
        assertEquals(Phase.OPEN_REQUESTED, state.getPhase());

        assertFalse(state.tryConsumeRequestBudget(499L));
        assertTrue(state.tryConsumeRequestBudget(500L));
    }

    @Test
    void missingItemCachePreservesOnDecrementClearsOnGainOrNewBackpackAndFreeSlotUnblocksNoSpace()
    {
        BackpackTransferState state = new BackpackTransferState(3);
        UUID bp1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID bp2 = UUID.fromString("00000000-0000-0000-0000-000000000002");

        state.updateInventorySnapshot(Map.of(1, 64, 2, 1), Set.of(bp1), 5);
        state.markItemMissing("minecraft:diamond_block", 1_000L);
        assertTrue(state.isItemMissing("minecraft:diamond_block", 10_999L));
        assertFalse(state.isItemMissing("minecraft:diamond_block", 11_000L));

        // Count decrements (including draining last block -> freeing a slot) must NOT wipe normal negative cache
        state.markItemMissing("minecraft:emerald_block", 12_000L);
        state.markItemMissingNoSpace("minecraft:gold_block", 12_000L);
        state.updateInventorySnapshot(Map.of(1, 63, 2, 1), Set.of(bp1), 5);
        assertTrue(state.isItemMissing("minecraft:emerald_block", 12_500L));
        assertTrue(state.isItemMissing("minecraft:gold_block", 12_500L));

        // Gaining a free slot clears over-stacked no-space cooldown without wiping normal missing cache
        state.updateInventorySnapshot(Map.of(1, 63), Set.of(bp1), 6);
        assertTrue(state.isItemMissing("minecraft:emerald_block", 12_600L));
        assertFalse(state.isItemMissing("minecraft:gold_block", 12_600L));

        // Increasing an item count clears missing cache
        state.updateInventorySnapshot(Map.of(1, 64), Set.of(bp1), 6);
        assertFalse(state.isItemMissing("minecraft:emerald_block", 12_700L));

        // New backpack UUID clears missing cache
        state.markItemMissing("minecraft:netherite_block", 13_000L);
        state.updateInventorySnapshot(Map.of(1, 64), Set.of(bp1, bp2), 5);
        assertFalse(state.isItemMissing("minecraft:netherite_block", 13_500L));

        // Bounded eviction
        state.markItemMissing("item:1", 20_000L);
        state.markItemMissing("item:2", 20_100L);
        state.markItemMissing("item:3", 20_200L);
        state.markItemMissing("item:4", 20_300L);
        assertEquals(3, state.getMissingCacheSize());
        assertFalse(state.isItemMissing("item:1", 20_300L));
        assertTrue(state.isItemMissing("item:2", 20_300L));
        assertTrue(state.isItemMissing("item:3", 20_300L));
        assertTrue(state.isItemMissing("item:4", 20_300L));
    }

    @Test
    void resetClearsPhaseOwnedHandlerBudgetsAndCaches()
    {
        BackpackTransferState state = new BackpackTransferState();

        state.updateInventorySnapshot(Map.of(1, 64), Set.of(UUID.randomUUID()), 2);
        state.markItemMissing("minecraft:gold_block", 1_000L);
        assertTrue(state.beginOpenRequest("minecraft:stone", 4, 5L, 1_000L));
        assertTrue(state.bindHandler(33));
        assertTrue(state.isJoinGenerationMismatch(6L));
        assertFalse(state.canSendRequest(1_050L));

        state.reset();

        assertEquals(Phase.IDLE, state.getPhase());
        assertFalse(state.isActive());
        assertFalse(state.hasOwnedHandler());
        assertEquals(BackpackTransferState.NO_SYNC_ID, state.getOwnedSyncId());
        assertNull(state.getActiveItemKey());
        assertEquals(-1, state.getTargetHotbarSlot());
        assertEquals(0, state.getMissingCacheSize());
        assertFalse(state.isItemMissing("minecraft:gold_block", 1_050L));
        assertTrue(state.canSendRequest(1_050L));
        assertFalse(state.isJoinGenerationMismatch(6L));
    }
}
