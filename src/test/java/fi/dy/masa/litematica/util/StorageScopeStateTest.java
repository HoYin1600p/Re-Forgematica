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
        StorageScopeState state = new StorageScopeState(clock::get);
        Object connection = new Object();

        state.onPreGameJoin(new Object(), connection, "lobby", true, false);
        assertEquals("lobby", state.getActiveScope(true, false));

        assertEquals("millennium", state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connection));
        assertTrue(state.isKeepingScopeDuringTransfer());

        clock.addAndGet(StorageScopeState.PENDING_SCOPE_TTL_NANOS - 1L);
        assertTrue(state.isKeepingScopeDuringTransfer());

        clock.addAndGet(1L);
        assertFalse(state.isKeepingScopeDuringTransfer());

        assertTrue(state.onPreGameJoin(new Object(), connection, "lobby", true, false));
        assertEquals("lobby", state.getActiveScope(true, false));
    }

    @Test
    void dimensionChangeClearsPendingScopeAndDoesNotPromoteIt()
    {
        AtomicLong clock = new AtomicLong(0L);
        StorageScopeState state = new StorageScopeState(clock::get);
        Object connection = new Object();

        state.onPreGameJoin(new Object(), connection, "lobby", true, false);
        assertEquals("millennium", state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connection));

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
        StorageScopeState state = new StorageScopeState(new AtomicLong(0L)::get);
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
        StorageScopeState state = new StorageScopeState(new AtomicLong(0L)::get);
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
        StorageScopeState state = new StorageScopeState(new AtomicLong(0L)::get);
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
        StorageScopeState state = new StorageScopeState(new AtomicLong(0L)::get);
        Object connection = new Object();

        state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connection);
        assertTrue(state.onPreGameJoin(new Object(), connection, "lobby", true, false));
        assertEquals("millennium", state.getActiveScope(true, false));

        // Seamless transfer with no pending command resets to initialScope (or null when blank)
        assertTrue(state.onPreGameJoin(new Object(), connection, "lobby", true, false));
        assertEquals("lobby", state.getActiveScope(true, false));

        assertTrue(state.onPreGameJoin(new Object(), connection, "", true, false));
        assertNull(state.getActiveScope(true, false));
    }

    @Test
    void integratedServerAndDisabledScopingIgnoreAllOperations()
    {
        StorageScopeState state = new StorageScopeState(new AtomicLong(0L)::get);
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
        StorageScopeState state = new StorageScopeState(clock::get);
        AtomicBoolean pendingConnOpen = new AtomicBoolean(true);
        Object pendingConnection = new Object();

        state.onPreGameJoin(new Object(), pendingConnection, "lobby", true, false);
        state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, pendingConnection);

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
        StorageScopeState state = new StorageScopeState(new AtomicLong(0L)::get);
        Object connection = new Object();

        state.onPreGameJoin(new Object(), connection, "lobby", true, false);
        state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connection);
        state.onPostDisconnected();

        assertNull(state.getActiveScope(true, false));
        assertFalse(state.isKeepingScopeDuringTransfer());
    }

    @Test
    void disconnectRetainsScopeOnlyWhenPendingValidAndConnectionOpen()
    {
        AtomicLong clock = new AtomicLong(0L);
        StorageScopeState state = new StorageScopeState(clock::get);
        Object connection = new Object();

        state.onPreGameJoin(new Object(), connection, "lobby", true, false);
        state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connection);
        state.onWorldLoadPost(false, true, "lobby", true, false);
        assertEquals("lobby", state.getActiveScope(true, false));
        assertTrue(state.isKeepingScopeDuringTransfer());

        state.onWorldLoadPost(false, false, "lobby", true, false);
        assertNull(state.getActiveScope(true, false));
        assertFalse(state.isKeepingScopeDuringTransfer());

        state.onPreGameJoin(new Object(), connection, "lobby", true, false);
        state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connection);
        clock.addAndGet(StorageScopeState.PENDING_SCOPE_TTL_NANOS);
        state.onWorldLoadPost(false, true, "lobby", true, false);
        assertNull(state.getActiveScope(true, false));
        assertFalse(state.isKeepingScopeDuringTransfer());
    }

    @Test
    void peekAndCommitServerProvidedScopePreservePendingOnNullAndClearOnMatchOrCommit()
    {
        StorageScopeState state = new StorageScopeState(new AtomicLong(0L)::get);
        Object connection = new Object();

        state.onPreGameJoin(new Object(), connection, "lobby", true, false);
        state.recordPendingFromCommand("/eon", DEFAULT_CSV, true, false, connection);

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
        StorageScopeState state = new StorageScopeState(new AtomicLong(0L)::get);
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
        StorageScopeState state = new StorageScopeState(new AtomicLong(0L)::get);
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
        StorageScopeState state = new StorageScopeState(clock::get);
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
        assertTrue(state.onPreGameJoin(new Object(), connection, "", true, false, false));
        state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connection, true);
        clock.addAndGet(StorageScopeState.PENDING_SCOPE_TTL_NANOS);
        assertTrue(state.onPreGameJoin(new Object(), connection, "", true, false, true));
        assertTrue(state.applyServerProvidedScope("33333333-4444-5555-6666-777777777777", true, false));
        assertFalse(state.isUnscopedMigrationAllowed(true, false));

        // Fresh connection (hadLoadedWorld=false) allows initial authoritative migration
        state.onPostDisconnected();
        assertTrue(state.onPreGameJoin(new Object(), connection, "", true, false, false));
        assertTrue(state.applyServerProvidedScope("44444444-5555-6666-7777-888888888888", true, false));
        assertTrue(state.isUnscopedMigrationAllowed(true, false));
    }

    @Test
    void expiredPendingCommandFromUnscopedWorldAcrossTempUnloadBlocksMigrationUntilDisconnectOrNewConnection()
    {
        AtomicLong clock = new AtomicLong(0L);
        StorageScopeState state = new StorageScopeState(clock::get);
        Object connA = new Object();
        Object connB = new Object();

        // Start on loaded unscoped world A, send transfer command, then unload temporarily and let 15s TTL expire
        assertTrue(state.onPreGameJoin(new Object(), connA, "", true, false, false));
        assertEquals("millennium", state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connA, true));
        state.onWorldLoadPost(false, conn -> conn == connA, "", true, false);
        clock.addAndGet(StorageScopeState.PENDING_SCOPE_TTL_NANOS + 1_000_000_000L);

        // Same connection joins unseen backend with hadLoadedWorld=false (world was unloaded during transfer)
        assertTrue(state.onPreGameJoin(new Object(), connA, "", true, false, false));
        assertTrue(state.applyServerProvidedScope("55555555-6666-7777-8888-999999999999", true, false));
        assertFalse(state.isUnscopedMigrationAllowed(true, false));

        // Different connection clears the unscoped-transfer latch and allows initial authoritative migration
        assertTrue(state.onPreGameJoin(new Object(), connB, "", true, false, false));
        assertTrue(state.applyServerProvidedScope("66666666-7777-8888-9999-aaaaaaaaaaaa", true, false));
        assertTrue(state.isUnscopedMigrationAllowed(true, false));

        // Disconnect also clears the latch cleanly
        state.onPreGameJoin(new Object(), connA, "", true, false, false);
        state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, connA, true);
        clock.addAndGet(StorageScopeState.PENDING_SCOPE_TTL_NANOS + 1L);
        state.onPostDisconnected();
        assertTrue(state.onPreGameJoin(new Object(), connA, "", true, false, false));
        assertTrue(state.applyServerProvidedScope("77777777-8888-9999-aaaa-bbbbbbbbbbbb", true, false));
        assertTrue(state.isUnscopedMigrationAllowed(true, false));
    }

    @Test
    void ttlExpiryBeforeUnloadRetainsLatchOnlyWhileConnectionRemainsOpen()
    {
        AtomicLong clock = new AtomicLong(0L);
        StorageScopeState state = new StorageScopeState(clock::get);
        Object conn = new Object();

        // Start on loaded unscoped world, send command, let TTL expire BEFORE onWorldLoadPost(false)
        assertTrue(state.onPreGameJoin(new Object(), conn, "", true, false, false));
        state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, conn, true);
        clock.addAndGet(StorageScopeState.PENDING_SCOPE_TTL_NANOS + 1_000_000_000L);
        state.onWorldLoadPost(false, c -> c == conn, "", true, false);

        // Connection was still open -> latch survives and blocks migration on rejoin + UUID packet
        assertTrue(state.onPreGameJoin(new Object(), conn, "", true, false, false));
        assertTrue(state.applyServerProvidedScope("88888888-9999-aaaa-bbbb-cccccccccccc", true, false));
        assertFalse(state.isUnscopedMigrationAllowed(true, false));

        // If connection is closed when onWorldLoadPost(false) runs after TTL expiry -> latch is cleared
        state.onPostDisconnected();
        assertTrue(state.onPreGameJoin(new Object(), conn, "", true, false, false));
        state.recordPendingFromCommand("/millennium", DEFAULT_CSV, true, false, conn, true);
        clock.addAndGet(StorageScopeState.PENDING_SCOPE_TTL_NANOS + 1_000_000_000L);
        state.onWorldLoadPost(false, c -> false, "", true, false);

        assertTrue(state.onPreGameJoin(new Object(), conn, "", true, false, false));
        assertTrue(state.applyServerProvidedScope("99999999-aaaa-bbbb-cccc-dddddddddddd", true, false));
        assertTrue(state.isUnscopedMigrationAllowed(true, false));
    }

    @Test
    void duplicateJoinTokenReturnsFalseWhenScopingDisabledOrIntegratedServer()
    {
        StorageScopeState state = new StorageScopeState(new AtomicLong(0L)::get);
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
