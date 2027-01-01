package fi.dy.masa.litematica.data;

import fi.dy.masa.litematica.util.StorageScopeState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StorageFileMigrationTest
{
    private static final String UUID_OLDER = "11111111_2222_3333_4444_555555555555";
    private static final String UUID_NEWER = "aaaaaaaa_bbbb_cccc_dddd_eeeeeeeeeeee";

    @TempDir
    Path tempDir;

    @Test
    void multiplayerMigrationCopiesGlobalAndDimensionsOnceAndDoesNotCloneToSecondBackend() throws IOException
    {
        String world = "play_example_com";
        Path globalSrc = tempDir.resolve("forgematica_" + world + ".json");
        Path overworldSrc = tempDir.resolve("forgematica_" + world + "_dim_minecraft_overworld.json");
        Path netherSrc = tempDir.resolve("forgematica_" + world + "_dim_minecraft_the_nether.json");

        Files.writeString(globalSrc, "{\"global\":true}", StandardCharsets.UTF_8);
        Files.writeString(overworldSrc, "{\"dim\":\"overworld\"}", StandardCharsets.UTF_8);
        Files.writeString(netherSrc, "{\"dim\":\"nether\"}", StandardCharsets.UTF_8);

        List<String> infos = new ArrayList<>();
        List<String> warns = new ArrayList<>();

        StorageScopeFileResolver.migrateUnscopedToFirstBackendIfNeeded(tempDir, world, "lobby", infos::add, warns::add);

        assertTrue(warns.isEmpty(), "Unexpected warnings: " + warns);
        assertEquals("{\"global\":true}", Files.readString(tempDir.resolve("forgematica_" + world + "_server_lobby.json")));
        assertEquals("{\"dim\":\"overworld\"}", Files.readString(tempDir.resolve("forgematica_" + world + "_server_lobby_dim_minecraft_overworld.json")));
        assertEquals("{\"dim\":\"nether\"}", Files.readString(tempDir.resolve("forgematica_" + world + "_server_lobby_dim_minecraft_the_nether.json")));

        assertTrue(Files.exists(globalSrc));
        assertTrue(Files.exists(overworldSrc));
        assertTrue(Files.exists(netherSrc));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_migrated_mp_" + world)));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_migrating_mp_" + world)));

        // Second backend must NOT receive cloned unscoped files
        StorageScopeFileResolver.migrateUnscopedToFirstBackendIfNeeded(tempDir, world, "millennium", infos::add, warns::add);
        assertFalse(Files.exists(tempDir.resolve("forgematica_" + world + "_server_millennium.json")));
        assertFalse(Files.exists(tempDir.resolve("forgematica_" + world + "_server_millennium_dim_minecraft_overworld.json")));
        assertFalse(Files.exists(tempDir.resolve("forgematica_" + world + "_server_millennium_dim_minecraft_the_nether.json")));
    }

    @Test
    void multiplayerMigrationPartialFailureRetainsInProgressMarkerBlocksSecondBackendAndRetries() throws IOException
    {
        String world = "proxy_world";
        Path globalSrc = tempDir.resolve("forgematica_" + world + ".json");
        Path netherSrc = tempDir.resolve("forgematica_" + world + "_dim_minecraft_the_nether.json");
        Files.writeString(globalSrc, "{\"global\":true}", StandardCharsets.UTF_8);
        Files.writeString(netherSrc, "{\"dim\":\"nether\"}", StandardCharsets.UTF_8);

        // Place a non-empty directory at the nether target so atomic move fails deterministically
        Path blockingDir = tempDir.resolve("forgematica_" + world + "_server_lobby_dim_minecraft_the_nether.json");
        Files.createDirectories(blockingDir);
        Files.writeString(blockingDir.resolve("blocker.txt"), "busy", StandardCharsets.UTF_8);

        List<String> infos = new ArrayList<>();
        List<String> warns = new ArrayList<>();

        StorageScopeFileResolver.migrateUnscopedToFirstBackendIfNeeded(tempDir, world, "lobby", infos::add, warns::add);

        assertFalse(warns.isEmpty(), "Expected warning on partial migration failure");
        assertTrue(Files.exists(tempDir.resolve(".forgematica_migrating_mp_" + world)));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_migrated_mp_" + world)));
        assertEquals("{\"global\":true}", Files.readString(tempDir.resolve("forgematica_" + world + "_server_lobby.json")));

        // While migration for 'lobby' is incomplete, joining 'millennium' must NOT clone unscoped files
        StorageScopeFileResolver.migrateUnscopedToFirstBackendIfNeeded(tempDir, world, "millennium", infos::add, warns::add);
        assertFalse(Files.exists(tempDir.resolve("forgematica_" + world + "_server_millennium.json")));
        assertFalse(Files.exists(tempDir.resolve("forgematica_" + world + "_server_millennium_dim_minecraft_the_nether.json")));

        // Remove blocker and retry for 'lobby' -> completes and promotes marker
        Files.delete(blockingDir.resolve("blocker.txt"));
        Files.delete(blockingDir);
        StorageScopeFileResolver.migrateUnscopedToFirstBackendIfNeeded(tempDir, world, "lobby", infos::add, warns::add);

        assertEquals("{\"dim\":\"nether\"}", Files.readString(blockingDir));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_migrated_mp_" + world)));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_migrating_mp_" + world)));
    }

    @Test
    void legacyNonAsciiScopedFilesMigrateNonDestructivelyToHashedScope() throws IOException
    {
        String world = "unicode_proxy";
        String legacyScope = "__";
        String hashedScope = "__1234abcd";

        Path legacyGlobal = tempDir.resolve("forgematica_" + world + "_server_" + legacyScope + ".json");
        Path legacyDim = tempDir.resolve("forgematica_" + world + "_server_" + legacyScope + "_dim_minecraft_overworld.json");
        Files.writeString(legacyGlobal, "{\"legacy\":\"global\"}", StandardCharsets.UTF_8);
        Files.writeString(legacyDim, "{\"legacy\":\"ow\"}", StandardCharsets.UTF_8);

        List<String> infos = new ArrayList<>();
        List<String> warns = new ArrayList<>();

        StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                tempDir, world, legacyScope, hashedScope, infos::add, warns::add);

        assertTrue(warns.isEmpty(), "Unexpected warnings: " + warns);
        assertEquals("{\"legacy\":\"global\"}",
                Files.readString(tempDir.resolve("forgematica_" + world + "_server_" + hashedScope + ".json")));
        assertEquals("{\"legacy\":\"ow\"}",
                Files.readString(tempDir.resolve("forgematica_" + world + "_server_" + hashedScope + "_dim_minecraft_overworld.json")));
        assertTrue(Files.exists(legacyGlobal));
        assertTrue(Files.exists(legacyDim));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_migrated_legacy_" + world + "_" + hashedScope)));
    }

    @Test
    void singleplayerRecoverySelectsNewestValidUuidGroupBacksUpOlderUnscopedAndRunsOnce() throws IOException
    {
        String world = "my_singleplayer_world";
        Path unscopedGlobal = tempDir.resolve("forgematica_" + world + ".json");
        Path unscopedOverworld = tempDir.resolve("forgematica_" + world + "_dim_minecraft_overworld.json");

        Files.writeString(unscopedGlobal, "{\"version\":\"old-unscoped-global\"}", StandardCharsets.UTF_8);
        Files.writeString(unscopedOverworld, "{\"version\":\"old-unscoped-ow\"}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(unscopedGlobal, FileTime.from(Instant.parse("2025-01-01T00:00:00Z")));
        Files.setLastModifiedTime(unscopedOverworld, FileTime.from(Instant.parse("2025-01-01T00:00:00Z")));

        // Older candidate UUID scope group
        Path olderGlobal = tempDir.resolve("forgematica_" + world + "_server_" + UUID_OLDER + ".json");
        Path olderOverworld = tempDir.resolve("forgematica_" + world + "_server_" + UUID_OLDER + "_dim_minecraft_overworld.json");
        Files.writeString(olderGlobal, "{\"version\":\"older-scope-global\"}", StandardCharsets.UTF_8);
        Files.writeString(olderOverworld, "{\"version\":\"older-scope-ow\"}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(olderGlobal, FileTime.from(Instant.parse("2025-02-01T00:00:00Z")));
        Files.setLastModifiedTime(olderOverworld, FileTime.from(Instant.parse("2025-02-01T00:00:00Z")));

        // Newer coherent candidate UUID scope group (includes nether dim too)
        Path newerGlobal = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + ".json");
        Path newerOverworld = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + "_dim_minecraft_overworld.json");
        Path newerNether = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + "_dim_minecraft_the_nether.json");
        Files.writeString(newerGlobal, "{\"version\":\"newer-scope-global\"}", StandardCharsets.UTF_8);
        Files.writeString(newerOverworld, "{\"version\":\"newer-scope-ow\"}", StandardCharsets.UTF_8);
        Files.writeString(newerNether, "{\"version\":\"newer-scope-nether\"}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(newerGlobal, FileTime.from(Instant.parse("2025-03-01T00:00:00Z")));
        Files.setLastModifiedTime(newerOverworld, FileTime.from(Instant.parse("2025-03-01T00:00:00Z")));
        Files.setLastModifiedTime(newerNether, FileTime.from(Instant.parse("2025-03-01T00:00:00Z")));

        List<String> infos = new ArrayList<>();
        List<String> warns = new ArrayList<>();

        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, infos::add, warns::add);

        List<String> multiCandidateWarns = warns.stream()
                .filter(w -> w.contains("Multiple scoped storage groups"))
                .toList();
        assertEquals(1, multiCandidateWarns.size(), "Expected a single warning about multiple candidate scopes, got: " + warns);
        assertTrue(multiCandidateWarns.get(0).contains(UUID_NEWER), "Warning should name chosen scope: " + multiCandidateWarns.get(0));
        assertTrue(multiCandidateWarns.get(0).contains(UUID_OLDER), "Warning should name other candidate scope: " + multiCandidateWarns.get(0));
        assertTrue(warns.stream().anyMatch(w -> w.contains(".pre-recovery.bak")), "Expected backup warnings, got: " + warns);

        assertEquals("{\"version\":\"newer-scope-global\"}", Files.readString(unscopedGlobal));
        assertEquals("{\"version\":\"newer-scope-ow\"}", Files.readString(unscopedOverworld));
        assertEquals("{\"version\":\"newer-scope-nether\"}", Files.readString(tempDir.resolve("forgematica_" + world + "_dim_minecraft_the_nether.json")));

        assertEquals("{\"version\":\"old-unscoped-global\"}",
                Files.readString(tempDir.resolve("forgematica_" + world + ".json.pre-recovery.bak")));
        assertEquals("{\"version\":\"old-unscoped-ow\"}",
                Files.readString(tempDir.resolve("forgematica_" + world + "_dim_minecraft_overworld.json.pre-recovery.bak")));

        assertTrue(Files.exists(newerGlobal));
        assertTrue(Files.exists(newerOverworld));
        assertTrue(Files.exists(newerNether));
        assertTrue(Files.exists(olderGlobal));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));

        // Re-running after marker exists must NOT overwrite newer manual edits
        Files.writeString(unscopedGlobal, "{\"version\":\"user-edited-after-recovery\"}", StandardCharsets.UTF_8);
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, infos::add, warns::add);
        assertEquals("{\"version\":\"user-edited-after-recovery\"}", Files.readString(unscopedGlobal));
    }

    @Test
    void singleplayerRecoveryIgnoresUnrelatedCustomWorldNamesAndReadsKnownLocalScopes() throws IOException
    {
        // A world named "base_server_test" must NOT contaminate recovery for world "base"
        Path unrelated = tempDir.resolve("forgematica_base_server_test.json");
        Files.writeString(unrelated, "{\"world\":\"unrelated\"}", StandardCharsets.UTF_8);

        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, "base", s -> {}, s -> {});
        assertFalse(Files.exists(tempDir.resolve("forgematica_base.json")));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_recovered_sp_base")));

        // Explicitly known local scope (including _dim_ inside custom name) recovers cleanly
        Path configDir = tempDir.resolve("config");
        Files.createDirectories(configDir);
        Files.writeString(
                configDir.resolve("forgematica-server.properties"),
                "serverStorageScopeName=my_dim_hub\n",
                StandardCharsets.UTF_8);
        Set<String> knownScopes = StorageScopeFileResolver.readKnownLocalScopes(configDir);
        assertTrue(knownScopes.contains("my_dim_hub"));

        Path customGlobal = tempDir.resolve("forgematica_base_server_my_dim_hub.json");
        Path customDim = tempDir.resolve("forgematica_base_server_my_dim_hub_dim_minecraft_overworld.json");
        Files.writeString(customGlobal, "{\"custom\":\"global\"}", StandardCharsets.UTF_8);
        Files.writeString(customDim, "{\"custom\":\"ow\"}", StandardCharsets.UTF_8);

        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, "base", knownScopes, s -> {}, s -> {});
        assertEquals("{\"custom\":\"global\"}", Files.readString(tempDir.resolve("forgematica_base.json")));
        assertEquals("{\"custom\":\"ow\"}", Files.readString(tempDir.resolve("forgematica_base_dim_minecraft_overworld.json")));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_recovered_sp_base")));
    }

    @Test
    void singleplayerRecoverySkipsCorruptAndEmptyNewerCandidateInFavorOfOlderValidUuidGroup() throws IOException
    {
        String world = "corrupt_test";
        Path olderValidGlobal = tempDir.resolve("forgematica_" + world + "_server_" + UUID_OLDER + ".json");
        Path olderValidDim = tempDir.resolve("forgematica_" + world + "_server_" + UUID_OLDER + "_dim_minecraft_overworld.json");
        Files.writeString(olderValidGlobal, "{\"valid\":true}", StandardCharsets.UTF_8);
        Files.writeString(olderValidDim, "{\"valid\":\"ow\"}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(olderValidGlobal, FileTime.from(Instant.parse("2025-01-01T00:00:00Z")));
        Files.setLastModifiedTime(olderValidDim, FileTime.from(Instant.parse("2025-01-01T00:00:00Z")));

        Path newerCorrupt = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + ".json");
        Path newerEmpty = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + "_dim_minecraft_overworld.json");
        Files.writeString(newerCorrupt, "{not valid json", StandardCharsets.UTF_8);
        Files.writeString(newerEmpty, "", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(newerCorrupt, FileTime.from(Instant.parse("2025-05-01T00:00:00Z")));
        Files.setLastModifiedTime(newerEmpty, FileTime.from(Instant.parse("2025-05-01T00:00:00Z")));

        List<String> warns = new ArrayList<>();
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, warns::add);

        assertEquals(2, warns.size(), "Expected warnings for both corrupt and empty candidates: " + warns);
        assertEquals("{\"valid\":true}", Files.readString(tempDir.resolve("forgematica_" + world + ".json")));
        assertEquals("{\"valid\":\"ow\"}", Files.readString(tempDir.resolve("forgematica_" + world + "_dim_minecraft_overworld.json")));
    }

    @Test
    void singleplayerRecoveryPartialFailureSkipsMarkerAndRetries() throws IOException
    {
        String world = "retry_sp";
        Path scopedGlobal = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + ".json");
        Path scopedDim = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + "_dim_minecraft_overworld.json");
        Files.writeString(scopedGlobal, "{\"sp\":\"global\"}", StandardCharsets.UTF_8);
        Files.writeString(scopedDim, "{\"sp\":\"ow\"}", StandardCharsets.UTF_8);

        Path blockingDir = tempDir.resolve("forgematica_" + world + "_dim_minecraft_overworld.json");
        Files.createDirectories(blockingDir);
        Files.writeString(blockingDir.resolve("blocker.txt"), "busy", StandardCharsets.UTF_8);

        List<String> warns = new ArrayList<>();
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, warns::add);

        assertFalse(warns.isEmpty(), "Expected warning on SP recovery failure");
        assertFalse(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));

        // Remove blocker and retry -> succeeds and writes marker
        Files.delete(blockingDir.resolve("blocker.txt"));
        Files.delete(blockingDir);
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, warns::add);

        assertEquals("{\"sp\":\"ow\"}", Files.readString(blockingDir));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
    }

    @Test
    void singleplayerRecoveryHandlesRegexMetacharactersAndPreservesNewerUnscopedWithoutBackup() throws IOException
    {
        for (String world : List.of("play.example.com", "world[1]"))
        {
            Path unscoped = tempDir.resolve("forgematica_" + world + ".json");
            Path scoped = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + ".json");
            Files.writeString(unscoped, "{\"newer\":\"unscoped\"}", StandardCharsets.UTF_8);
            Files.writeString(scoped, "{\"older\":\"scoped\"}", StandardCharsets.UTF_8);
            Files.setLastModifiedTime(scoped, FileTime.from(Instant.parse("2025-01-01T00:00:00Z")));
            Files.setLastModifiedTime(unscoped, FileTime.from(Instant.parse("2025-06-01T00:00:00Z")));

            StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, s -> {});

            assertEquals("{\"newer\":\"unscoped\"}", Files.readString(unscoped));
            assertFalse(Files.exists(tempDir.resolve("forgematica_" + world + ".json.pre-recovery.bak")));
            assertTrue(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
        }
    }

    @Test
    void migrationDoesNotWriteMarkerWhenNoMatchingFilesExist() throws IOException
    {
        String world = "empty_world";
        StorageScopeFileResolver.migrateUnscopedToFirstBackendIfNeeded(tempDir, world, "lobby", s -> {}, s -> {});
        assertFalse(Files.exists(tempDir.resolve(".forgematica_migrated_mp_" + world)));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_migrating_mp_" + world)));

        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, s -> {});
        assertFalse(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
    }

    @Test
    void singleplayerRecoverySupportsModdedDimensionsAndRejectsTraversalTails() throws IOException
    {
        String world = "modded_sp";
        Path sky = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + "_dim_example_sky-islands.json");
        Path dotted = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + "_dim_my.mod_dim.1.json");
        Path fallback = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + "_dim___fallback.json");
        Path traversal = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + "_dim_bad..dim.json");

        Files.writeString(sky, "{\"dim\":\"sky\"}", StandardCharsets.UTF_8);
        Files.writeString(dotted, "{\"dim\":\"dotted\"}", StandardCharsets.UTF_8);
        Files.writeString(fallback, "{\"dim\":\"fallback\"}", StandardCharsets.UTF_8);
        Files.writeString(traversal, "{\"dim\":\"bad\"}", StandardCharsets.UTF_8);

        List<String> warns = new ArrayList<>();
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, warns::add);

        assertEquals("{\"dim\":\"sky\"}", Files.readString(tempDir.resolve("forgematica_" + world + "_dim_example_sky-islands.json")));
        assertEquals("{\"dim\":\"dotted\"}", Files.readString(tempDir.resolve("forgematica_" + world + "_dim_my.mod_dim.1.json")));
        assertEquals("{\"dim\":\"fallback\"}", Files.readString(tempDir.resolve("forgematica_" + world + "_dim___fallback.json")));
        assertFalse(Files.exists(tempDir.resolve("forgematica_" + world + "_dim_bad..dim.json")));
        assertTrue(warns.stream().anyMatch(w -> w.contains("bad..dim")), "Expected warning for unparseable tail: " + warns);
    }

    @Test
    void legacyNonAsciiClaimMarkerPreventsSecondDistinctAliasFromDuplicating() throws IOException
    {
        String world = "unicode_claim";
        String legacyScope = "__";
        String firstHashed = StorageScopeState.sanitizeScopeName("世界");
        String secondHashed = StorageScopeState.sanitizeScopeName("東京");

        Path legacyGlobal = tempDir.resolve("forgematica_" + world + "_server_" + legacyScope + ".json");
        Files.writeString(legacyGlobal, "{\"alias\":\"first\"}", StandardCharsets.UTF_8);

        List<String> warns = new ArrayList<>();
        StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                tempDir, world, legacyScope, firstHashed, s -> {}, warns::add);
        assertEquals("{\"alias\":\"first\"}",
                Files.readString(tempDir.resolve("forgematica_" + world + "_server_" + firstHashed + ".json")));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_claimed_legacy_" + world + "_" + legacyScope)));

        // Distinct non-ASCII alias sharing legacy "__" must NOT duplicate the claimed legacy file
        StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                tempDir, world, legacyScope, secondHashed, s -> {}, warns::add);
        assertFalse(Files.exists(tempDir.resolve("forgematica_" + world + "_server_" + secondHashed + ".json")));
        assertTrue(warns.stream().anyMatch(w -> w.contains(firstHashed) && w.contains(secondHashed)),
                "Expected warning naming claiming scope and refused scope: " + warns);
    }

    @Test
    void singleplayerRecoveryMatchesLegacyNonAsciiScopeFromUtf8AndLatin1Properties() throws IOException
    {
        // UTF-8 properties with non-ASCII scope "東京" -> legacy "__"
        Path utf8Config = tempDir.resolve("config_utf8");
        Files.createDirectories(utf8Config);
        Files.writeString(
                utf8Config.resolve("forgematica-server.properties"),
                "serverStorageScopeName=東京\n",
                StandardCharsets.UTF_8);
        Set<String> utf8Scopes = StorageScopeFileResolver.readKnownLocalScopes(utf8Config);
        assertTrue(utf8Scopes.contains("__"));
        assertTrue(utf8Scopes.contains(StorageScopeState.sanitizeScopeName("東京")));

        Path utf8LegacyFile = tempDir.resolve("forgematica_u8world_server___.json");
        Files.writeString(utf8LegacyFile, "{\"src\":\"utf8\"}", StandardCharsets.UTF_8);
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, "u8world", utf8Scopes, s -> {}, s -> {});
        assertEquals("{\"src\":\"utf8\"}", Files.readString(tempDir.resolve("forgematica_u8world.json")));

        // Raw ISO-8859-1 Latin-1 properties with "café" -> legacy "caf_"
        Path latin1Config = tempDir.resolve("config_latin1");
        Files.createDirectories(latin1Config);
        Files.write(
                latin1Config.resolve("forgematica-server.properties"),
                "serverStorageScopeName=caf\u00e9\n".getBytes(StandardCharsets.ISO_8859_1));
        Set<String> latin1Scopes = StorageScopeFileResolver.readKnownLocalScopes(latin1Config);
        assertTrue(latin1Scopes.contains("caf_"));
        assertTrue(latin1Scopes.contains(StorageScopeState.sanitizeScopeName("café")));

        Path latin1LegacyFile = tempDir.resolve("forgematica_l1world_server_caf_.json");
        Files.writeString(latin1LegacyFile, "{\"src\":\"latin1\"}", StandardCharsets.UTF_8);
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, "l1world", latin1Scopes, s -> {}, s -> {});
        assertEquals("{\"src\":\"latin1\"}", Files.readString(tempDir.resolve("forgematica_l1world.json")));
    }

    @Test
    void singleplayerRecoveryRefusesOverwriteWhenPreRecoveryBackupIsNonRegularDirectory() throws IOException
    {
        String world = "bad_backup_sp";
        Path scoped = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + ".json");
        Path unscoped = tempDir.resolve("forgematica_" + world + ".json");
        Files.writeString(scoped, "{\"version\":\"scoped\"}", StandardCharsets.UTF_8);
        Files.writeString(unscoped, "{\"version\":\"old\"}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(unscoped, FileTime.from(Instant.parse("2025-01-01T00:00:00Z")));
        Files.setLastModifiedTime(scoped, FileTime.from(Instant.parse("2025-05-01T00:00:00Z")));

        // Create a directory where .pre-recovery.bak would be written
        Path badBackup = tempDir.resolve("forgematica_" + world + ".json.pre-recovery.bak");
        Files.createDirectories(badBackup);

        List<String> warns = new ArrayList<>();
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, warns::add);

        assertEquals("{\"version\":\"old\"}", Files.readString(unscoped));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_recovering_sp_" + world)));
        assertTrue(warns.stream().anyMatch(w -> w.contains("not a regular file")), "Expected backup warning: " + warns);
    }

    @Test
    void singleplayerRecoveryRetriesRecordedFailedTargetEvenAfterNewerDefaultFileExists() throws IOException
    {
        String world = "retry_default_sp";
        Path scoped = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + ".json");
        Files.writeString(scoped, "{\"version\":\"recovered\"}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(scoped, FileTime.from(Instant.parse("2025-02-01T00:00:00Z")));

        // Block target with non-empty directory on first attempt
        Path target = tempDir.resolve("forgematica_" + world + ".json");
        Files.createDirectories(target);
        Files.writeString(target.resolve("blocker.txt"), "busy", StandardCharsets.UTF_8);

        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, s -> {});
        Path recoveringMarker = tempDir.resolve(".forgematica_recovering_sp_" + world);
        assertTrue(Files.exists(recoveringMarker));
        assertTrue(Files.readString(recoveringMarker).contains("failedTargets=forgematica_" + world + ".json"));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));

        // Replace blocker with a newer default JSON file (simulating a save before retry)
        Files.delete(target.resolve("blocker.txt"));
        Files.delete(target);
        Files.writeString(target, "{\"version\":\"default-before-retry\"}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(target, FileTime.from(Instant.parse("2025-06-01T00:00:00Z")));

        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, s -> {});

        assertEquals("{\"version\":\"recovered\"}", Files.readString(target));
        assertEquals("{\"version\":\"default-before-retry\"}",
                Files.readString(tempDir.resolve("forgematica_" + world + ".json.pre-recovery.bak")));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
        assertFalse(Files.exists(recoveringMarker));
    }

    @Test
    void validateJsonFromReaderDistinguishesIoErrorFromCharacterCodingException()
    {
        Reader ioErrorReader = new Reader()
        {
            @Override
            public int read(char[] cbuf, int off, int len) throws IOException
            {
                throw new IOException("simulated read failure");
            }

            @Override
            public void close()
            {
            }
        };
        assertEquals(StorageScopeFileResolver.JsonValidationResult.IO_ERROR,
                StorageScopeFileResolver.validateJsonFromReader(ioErrorReader));

        Reader codingErrorReader = new Reader()
        {
            @Override
            public int read(char[] cbuf, int off, int len) throws IOException
            {
                throw new MalformedInputException(1);
            }

            @Override
            public void close()
            {
            }
        };
        assertEquals(StorageScopeFileResolver.JsonValidationResult.INVALID_SYNTAX_OR_EMPTY,
                StorageScopeFileResolver.validateJsonFromReader(codingErrorReader));
    }

    @Test
    void stalePreRecoveryBackupCreatesTimestampedBackupPreservingNewerUserContent() throws IOException
    {
        String world = "stale_backup_sp";
        Path scoped = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + ".json");
        Path target = tempDir.resolve("forgematica_" + world + ".json");
        Path staleBackup = tempDir.resolve("forgematica_" + world + ".json.pre-recovery.bak");

        Files.writeString(scoped, "{\"version\":\"from-scoped\"}", StandardCharsets.UTF_8);
        Files.writeString(target, "{\"version\":\"newer-user-content\"}", StandardCharsets.UTF_8);
        Files.writeString(staleBackup, "{\"version\":\"very-old-backup\"}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(target, FileTime.from(Instant.parse("2025-01-01T00:00:00Z")));
        Files.setLastModifiedTime(scoped, FileTime.from(Instant.parse("2025-05-01T00:00:00Z")));

        List<String> warns = new ArrayList<>();
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, warns::add);

        assertEquals("{\"version\":\"from-scoped\"}", Files.readString(target));
        assertEquals("{\"version\":\"very-old-backup\"}", Files.readString(staleBackup));

        List<Path> uniqueBackups;
        try (Stream<Path> entries = Files.list(tempDir))
        {
            uniqueBackups = entries
                    .filter(p -> p.getFileName().toString().startsWith("forgematica_" + world + ".json.pre-recovery-"))
                    .toList();
        }
        assertEquals(1, uniqueBackups.size(), "Expected unique timestamped backup file");
        assertEquals("{\"version\":\"newer-user-content\"}", Files.readString(uniqueBackups.get(0)));
        assertTrue(warns.stream().anyMatch(w -> w.contains("pre-recovery-")), "Expected warning naming new backup: " + warns);
    }

    @Test
    void malformedEmptyAndNonRegularLegacyClaimMarkersFailClosed() throws IOException
    {
        String world = "claim_fail_closed";
        String legacyScope = "__";
        String hashedScope = StorageScopeState.sanitizeScopeName("世界");
        Files.writeString(tempDir.resolve("forgematica_" + world + "_server_" + legacyScope + ".json"),
                "{\"legacy\":true}", StandardCharsets.UTF_8);

        Path claimMarker = tempDir.resolve(".forgematica_claimed_legacy_" + world + "_" + legacyScope);

        // 1) Empty claim marker -> fail closed
        Files.writeString(claimMarker, "", StandardCharsets.UTF_8);
        StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                tempDir, world, legacyScope, hashedScope, s -> {}, s -> {});
        assertFalse(Files.exists(tempDir.resolve("forgematica_" + world + "_server_" + hashedScope + ".json")));

        // 2) Malformed claim marker (no claimed_by key) -> fail closed
        Files.writeString(claimMarker, "garbage=123\n", StandardCharsets.UTF_8);
        StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                tempDir, world, legacyScope, hashedScope, s -> {}, s -> {});
        assertFalse(Files.exists(tempDir.resolve("forgematica_" + world + "_server_" + hashedScope + ".json")));

        // 3) Non-regular directory claim marker -> fail closed
        Files.delete(claimMarker);
        Files.createDirectories(claimMarker);
        StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                tempDir, world, legacyScope, hashedScope, s -> {}, s -> {});
        assertFalse(Files.exists(tempDir.resolve("forgematica_" + world + "_server_" + hashedScope + ".json")));
    }

    @Test
    void mpAndLegacyMigrationsRetryFailedTargetsOverNewerDefaultFileWithBackup() throws IOException
    {
        // MP migration failedTargets retry
        String mpWorld = "mp_retry_backup";
        Path mpSrc = tempDir.resolve("forgematica_" + mpWorld + ".json");
        Path mpTarget = tempDir.resolve("forgematica_" + mpWorld + "_server_lobby.json");
        Files.writeString(mpSrc, "{\"mp\":\"migrated\"}", StandardCharsets.UTF_8);

        Files.createDirectories(mpTarget);
        Files.writeString(mpTarget.resolve("blocker.txt"), "busy", StandardCharsets.UTF_8);
        StorageScopeFileResolver.migrateUnscopedToFirstBackendIfNeeded(tempDir, mpWorld, "lobby", s -> {}, s -> {});
        assertTrue(Files.exists(tempDir.resolve(".forgematica_migrating_mp_" + mpWorld)));

        Files.delete(mpTarget.resolve("blocker.txt"));
        Files.delete(mpTarget);
        Files.writeString(mpTarget, "{\"mp\":\"default-saved\"}", StandardCharsets.UTF_8);
        StorageScopeFileResolver.migrateUnscopedToFirstBackendIfNeeded(tempDir, mpWorld, "lobby", s -> {}, s -> {});

        assertEquals("{\"mp\":\"migrated\"}", Files.readString(mpTarget));
        assertEquals("{\"mp\":\"default-saved\"}",
                Files.readString(tempDir.resolve("forgematica_" + mpWorld + "_server_lobby.json.pre-recovery.bak")));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_migrated_mp_" + mpWorld)));

        // Legacy non-ASCII migration failedTargets retry
        String legWorld = "leg_retry_backup";
        String legacyScope = "__";
        String hashedScope = StorageScopeState.sanitizeScopeName("世界");
        Path legSrc = tempDir.resolve("forgematica_" + legWorld + "_server_" + legacyScope + ".json");
        Path legTarget = tempDir.resolve("forgematica_" + legWorld + "_server_" + hashedScope + ".json");
        Files.writeString(legSrc, "{\"leg\":\"migrated\"}", StandardCharsets.UTF_8);

        Files.createDirectories(legTarget);
        Files.writeString(legTarget.resolve("blocker.txt"), "busy", StandardCharsets.UTF_8);
        StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                tempDir, legWorld, legacyScope, hashedScope, s -> {}, s -> {});
        assertTrue(Files.exists(tempDir.resolve(".forgematica_migrating_legacy_" + legWorld + "_" + hashedScope)));

        Files.delete(legTarget.resolve("blocker.txt"));
        Files.delete(legTarget);
        Files.writeString(legTarget, "{\"leg\":\"default-saved\"}", StandardCharsets.UTF_8);
        StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                tempDir, legWorld, legacyScope, hashedScope, s -> {}, s -> {});

        assertEquals("{\"leg\":\"migrated\"}", Files.readString(legTarget));
        assertEquals("{\"leg\":\"default-saved\"}",
                Files.readString(tempDir.resolve("forgematica_" + legWorld + "_server_" + hashedScope + ".json.pre-recovery.bak")));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_migrated_legacy_" + legWorld + "_" + hashedScope)));
    }

    @Test
    void spDiscoveryIoErrorCopiesNothingRecordsBothTargetsAndRecoversBothOnRetry() throws IOException
    {
        String world = "sp_discovery_io";
        Path scopedGlobal = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + ".json");
        Path scopedOw = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + "_dim_minecraft_overworld.json");
        Files.writeString(scopedGlobal, "{\"sp\":\"global\"}", StandardCharsets.UTF_8);
        Files.writeString(scopedOw, "{\"sp\":\"ow\"}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(scopedGlobal, FileTime.from(Instant.parse("2025-02-01T00:00:00Z")));
        Files.setLastModifiedTime(scopedOw, FileTime.from(Instant.parse("2025-02-01T00:00:00Z")));

        // Pass 1: transient IO_ERROR on global candidate, readable overworld sibling
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(
                tempDir,
                world,
                Set.of(),
                p -> p.equals(scopedGlobal)
                        ? StorageScopeFileResolver.JsonValidationResult.IO_ERROR
                        : StorageScopeFileResolver.JsonValidationResult.VALID,
                s -> {},
                s -> {});

        Path targetGlobal = tempDir.resolve("forgematica_" + world + ".json");
        Path targetOw = tempDir.resolve("forgematica_" + world + "_dim_minecraft_overworld.json");
        Path recoveringMarker = tempDir.resolve(".forgematica_recovering_sp_" + world);

        assertFalse(Files.exists(targetGlobal));
        assertFalse(Files.exists(targetOw));
        assertTrue(Files.exists(recoveringMarker));
        String markerText = Files.readString(recoveringMarker);
        assertTrue(markerText.contains("forgematica_" + world + ".json"), markerText);
        assertTrue(markerText.contains("forgematica_" + world + "_dim_minecraft_overworld.json"), markerText);

        // Simulate newer default saves written before retry
        Files.writeString(targetGlobal, "{\"default\":\"global\"}", StandardCharsets.UTF_8);
        Files.writeString(targetOw, "{\"default\":\"ow\"}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(targetGlobal, FileTime.from(Instant.parse("2025-06-01T00:00:00Z")));
        Files.setLastModifiedTime(targetOw, FileTime.from(Instant.parse("2025-06-01T00:00:00Z")));

        // Pass 2: readable -> recovers BOTH targets and writes completion marker
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, s -> {});

        assertEquals("{\"sp\":\"global\"}", Files.readString(targetGlobal));
        assertEquals("{\"sp\":\"ow\"}", Files.readString(targetOw));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
        assertFalse(Files.exists(recoveringMarker));
    }

    @Test
    void mpAndLegacyMigrationValidationIoErrorKeepsMarkerWithoutMarkingTargetFailedAndPreservesValidUserData() throws IOException
    {
        // MP migration
        String mpWorld = "mp_val_io";
        Path mpSrc = tempDir.resolve("forgematica_" + mpWorld + ".json");
        Path mpTarget = tempDir.resolve("forgematica_" + mpWorld + "_server_lobby.json");
        Files.writeString(mpSrc, "{\"mp\":\"legacy\"}", StandardCharsets.UTF_8);
        Files.writeString(mpTarget, "{\"mp\":\"newer-user-data\"}", StandardCharsets.UTF_8);

        Path mpInProgress = tempDir.resolve(".forgematica_migrating_mp_" + mpWorld);
        Files.writeString(mpInProgress, "scope=lobby\n", StandardCharsets.UTF_8);

        StorageScopeFileResolver.migrateUnscopedToFirstBackendIfNeeded(
                tempDir,
                mpWorld,
                "lobby",
                p -> StorageScopeFileResolver.JsonValidationResult.IO_ERROR,
                s -> {},
                s -> {});

        assertTrue(Files.exists(mpInProgress));
        assertFalse(Files.readString(mpInProgress).contains("failedTargets="));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_migrated_mp_" + mpWorld)));

        StorageScopeFileResolver.migrateUnscopedToFirstBackendIfNeeded(
                tempDir,
                mpWorld,
                "lobby",
                p -> StorageScopeFileResolver.JsonValidationResult.VALID,
                s -> {},
                s -> {});

        assertEquals("{\"mp\":\"newer-user-data\"}", Files.readString(mpTarget));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_migrated_mp_" + mpWorld)));

        // Legacy non-ASCII migration
        String legWorld = "leg_val_io";
        String legacyScope = "__";
        String hashedScope = StorageScopeState.sanitizeScopeName("世界");
        Path legSrc = tempDir.resolve("forgematica_" + legWorld + "_server_" + legacyScope + ".json");
        Path legTarget = tempDir.resolve("forgematica_" + legWorld + "_server_" + hashedScope + ".json");
        Files.writeString(legSrc, "{\"leg\":\"old\"}", StandardCharsets.UTF_8);
        Files.writeString(legTarget, "{\"leg\":\"newer-user-data\"}", StandardCharsets.UTF_8);

        Path legClaim = tempDir.resolve(".forgematica_claimed_legacy_" + legWorld + "_" + legacyScope);
        Files.writeString(legClaim, "claimed_by=" + hashedScope + "\n", StandardCharsets.UTF_8);
        Path legInProgress = tempDir.resolve(".forgematica_migrating_legacy_" + legWorld + "_" + hashedScope);
        Files.writeString(legInProgress, "legacy_scope=" + legacyScope + "\nhashed_scope=" + hashedScope + "\n", StandardCharsets.UTF_8);

        StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                tempDir,
                legWorld,
                legacyScope,
                hashedScope,
                p -> StorageScopeFileResolver.JsonValidationResult.IO_ERROR,
                s -> {},
                s -> {});

        assertTrue(Files.exists(legInProgress));
        assertFalse(Files.readString(legInProgress).contains("failedTargets="));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_migrated_legacy_" + legWorld + "_" + hashedScope)));

        StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                tempDir,
                legWorld,
                legacyScope,
                hashedScope,
                p -> StorageScopeFileResolver.JsonValidationResult.VALID,
                s -> {},
                s -> {});

        assertEquals("{\"leg\":\"newer-user-data\"}", Files.readString(legTarget));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_migrated_legacy_" + legWorld + "_" + hashedScope)));
    }

    @Test
    void hardPinnedRecoveredScopeMissingOnRetryDoesNotSwitchToAnotherScopeGroup() throws IOException
    {
        String world = "pinned_sp";
        Path otherScopeFile = tempDir.resolve("forgematica_" + world + "_server_" + UUID_OLDER + ".json");
        Files.writeString(otherScopeFile, "{\"scope\":\"other\"}", StandardCharsets.UTF_8);

        Path recoveringMarker = tempDir.resolve(".forgematica_recovering_sp_" + world);
        Files.writeString(
                recoveringMarker,
                "recovered_scope=" + UUID_NEWER + "\nfailedTargets=forgematica_" + world + ".json\n",
                StandardCharsets.UTF_8);

        List<String> warns = new ArrayList<>();
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, warns::add);

        assertFalse(Files.exists(tempDir.resolve("forgematica_" + world + ".json")));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
        assertTrue(Files.exists(recoveringMarker));
        assertTrue(Files.readString(recoveringMarker).contains("recovered_scope=" + UUID_NEWER));
        assertTrue(warns.stream().anyMatch(w -> w.contains(UUID_NEWER) && w.contains("unavailable")),
                "Expected warning about missing pinned scope: " + warns);
    }

    @Test
    void spDiscoveryIoErrorOnOlderFileDoesNotForceOverwriteNewerUnscopedTarget() throws IOException
    {
        String world = "sp_io_older";
        Path olderScoped = tempDir.resolve("forgematica_" + world + "_server_" + UUID_OLDER + ".json");
        Path newerUnscoped = tempDir.resolve("forgematica_" + world + ".json");

        Files.writeString(olderScoped, "{\"src\":\"older-scoped\"}", StandardCharsets.UTF_8);
        Files.writeString(newerUnscoped, "{\"src\":\"newer-unscoped\"}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(olderScoped, FileTime.from(Instant.parse("2025-01-01T00:00:00Z")));
        Files.setLastModifiedTime(newerUnscoped, FileTime.from(Instant.parse("2025-06-01T00:00:00Z")));

        // Pass 1: transient IO_ERROR on older scoped file whose unscoped target is already strictly newer
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(
                tempDir,
                world,
                Set.of(),
                p -> StorageScopeFileResolver.JsonValidationResult.IO_ERROR,
                s -> {},
                s -> {});

        Path recoveringMarker = tempDir.resolve(".forgematica_recovering_sp_" + world);
        assertTrue(Files.exists(recoveringMarker));
        assertFalse(Files.readString(recoveringMarker).contains("failedTargets=forgematica_" + world + ".json"));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));

        // Pass 2: readable -> preserves newer unscoped target without overwriting
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, s -> {});
        assertEquals("{\"src\":\"newer-unscoped\"}", Files.readString(newerUnscoped));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
    }

    @Test
    void pinnedScopeIgnoresNonPinnedIoErrorAndPreservesNewerUnscopedTarget() throws IOException
    {
        String world = "sp_pin_ignore";
        Path pinnedGlobal = tempDir.resolve("forgematica_" + world + "_server_" + UUID_OLDER + ".json");
        Path otherGlobal = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + ".json");
        Path unscoped = tempDir.resolve("forgematica_" + world + ".json");

        Files.writeString(pinnedGlobal, "{\"scope\":\"pinned\"}", StandardCharsets.UTF_8);
        Files.writeString(otherGlobal, "{\"scope\":\"other\"}", StandardCharsets.UTF_8);
        Files.writeString(unscoped, "{\"scope\":\"newer-unscoped\"}", StandardCharsets.UTF_8);
        Files.setLastModifiedTime(pinnedGlobal, FileTime.from(Instant.parse("2025-01-01T00:00:00Z")));
        Files.setLastModifiedTime(otherGlobal, FileTime.from(Instant.parse("2025-08-01T00:00:00Z")));
        Files.setLastModifiedTime(unscoped, FileTime.from(Instant.parse("2025-06-01T00:00:00Z")));

        Path recoveringMarker = tempDir.resolve(".forgematica_recovering_sp_" + world);
        Files.writeString(recoveringMarker, "recovered_scope=" + UUID_OLDER + "\n", StandardCharsets.UTF_8);

        // Non-pinned scope B throws IO_ERROR, must be skipped cleanly without aborting or forcing A over newer target
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(
                tempDir,
                world,
                Set.of(),
                p -> p.equals(otherGlobal)
                        ? StorageScopeFileResolver.JsonValidationResult.IO_ERROR
                        : StorageScopeFileResolver.JsonValidationResult.VALID,
                s -> {},
                s -> {});

        assertEquals("{\"scope\":\"newer-unscoped\"}", Files.readString(unscoped));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
    }

    @Test
    void unreadableNonRegularRecoveringMarkerFailsClosed() throws IOException
    {
        String world = "sp_bad_marker";
        Path otherScopeFile = tempDir.resolve("forgematica_" + world + "_server_" + UUID_OLDER + ".json");
        Files.writeString(otherScopeFile, "{\"scope\":\"other\"}", StandardCharsets.UTF_8);

        Path badMarker = tempDir.resolve(".forgematica_recovering_sp_" + world);
        Files.createDirectories(badMarker);

        List<String> warns = new ArrayList<>();
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, warns::add);

        assertFalse(Files.exists(tempDir.resolve("forgematica_" + world + ".json")));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
        assertTrue(warns.stream().anyMatch(w -> w.contains("unreadable or not a regular file")), "Expected warning: " + warns);
    }

    @Test
    void pinnedScopeWithVanishedFailedTargetDoesNotWriteCompletedMarker() throws IOException
    {
        String world = "sp_vanished_nether";
        Path pinnedGlobal = tempDir.resolve("forgematica_" + world + "_server_" + UUID_OLDER + ".json");
        Files.writeString(pinnedGlobal, "{\"scope\":\"pinned\"}", StandardCharsets.UTF_8);

        String netherTarget = "forgematica_" + world + "_dim_minecraft_the_nether.json";
        Path recoveringMarker = tempDir.resolve(".forgematica_recovering_sp_" + world);
        Files.writeString(
                recoveringMarker,
                "recovered_scope=" + UUID_OLDER + "\nfailedTargets=" + netherTarget + "\n",
                StandardCharsets.UTF_8);

        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, s -> {});

        assertTrue(Files.exists(recoveringMarker));
        assertTrue(Files.readString(recoveringMarker).contains(netherTarget));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
    }

    @Test
    void unpinnedDiscoveryIoErrorOnScopeBDoesNotForceOlderScopeAOverNewerUnscopedTarget() throws IOException
    {
        String world = "unpinned_cross_scope";
        Path unscopedGlobal = tempDir.resolve("forgematica_" + world + ".json");
        Path scopeAGlobal = tempDir.resolve("forgematica_" + world + "_server_" + UUID_OLDER + ".json");
        Path scopeADim = tempDir.resolve("forgematica_" + world + "_server_" + UUID_OLDER + "_dim_minecraft_overworld.json");
        Path scopeBGlobal = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + ".json");

        Files.writeString(scopeAGlobal, "{\"scope\":\"A-jan\"}", StandardCharsets.UTF_8);
        Files.writeString(scopeADim, "{\"scope\":\"A-sep-dim\"}", StandardCharsets.UTF_8);
        Files.writeString(unscopedGlobal, "{\"version\":\"unscoped-jun\"}", StandardCharsets.UTF_8);
        Files.writeString(scopeBGlobal, "{\"scope\":\"B-aug\"}", StandardCharsets.UTF_8);

        Files.setLastModifiedTime(scopeAGlobal, FileTime.from(Instant.parse("2025-01-01T00:00:00Z")));
        Files.setLastModifiedTime(unscopedGlobal, FileTime.from(Instant.parse("2025-06-01T00:00:00Z")));
        Files.setLastModifiedTime(scopeBGlobal, FileTime.from(Instant.parse("2025-08-01T00:00:00Z")));
        Files.setLastModifiedTime(scopeADim, FileTime.from(Instant.parse("2025-09-01T00:00:00Z")));

        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(
                tempDir,
                world,
                Set.of(),
                path -> path.equals(scopeBGlobal)
                        ? StorageScopeFileResolver.JsonValidationResult.IO_ERROR
                        : StorageScopeFileResolver.validateJsonObjectFile(path),
                s -> {},
                s -> {});

        assertTrue(Files.exists(tempDir.resolve(".forgematica_recovering_sp_" + world)));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
        assertEquals("{\"version\":\"unscoped-jun\"}", Files.readString(unscopedGlobal));

        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, s -> {});

        assertEquals("{\"version\":\"unscoped-jun\"}", Files.readString(unscopedGlobal));
        assertEquals("{\"scope\":\"A-sep-dim\"}",
                Files.readString(tempDir.resolve("forgematica_" + world + "_dim_minecraft_overworld.json")));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
    }
}
