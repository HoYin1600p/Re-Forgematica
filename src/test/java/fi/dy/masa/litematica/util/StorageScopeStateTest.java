package fi.dy.masa.litematica.util;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StorageScopeStateTest
{
    private static final String DEFAULT_CSV = "millennium, vaulthalla, eon, century, asgard, pog, lobby, omega, echo, vault";

    private static StorageScopeState newState()
    {
        return new StorageScopeState(new AtomicLong(0L)::get);
    }

    private static StorageScopeState newState(AtomicLong clock)
    {
        return new StorageScopeState(clock::get);
    }

    private static void joinAndRecordPending(StorageScopeState state, Object connection, String initialScope, String command)
    {
        state.onPreGameJoin(new Object(), connection, initialScope, true, false);
        assertEquals(StorageScopeState.parseTransferCommandTarget(command, StorageScopeState.parseConfiguredCommands(DEFAULT_CSV)),
                state.recordPendingFromCommand(command, DEFAULT_CSV, true, false, connection));
    }

    private static void assertRejoinAndServerScopeMigration(
            StorageScopeState state,
            Object connection,
            String serverUuid,
            String expectedSanitized,
            boolean expectedMigrationAllowed)
    {
        assertTrue(state.onPreGameJoin(new Object(), connection, "", true, false, false));
        assertTrue(state.applyServerProvidedScope(serverUuid, true, false));
        if (expectedSanitized != null)
        {
            assertEquals(expectedSanitized, state.getActiveScope(true, false));
        }
        assertEquals(expectedMigrationAllowed, state.isUnscopedMigrationAllowed(true, false));
    }

    private static void startUnscopedAndExpireCommand(
            StorageScopeState state,
            AtomicLong clock,
            Object connection,
            long extraNanos)
    {
        assertTrue(state.onPreGameJoin(new Object(), connection, "", true, false, false));
        state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connection, true);
        clock.addAndGet(StorageScopeState.PENDING_SCOPE_TTL_NANOS + extraNanos);
    }

    @Test
    void sanitizeScopeNamePreservesLegacyAsciiOutputWithoutHash()
    {
        assertEquals("abc_def_123", StorageScopeState.sanitizeScopeName("abc-def-123"));
        assertEquals("us_test_example", StorageScopeState.sanitizeScopeName("us-test.example"));
        assertEquals("lobby", StorageScopeState.sanitizeScopeName("  LOBBY  "));
        assertEquals("node_01", StorageScopeState.sanitizeScopeName("Node:01"));
        assertNull(StorageScopeState.sanitizeScopeName(null));
        assertNull(StorageScopeState.sanitizeScopeName("   "));
        assertNull(StorageScopeState.sanitizeScopeName("\u2003"));
        assertNull(StorageScopeState.sanitizeLegacyScopeName("\u2003"));
    }

    @Test
    void sanitizeScopeNameDisambiguatesNonAsciiNamesWithHash8()
    {
        String first = StorageScopeState.sanitizeScopeName("世界");
        String second = StorageScopeState.sanitizeScopeName("東京");

        assertNotNull(first);
        assertNotNull(second);
        assertNotEquals(first, second);
        assertTrue(first.matches("^[a-z0-9_]+_[0-9a-f]{8}$"), "Expected 8-char lowercase hex hash suffix, got: " + first);
        assertTrue(second.matches("^[a-z0-9_]+_[0-9a-f]{8}$"), "Expected 8-char lowercase hex hash suffix, got: " + second);
        assertEquals(first, StorageScopeState.sanitizeScopeName("世界"));
        assertEquals("__", StorageScopeState.sanitizeLegacyScopeName("世界"));
    }

    @Test
    void parseConfiguredCommandsRespectsRemovalsAndEmptyString()
    {
        Set<String> custom = StorageScopeState.parseConfiguredCommands(" /Millennium , Lobby , , ASGARD ");
        assertEquals(Set.of("millennium", "lobby", "asgard"), custom);
        assertFalse(custom.contains("echo"));
        assertFalse(custom.contains("vault"));

        assertTrue(StorageScopeState.parseConfiguredCommands("").isEmpty());
        assertTrue(StorageScopeState.parseConfiguredCommands("   , /  ").isEmpty());
        assertTrue(StorageScopeState.parseConfiguredCommands(null).isEmpty());
    }

    @Test
    void parseTransferCommandTargetMatchesOnlyValidSingleOrArgumentForms()
    {
        Set<String> commands = StorageScopeState.parseConfiguredCommands(DEFAULT_CSV);

        assertEquals("millennium", StorageScopeState.parseTransferCommandTarget("/millennium", commands));
        assertEquals("millennium", StorageScopeState.parseTransferCommandTarget("/server millennium", commands));
        assertEquals("lobby", StorageScopeState.parseTransferCommandTarget("/join Lobby", commands));

        assertNull(StorageScopeState.parseTransferCommandTarget("/vault invite Bob", commands));
        assertNull(StorageScopeState.parseTransferCommandTarget("/echo hi", commands));
        assertNull(StorageScopeState.parseTransferCommandTarget("/join lobby extra", commands));
        assertNull(StorageScopeState.parseTransferCommandTarget("/server unknown", commands));
        assertNull(StorageScopeState.parseTransferCommandTarget("millennium", commands));
        assertNull(StorageScopeState.parseTransferCommandTarget("/", commands));

        Set<String> withoutEchoOrVault = StorageScopeState.parseConfiguredCommands("millennium, lobby");
        assertNull(StorageScopeState.parseTransferCommandTarget("/echo", withoutEchoOrVault));
        assertNull(StorageScopeState.parseTransferCommandTarget("/vault", withoutEchoOrVault));
    }

    @Test
    void pendingTransferExpiresAfterFifteenSeconds()
    {
        AtomicLong clock = new AtomicLong(1_000L);
        StorageScopeState state = newState(clock);
        Object connection = new Object();

        joinAndRecordPending(state, connection, "lobby", "/millennium");
        assertTrue(state.isKeepingScopeDuringTransfer());

        clock.addAndGet(StorageScopeState.PENDING_SCOPE_TTL_NANOS - 1L);
        assertTrue(state.isKeepingScopeDuringTransfer());

        clock.addAndGet(1L);
        assertFalse(state.isKeepingScopeDuringTransfer());

        assertTrue(state.onPreGameJoin(new Object(), connection, "lobby", true, false));
        assertEquals("lobby", state.getActiveScope(true, false));
    }

    private static void joinWithPending(StorageScopeState state, Object connection, String initialScope, String cmd, String expected)
    {
        state.recordPendingFromCommand(cmd, DEFAULT_CSV, true, false, connection);
        assertTrue(state.onPreGameJoin(new Object(), connection, initialScope, true, false));
        assertEquals(expected, state.getActiveScope(true, false));
    }

    @Test
    void dimensionChangeClearsPendingScopeAndDoesNotPromoteIt()
    {
        AtomicLong clock = new AtomicLong(0L);
        StorageScopeState state = newState(clock);
        Object connection = new Object();

        joinAndRecordPending(state, connection, "lobby", "/millennium");

        // Ordinary dimension change must not promote or keep pending command lingering
        state.onWorldLoadPost(true, conn -> true, "lobby", true, false);
        assertEquals("lobby", state.getActiveScope(true, false));
        assertFalse(state.isKeepingScopeDuringTransfer());

        // Subsequent seamless portal join without a new command must NOT consume the stale /millennium
        assertTrue(state.onPreGameJoin(new Object(), connection, "lobby", true, false));
        assertEquals("lobby", state.getActiveScope(true, false));
    }

    @Test
    void duplicatePreGameJoinWithSameTokenIsIdempotent()
    {
        StorageScopeState state = newState();
        Object connection = new Object();
        Object token = new Object();

        state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connection);
        assertTrue(state.onPreGameJoin(token, connection, "lobby", true, false));
        assertEquals("millennium", state.getActiveScope(true, false));

        assertEquals("eon", state.recordPendingFromCommand("/eon", DEFAULT_CSV, true, false, connection));
        assertFalse(state.onPreGameJoin(token, connection, "lobby", true, false));
        assertEquals("millennium", state.getActiveScope(true, false));
    }

    @Test
    void clearedWeakReferenceInvalidatesPendingTransferDeterministically()
    {
        StorageScopeState state = newState();
        Object connection = new Object();

        assertEquals("millennium", state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connection));
        assertTrue(state.isKeepingScopeDuringTransfer());

        state.clearPendingConnectionRefForTesting();

        assertFalse(state.isKeepingScopeDuringTransfer());
        assertTrue(state.onPreGameJoin(new Object(), connection, "lobby", true, false));
        assertEquals("lobby", state.getActiveScope(true, false));
    }

    @Test
    void differentConnectionRejectsPendingTransfer()
    {
        StorageScopeState state = newState();
        Object connA = new Object();
        Object connB = new Object();

        assertEquals("millennium", state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connA));
        assertTrue(state.onPreGameJoin(new Object(), connB, "lobby", true, false));
        assertEquals("lobby", state.getActiveScope(true, false));
        assertFalse(state.isKeepingScopeDuringTransfer());
    }

    @Test
    void seamlessPortalTransferResetsActiveScopeToInitialScope()
    {
        StorageScopeState state = newState();
        Object connection = new Object();

        joinWithPending(state, connection, "lobby", "/millennium", "millennium");

        // Seamless transfer with no pending command resets to initialScope (or null when blank)
        assertTrue(state.onPreGameJoin(new Object(), connection, "lobby", true, false));
        assertEquals("lobby", state.getActiveScope(true, false));

        assertTrue(state.onPreGameJoin(new Object(), connection, "", true, false));
        assertNull(state.getActiveScope(true, false));
    }

    @Test
    void integratedServerAndDisabledScopingIgnoreAllOperations()
    {
        StorageScopeState state = newState();
        Object connection = new Object();

        // Integrated server mode
        assertNull(state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, true, connection));
        assertTrue(state.onPreGameJoin(new Object(), connection, "lobby", true, true));
        assertNull(state.getActiveScope(true, true));
        state.onWorldLoadPost(true, conn -> true, "lobby", true, true);
        assertNull(state.getActiveScope(true, true));
        assertFalse(state.applyServerProvidedScope("asgard", true, true));
        assertFalse(state.isKeepingScopeDuringTransfer());

        // Scoping disabled on multiplayer
        state.onPreGameJoin(new Object(), connection, "lobby", true, false);
        assertEquals("lobby", state.getActiveScope(true, false));
        assertNull(state.getActiveScope(false, false));
        assertNull(state.recordPendingFromCommand("/millennium", DEFAULT_CSV, false, false, connection));
        assertFalse(state.applyServerProvidedScope("asgard", false, false));
        state.onWorldLoadPost(true, conn -> true, "lobby", false, false);
        assertNull(state.getActiveScope(true, false));
    }

    @Test
    void predicateEvaluatesPendingConnectionDirectlyEvenIfClientHandlerIsNull()
    {
        AtomicLong clock = new AtomicLong(0L);
        StorageScopeState state = newState(clock);
        AtomicBoolean pendingConnOpen = new AtomicBoolean(true);
        Object pendingConnection = new Object();

        joinAndRecordPending(state, pendingConnection, "lobby", "/millennium");

        // Simulate Velocity FML2 login reset where mc.getNetworkHandler() is null, but the
        // captured pending connection itself is still open.
        assertTrue(state.isKeepingScopeDuringTransfer(conn -> conn == pendingConnection && pendingConnOpen.get()));
        state.onWorldLoadPost(false, conn -> conn == pendingConnection && pendingConnOpen.get(), "lobby", true, false);
        assertEquals("lobby", state.getActiveScope(true, false));
        assertTrue(state.isKeepingScopeDuringTransfer(conn -> conn == pendingConnection && pendingConnOpen.get()));

        // Closing the pending connection invalidates retention
        pendingConnOpen.set(false);
        assertFalse(state.isKeepingScopeDuringTransfer(conn -> conn == pendingConnection && pendingConnOpen.get()));
        state.onWorldLoadPost(false, conn -> conn == pendingConnection && pendingConnOpen.get(), "lobby", true, false);
        assertNull(state.getActiveScope(true, false));
    }

    @Test
    void onPostDisconnectedClearsActiveAndPendingState()
    {
        StorageScopeState state = newState();
        Object connection = new Object();

        joinAndRecordPending(state, connection, "lobby", "/millennium");
        state.onPostDisconnected();

        assertNull(state.getActiveScope(true, false));
        assertFalse(state.isKeepingScopeDuringTransfer());
    }

    @Test
    void disconnectRetainsScopeOnlyWhenPendingValidAndConnectionOpen()
    {
        AtomicLong clock = new AtomicLong(0L);
        StorageScopeState state = newState(clock);
        Object connection = new Object();

        joinAndRecordPending(state, connection, "lobby", "/millennium");
        state.onWorldLoadPost(false, true, "lobby", true, false);
        assertEquals("lobby", state.getActiveScope(true, false));
        assertTrue(state.isKeepingScopeDuringTransfer());

        state.onWorldLoadPost(false, false, "lobby", true, false);
        assertNull(state.getActiveScope(true, false));
        assertFalse(state.isKeepingScopeDuringTransfer());

        joinAndRecordPending(state, connection, "lobby", "/millennium");
        clock.addAndGet(StorageScopeState.PENDING_SCOPE_TTL_NANOS);
        state.onWorldLoadPost(false, true, "lobby", true, false);
        assertNull(state.getActiveScope(true, false));
        assertFalse(state.isKeepingScopeDuringTransfer());
    }

    @Test
    void peekAndCommitServerProvidedScopePreservePendingOnNullAndClearOnMatchOrCommit()
    {
        StorageScopeState state = newState();
        Object connection = new Object();

        joinAndRecordPending(state, connection, "lobby", "/eon");

        // Blank/invalid server scope must NOT clear an unrelated valid pending transfer
        assertNull(state.peekChangedServerScope("   ", true, false));
        assertTrue(state.isKeepingScopeDuringTransfer());

        // Matching current scope clears pending and returns null
        assertNull(state.peekChangedServerScope("LOBBY", true, false));
        assertFalse(state.isKeepingScopeDuringTransfer());

        // Changing scope returns sanitized target without mutating activeScope until commit
        state.recordPendingFromCommand("/eon", DEFAULT_CSV, true, false, connection);
        String next = state.peekChangedServerScope("Asgard", true, false);
        assertEquals("asgard", next);
        assertEquals("lobby", state.getActiveScope(true, false));
        state.commitServerProvidedScope(next);
        assertEquals("asgard", state.getActiveScope(true, false));
        assertFalse(state.isKeepingScopeDuringTransfer());
    }

    @Test
    void backendAToBTransferSavesAClearsCanSaveAndLeavesBFileUntouched()
    {
        StorageScopeState state = newState();
        Object connection = new Object();
        Map<String, String> disk = new HashMap<>();
        disk.put("backend_a", "placement-A-initial");
        disk.put("backend_b", "placement-B-intact");

        // Join Backend A and load its data
        assertTrue(state.onPreGameJoin(new Object(), connection, "backend_a", true, false));
        String[] loadedData = {disk.get(state.getActiveScope(true, false))};
        boolean[] canSave = {true};

        // Simulate user editing Backend A in memory before transfer
        loadedData[0] = "placement-A-updated";

        // MixinClientPlayNetworkHandler.onGameJoin sequence:
        // 1) DataManager.save() writes under Backend A and sets canSave = false
        if (canSave[0])
        {
            disk.put(state.getActiveScope(true, false), loadedData[0]);
            canSave[0] = false;
        }
        // 2) onPreGameJoin switches activeScope to Backend B
        assertTrue(state.onPreGameJoin(new Object(), connection, "backend_b", true, false));
        assertEquals("backend_b", state.getActiveScope(true, false));

        // 3) MaFgLib's subsequent onWorldLoadPre calls DataManager.save(), which is a no-op because canSave == false
        if (canSave[0])
        {
            disk.put(state.getActiveScope(true, false), loadedData[0]);
            canSave[0] = false;
        }

        // Verify Backend A saved cleanly and Backend B was NOT overwritten with Backend A's data
        assertEquals("placement-A-updated", disk.get("backend_a"));
        assertEquals("placement-B-intact", disk.get("backend_b"));
    }

    @Test
    void unscopedLoadedWorldCommandTransferToUnseenBackendDisablesUnscopedMigration()
    {
        StorageScopeState state = newState();
        Object connection = new Object();

        // Join unscoped backend A (no initialScope)
        assertTrue(state.onPreGameJoin(new Object(), connection, "", true, false));
        assertNull(state.getActiveScope(true, false));
        assertFalse(state.isUnscopedMigrationAllowed(true, false));

        // Command transfer from already-loaded unscoped world A to unseen backend B
        assertEquals("millennium", state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connection, true));
        assertTrue(state.onPreGameJoin(new Object(), connection, "", true, false));
        assertEquals("millennium", state.getActiveScope(true, false));
        assertFalse(state.isUnscopedMigrationAllowed(true, false));

        // Even if backend B then sends an authoritative UUID scope, must NOT clone unscoped A into B
        assertTrue(state.applyServerProvidedScope("11111111-2222-3333-4444-555555555555", true, false));
        assertEquals("11111111_2222_3333_4444_555555555555", state.getActiveScope(true, false));
        assertFalse(state.isUnscopedMigrationAllowed(true, false));

        // Fresh login directly onto a scoped backend DOES allow one-time unscoped migration
        state.onPostDisconnected();
        assertTrue(state.onPreGameJoin(new Object(), connection, "lobby", true, false, false));
        assertEquals("lobby", state.getActiveScope(true, false));
        assertTrue(state.isUnscopedMigrationAllowed(true, false));
    }

    @Test
    void unhintedSameConnectionGameJoinFromLoadedUnscopedWorldBlocksMigration()
    {
        AtomicLong clock = new AtomicLong(0L);
        StorageScopeState state = newState(clock);
        Object connection = new Object();

        // Initial unscoped join (fresh connection)
        assertTrue(state.onPreGameJoin(new Object(), connection, "", true, false, false));
        assertNull(state.getActiveScope(true, false));

        // Unhinted same-connection GameJoin while an unscoped world was loaded
        assertTrue(state.onPreGameJoin(new Object(), connection, "", true, false, true));
        assertTrue(state.applyServerProvidedScope("22222222-3333-4444-5555-666666666666", true, false));
        assertFalse(state.isUnscopedMigrationAllowed(true, false));

        // Expired pending command from loaded unscoped world also blocks migration
        state.onPostDisconnected();
        startUnscopedAndExpireCommand(state, clock, connection, 0L);
        assertTrue(state.onPreGameJoin(new Object(), connection, "", true, false, true));
        assertTrue(state.applyServerProvidedScope("33333333-4444-5555-6666-777777777777", true, false));
        assertFalse(state.isUnscopedMigrationAllowed(true, false));

        // Fresh connection (hadLoadedWorld=false) allows initial authoritative migration
        state.onPostDisconnected();
        assertRejoinAndServerScopeMigration(state, connection, "44444444-5555-6666-7777-888888888888", null, true);
    }

    @Test
    void expiredPendingCommandFromUnscopedWorldAcrossTempUnloadBlocksMigrationUntilDisconnectOrNewConnection()
    {
        AtomicLong clock = new AtomicLong(0L);
        StorageScopeState state = newState(clock);
        Object connA = new Object();
        Object connB = new Object();

        // Start on loaded unscoped world A, send transfer command, then unload temporarily and let 15s TTL expire
        assertTrue(state.onPreGameJoin(new Object(), connA, "", true, false, false));
        assertEquals("millennium", state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connA, true));
        state.onWorldLoadPost(false, conn -> conn == connA, "", true, false);
        clock.addAndGet(StorageScopeState.PENDING_SCOPE_TTL_NANOS + 1_000_000_000L);

        // Same connection joins unseen backend with hadLoadedWorld=false (world was unloaded during transfer)
        assertRejoinAndServerScopeMigration(state, connA, "55555555-6666-7777-8888-999999999999", null, false);

        // Different connection clears the unscoped-transfer latch and allows initial authoritative migration
        assertRejoinAndServerScopeMigration(state, connB, "66666666-7777-8888-9999-aaaaaaaaaaaa", null, true);

        // Disconnect also clears the latch cleanly
        startUnscopedAndExpireCommand(state, clock, connA, 1L);
        state.onPostDisconnected();
        assertRejoinAndServerScopeMigration(state, connA, "77777777-8888-9999-aaaa-bbbbbbbbbbbb", null, true);
    }

    @Test
    void ttlExpiryBeforeUnloadRetainsLatchOnlyWhileConnectionRemainsOpen()
    {
        AtomicLong clock = new AtomicLong(0L);
        StorageScopeState state = newState(clock);
        Object conn = new Object();

        // Start on loaded unscoped world, send command, let TTL expire BEFORE onWorldLoadPost(false)
        startUnscopedAndExpireCommand(state, clock, conn, 1_000_000_000L);
        state.onWorldLoadPost(false, c -> c == conn, "", true, false);

        // Connection was still open -> latch survives and blocks migration on rejoin + UUID packet
        assertRejoinAndServerScopeMigration(state, conn, "88888888-9999-aaaa-bbbb-cccccccccccc", null, false);

        // If connection is closed when onWorldLoadPost(false) runs after TTL expiry -> latch is cleared
        state.onPostDisconnected();
        startUnscopedAndExpireCommand(state, clock, conn, 1_000_000_000L);
        state.onWorldLoadPost(false, c -> false, "", true, false);

        assertRejoinAndServerScopeMigration(state, conn, "99999999-aaaa-bbbb-cccc-dddddddddddd", null, true);
    }

    @Test
    void duplicateJoinTokenReturnsFalseWhenScopingDisabledOrIntegratedServer()
    {
        StorageScopeState state = newState();
        Object conn = new Object();
        Object tokenDisabled = new Object();
        Object tokenIntegrated = new Object();

        assertTrue(state.onPreGameJoin(tokenDisabled, conn, "lobby", false, false, false));
        assertFalse(state.onPreGameJoin(tokenDisabled, conn, "lobby", false, false, false));

        assertTrue(state.onPreGameJoin(tokenIntegrated, conn, "lobby", true, true, false));
        assertFalse(state.onPreGameJoin(tokenIntegrated, conn, "lobby", true, true, false));

        // Disconnect clears join token history
        state.onPostDisconnected();
        assertTrue(state.onPreGameJoin(tokenIntegrated, conn, "lobby", true, true, false));
    }
}
