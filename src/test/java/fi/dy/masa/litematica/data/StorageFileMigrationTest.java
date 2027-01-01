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

    private Path writeJson(String fileName, String content) throws IOException
    {
        Path file = tempDir.resolve(fileName);
        Files.writeString(file, content, StandardCharsets.UTF_8);
        return file;
    }

    private Path writeJsonAt(String fileName, String content, String isoTime) throws IOException
    {
        Path file = writeJson(fileName, content);
        Files.setLastModifiedTime(file, FileTime.from(Instant.parse(isoTime)));
        return file;
    }

    private static Path createBlockingDir(Path target) throws IOException
    {
        Files.createDirectories(target);
        Files.writeString(target.resolve("blocker.txt"), "busy", StandardCharsets.UTF_8);
        return target;
    }

    private static void removeBlockingDir(Path target) throws IOException
    {
        Files.delete(target.resolve("blocker.txt"));
        Files.delete(target);
    }

    private void assertRetryOverNewerDefaultFile(
            Path target,
            Path marker,
            String migratedJson,
            String defaultJson,
            Runnable runMigration) throws IOException
    {
        createBlockingDir(target);
        runMigration.run();
        assertTrue(Files.exists(marker));

        removeBlockingDir(target);
        Files.writeString(target, defaultJson, StandardCharsets.UTF_8);
        runMigration.run();

        assertEquals(migratedJson, Files.readString(target));
        assertEquals(defaultJson, Files.readString(tempDir.resolve(target.getFileName().toString() + ".pre-recovery.bak")));
    }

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
        assertFileContent("{\"global\":true}", "forgematica_" + world + "_server_lobby.json");
        assertFileContent("{\"dim\":\"overworld\"}", "forgematica_" + world + "_server_lobby_dim_minecraft_overworld.json");
        assertFileContent("{\"dim\":\"nether\"}", "forgematica_" + world + "_server_lobby_dim_minecraft_the_nether.json");

        assertTrue(Files.exists(globalSrc));
        assertTrue(Files.exists(overworldSrc));
        assertTrue(Files.exists(netherSrc));
        assertExistence(true, ".forgematica_migrated_mp_" + world);
        assertExistence(false, ".forgematica_migrating_mp_" + world);

        // Second backend must NOT receive cloned unscoped files
        StorageScopeFileResolver.migrateUnscopedToFirstBackendIfNeeded(tempDir, world, "millennium", infos::add, warns::add);
        assertExistence(false,
                "forgematica_" + world + "_server_millennium.json",
                "forgematica_" + world + "_server_millennium_dim_minecraft_overworld.json",
                "forgematica_" + world + "_server_millennium_dim_minecraft_the_nether.json");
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
        Path blockingDir = createBlockingDir(tempDir.resolve("forgematica_" + world + "_server_lobby_dim_minecraft_the_nether.json"));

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
        removeBlockingDir(blockingDir);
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
        Path unscopedGlobal = writeJsonAt("forgematica_" + world + ".json", "{\"version\":\"old-unscoped-global\"}", "2025-01-01T00:00:00Z");
        Path unscopedOverworld = writeJsonAt("forgematica_" + world + "_dim_minecraft_overworld.json", "{\"version\":\"old-unscoped-ow\"}", "2025-01-01T00:00:00Z");

        // Older candidate UUID scope group
        Path olderGlobal = writeJsonAt("forgematica_" + world + "_server_" + UUID_OLDER + ".json", "{\"version\":\"older-scope-global\"}", "2025-02-01T00:00:00Z");
        Path olderOverworld = writeJsonAt("forgematica_" + world + "_server_" + UUID_OLDER + "_dim_minecraft_overworld.json", "{\"version\":\"older-scope-ow\"}", "2025-02-01T00:00:00Z");

        // Newer coherent candidate UUID scope group (includes nether dim too)
        Path newerGlobal = writeJsonAt("forgematica_" + world + "_server_" + UUID_NEWER + ".json", "{\"version\":\"newer-scope-global\"}", "2025-03-01T00:00:00Z");
        Path newerOverworld = writeJsonAt("forgematica_" + world + "_server_" + UUID_NEWER + "_dim_minecraft_overworld.json", "{\"version\":\"newer-scope-ow\"}", "2025-03-01T00:00:00Z");
        Path newerNether = writeJsonAt("forgematica_" + world + "_server_" + UUID_NEWER + "_dim_minecraft_the_nether.json", "{\"version\":\"newer-scope-nether\"}", "2025-03-01T00:00:00Z");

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
        assertFileContent("{\"version\":\"newer-scope-nether\"}", "forgematica_" + world + "_dim_minecraft_the_nether.json");

        assertFileContent("{\"version\":\"old-unscoped-global\"}", "forgematica_" + world + ".json.pre-recovery.bak");
        assertFileContent("{\"version\":\"old-unscoped-ow\"}", "forgematica_" + world + "_dim_minecraft_overworld.json.pre-recovery.bak");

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
        writeJsonAt("forgematica_" + world + "_server_" + UUID_OLDER + ".json", "{\"valid\":true}", "2025-01-01T00:00:00Z");
        writeJsonAt("forgematica_" + world + "_server_" + UUID_OLDER + "_dim_minecraft_overworld.json", "{\"valid\":\"ow\"}", "2025-01-01T00:00:00Z");
        writeJsonAt("forgematica_" + world + "_server_" + UUID_NEWER + ".json", "{not valid json", "2025-05-01T00:00:00Z");
        writeJsonAt("forgematica_" + world + "_server_" + UUID_NEWER + "_dim_minecraft_overworld.json", "", "2025-05-01T00:00:00Z");

        List<String> warns = new ArrayList<>();
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, warns::add);

        assertEquals(2, warns.size(), "Expected warnings for both corrupt and empty candidates: " + warns);
        assertFileContent("{\"valid\":true}", "forgematica_" + world + ".json");
        assertFileContent("{\"valid\":\"ow\"}", "forgematica_" + world + "_dim_minecraft_overworld.json");
    }

    @Test
    void singleplayerRecoveryPartialFailureSkipsMarkerAndRetries() throws IOException
    {
        String world = "retry_sp";
        Path scopedGlobal = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + ".json");
        Path scopedDim = tempDir.resolve("forgematica_" + world + "_server_" + UUID_NEWER + "_dim_minecraft_overworld.json");
        Files.writeString(scopedGlobal, "{\"sp\":\"global\"}", StandardCharsets.UTF_8);
        Files.writeString(scopedDim, "{\"sp\":\"ow\"}", StandardCharsets.UTF_8);

        Path blockingDir = createBlockingDir(tempDir.resolve("forgematica_" + world + "_dim_minecraft_overworld.json"));

        List<String> warns = new ArrayList<>();
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, warns::add);

        assertFalse(warns.isEmpty(), "Expected warning on SP recovery failure");
        assertFalse(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));

        // Remove blocker and retry -> succeeds and writes marker
        removeBlockingDir(blockingDir);
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, warns::add);

        assertEquals("{\"sp\":\"ow\"}", Files.readString(blockingDir));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
    }

    @Test
    void singleplayerRecoveryHandlesRegexMetacharactersAndPreservesNewerUnscopedWithoutBackup() throws IOException
    {
        for (String world : List.of("play.example.com", "world[1]"))
        {
            Path unscoped = writeJsonAt("forgematica_" + world + ".json", "{\"newer\":\"unscoped\"}", "2025-06-01T00:00:00Z");
            writeJsonAt("forgematica_" + world + "_server_" + UUID_NEWER + ".json", "{\"older\":\"scoped\"}", "2025-01-01T00:00:00Z");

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

        assertFileContent("{\"dim\":\"sky\"}", "forgematica_" + world + "_dim_example_sky-islands.json");
        assertFileContent("{\"dim\":\"dotted\"}", "forgematica_" + world + "_dim_my.mod_dim.1.json");
        assertFileContent("{\"dim\":\"fallback\"}", "forgematica_" + world + "_dim___fallback.json");
        assertExistence(false, "forgematica_" + world + "_dim_bad..dim.json");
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
        writeJsonAt("forgematica_" + world + "_server_" + UUID_NEWER + ".json", "{\"version\":\"scoped\"}", "2025-05-01T00:00:00Z");
        Path unscoped = writeJsonAt("forgematica_" + world + ".json", "{\"version\":\"old\"}", "2025-01-01T00:00:00Z");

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
        writeJsonAt("forgematica_" + world + "_server_" + UUID_NEWER + ".json", "{\"version\":\"recovered\"}", "2025-02-01T00:00:00Z");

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
        writeJsonAt("forgematica_" + world + "_server_" + UUID_NEWER + ".json", "{\"version\":\"from-scoped\"}", "2025-05-01T00:00:00Z");
        Path target = writeJsonAt("forgematica_" + world + ".json", "{\"version\":\"newer-user-content\"}", "2025-01-01T00:00:00Z");
        Path staleBackup = writeJson("forgematica_" + world + ".json.pre-recovery.bak", "{\"version\":\"very-old-backup\"}");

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
        writeJson("forgematica_" + world + "_server_" + legacyScope + ".json", "{\"legacy\":true}");

        Path claimMarker = tempDir.resolve(".forgematica_claimed_legacy_" + world + "_" + legacyScope);
        Path expectedTarget = tempDir.resolve("forgematica_" + world + "_server_" + hashedScope + ".json");

        for (String badContent : List.of("", "garbage=123\n"))
        {
            Files.writeString(claimMarker, badContent, StandardCharsets.UTF_8);
            StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                    tempDir, world, legacyScope, hashedScope, s -> {}, s -> {});
            assertFalse(Files.exists(expectedTarget));
        }

        // Non-regular directory claim marker -> fail closed
        Files.delete(claimMarker);
        Files.createDirectories(claimMarker);
        StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                tempDir, world, legacyScope, hashedScope, s -> {}, s -> {});
        assertFalse(Files.exists(expectedTarget));
    }

    @Test
    void mpAndLegacyMigrationsRetryFailedTargetsOverNewerDefaultFileWithBackup() throws IOException
    {
        // MP migration failedTargets retry
        String mpWorld = "mp_retry_backup";
        writeJson("forgematica_" + mpWorld + ".json", "{\"mp\":\"migrated\"}");
        Path mpTarget = tempDir.resolve("forgematica_" + mpWorld + "_server_lobby.json");
        assertRetryOverNewerDefaultFile(
                mpTarget,
                tempDir.resolve(".forgematica_migrating_mp_" + mpWorld),
                "{\"mp\":\"migrated\"}",
                "{\"mp\":\"default-saved\"}",
                () -> StorageScopeFileResolver.migrateUnscopedToFirstBackendIfNeeded(tempDir, mpWorld, "lobby", s -> {}, s -> {}));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_migrated_mp_" + mpWorld)));

        // Legacy non-ASCII migration failedTargets retry
        String legWorld = "leg_retry_backup";
        String legacyScope = "__";
        String hashedScope = StorageScopeState.sanitizeScopeName("世界");
        writeJson("forgematica_" + legWorld + "_server_" + legacyScope + ".json", "{\"leg\":\"migrated\"}");
        Path legTarget = tempDir.resolve("forgematica_" + legWorld + "_server_" + hashedScope + ".json");
        assertRetryOverNewerDefaultFile(
                legTarget,
                tempDir.resolve(".forgematica_migrating_legacy_" + legWorld + "_" + hashedScope),
                "{\"leg\":\"migrated\"}",
                "{\"leg\":\"default-saved\"}",
                () -> StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                        tempDir, legWorld, legacyScope, hashedScope, s -> {}, s -> {}));
        assertTrue(Files.exists(tempDir.resolve(".forgematica_migrated_legacy_" + legWorld + "_" + hashedScope)));
    }

    @Test
    void spDiscoveryIoErrorCopiesNothingRecordsBothTargetsAndRecoversBothOnRetry() throws IOException
    {
        String world = "sp_discovery_io";
        Path scopedGlobal = writeJsonAt("forgematica_" + world + "_server_" + UUID_NEWER + ".json", "{\"sp\":\"global\"}", "2025-02-01T00:00:00Z");
        writeJsonAt("forgematica_" + world + "_server_" + UUID_NEWER + "_dim_minecraft_overworld.json", "{\"sp\":\"ow\"}", "2025-02-01T00:00:00Z");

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

    private static void assertValidationIoErrorKeepsMarkerThenCompletes(
            Path target,
            Path inProgress,
            Path completed,
            String expectedContent,
            java.util.function.Consumer<java.util.function.Function<Path, StorageScopeFileResolver.JsonValidationResult>> run) throws IOException
    {
        run.accept(p -> StorageScopeFileResolver.JsonValidationResult.IO_ERROR);
        assertTrue(Files.exists(inProgress));
        assertFalse(Files.readString(inProgress).contains("failedTargets="));
        assertFalse(Files.exists(completed));

        run.accept(p -> StorageScopeFileResolver.JsonValidationResult.VALID);
        assertEquals(expectedContent, Files.readString(target));
        assertTrue(Files.exists(completed));
    }

    @Test
    void mpAndLegacyMigrationValidationIoErrorKeepsMarkerWithoutMarkingTargetFailedAndPreservesValidUserData() throws IOException
    {
        // MP migration
        String mpWorld = "mp_val_io";
        writeJson("forgematica_" + mpWorld + ".json", "{\"mp\":\"legacy\"}");
        Path mpTarget = writeJson("forgematica_" + mpWorld + "_server_lobby.json", "{\"mp\":\"newer-user-data\"}");
        Path mpInProgress = writeJson(".forgematica_migrating_mp_" + mpWorld, "scope=lobby\n");
        Path mpCompleted = tempDir.resolve(".forgematica_migrated_mp_" + mpWorld);
        assertValidationIoErrorKeepsMarkerThenCompletes(
                mpTarget, mpInProgress, mpCompleted, "{\"mp\":\"newer-user-data\"}",
                v -> StorageScopeFileResolver.migrateUnscopedToFirstBackendIfNeeded(
                        tempDir, mpWorld, "lobby", v, s -> {}, s -> {}));

        // Legacy non-ASCII migration
        String legWorld = "leg_val_io";
        String legacyScope = "__";
        String hashedScope = StorageScopeState.sanitizeScopeName("世界");
        writeJson("forgematica_" + legWorld + "_server_" + legacyScope + ".json", "{\"leg\":\"old\"}");
        Path legTarget = writeJson("forgematica_" + legWorld + "_server_" + hashedScope + ".json", "{\"leg\":\"newer-user-data\"}");
        writeJson(".forgematica_claimed_legacy_" + legWorld + "_" + legacyScope, "claimed_by=" + hashedScope + "\n");
        Path legInProgress = writeJson(".forgematica_migrating_legacy_" + legWorld + "_" + hashedScope,
                "legacy_scope=" + legacyScope + "\nhashed_scope=" + hashedScope + "\n");
        Path legCompleted = tempDir.resolve(".forgematica_migrated_legacy_" + legWorld + "_" + hashedScope);
        assertValidationIoErrorKeepsMarkerThenCompletes(
                legTarget, legInProgress, legCompleted, "{\"leg\":\"newer-user-data\"}",
                v -> StorageScopeFileResolver.migrateLegacyNonAsciiScopedFilesIfNeeded(
                        tempDir, legWorld, legacyScope, hashedScope, v, s -> {}, s -> {}));
    }

    private void assertFileContent(String expected, String fileName) throws IOException
    {
        assertEquals(expected, Files.readString(tempDir.resolve(fileName)));
    }

    private void assertExistence(boolean expected, String... fileNames)
    {
        for (String name : fileNames)
        {
            assertEquals(expected, Files.exists(tempDir.resolve(name)), "Unexpected existence for " + name);
        }
    }

    private void assertBlockedAndUnrecovered(String world, Path recoveringMarker, List<String> warns, String expectedToken) throws IOException
    {
        assertExistence(false, "forgematica_" + world + ".json", ".forgematica_recovered_sp_" + world);
        assertTrue(Files.exists(recoveringMarker));
        assertTrue(Files.readString(recoveringMarker).contains(expectedToken));
        assertTrue(warns.stream().anyMatch(w -> w.contains(expectedToken) && w.contains("unavailable")),
                "Expected warning about missing pinned scope: " + warns);
    }

    private Path writeSpRecoveringMarker(String world, String scope, @org.jetbrains.annotations.Nullable String failedTarget) throws IOException
    {
        Path marker = tempDir.resolve(".forgematica_recovering_sp_" + world);
        String content = "recovered_scope=" + scope + "\n" + (failedTarget != null ? "failedTargets=" + failedTarget + "\n" : "");
        Files.writeString(marker, content, StandardCharsets.UTF_8);
        return marker;
    }

    @Test
    void hardPinnedRecoveredScopeMissingOnRetryDoesNotSwitchToAnotherScopeGroup() throws IOException
    {
        String world = "pinned_sp";
        Path otherScopeFile = tempDir.resolve("forgematica_" + world + "_server_" + UUID_OLDER + ".json");
        Files.writeString(otherScopeFile, "{\"scope\":\"other\"}", StandardCharsets.UTF_8);

        Path recoveringMarker = writeSpRecoveringMarker(world, UUID_NEWER, "forgematica_" + world + ".json");

        List<String> warns = new ArrayList<>();
        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, warns::add);

        assertBlockedAndUnrecovered(world, recoveringMarker, warns, UUID_NEWER);
    }

    @Test
    void spDiscoveryIoErrorOnOlderFileDoesNotForceOverwriteNewerUnscopedTarget() throws IOException
    {
        String world = "sp_io_older";
        writeJsonAt("forgematica_" + world + "_server_" + UUID_OLDER + ".json", "{\"src\":\"older-scoped\"}", "2025-01-01T00:00:00Z");
        Path newerUnscoped = writeJsonAt("forgematica_" + world + ".json", "{\"src\":\"newer-unscoped\"}", "2025-06-01T00:00:00Z");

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
        writeJsonAt("forgematica_" + world + "_server_" + UUID_OLDER + ".json", "{\"scope\":\"pinned\"}", "2025-01-01T00:00:00Z");
        Path otherGlobal = writeJsonAt("forgematica_" + world + "_server_" + UUID_NEWER + ".json", "{\"scope\":\"other\"}", "2025-08-01T00:00:00Z");
        Path unscoped = writeJsonAt("forgematica_" + world + ".json", "{\"scope\":\"newer-unscoped\"}", "2025-06-01T00:00:00Z");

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
        Path recoveringMarker = writeSpRecoveringMarker(world, UUID_OLDER, netherTarget);

        StorageScopeFileResolver.recoverSingleplayerScopedFilesIfNeeded(tempDir, world, s -> {}, s -> {});

        assertTrue(Files.exists(recoveringMarker));
        assertTrue(Files.readString(recoveringMarker).contains(netherTarget));
        assertFalse(Files.exists(tempDir.resolve(".forgematica_recovered_sp_" + world)));
    }

    @Test
    void unpinnedDiscoveryIoErrorOnScopeBDoesNotForceOlderScopeAOverNewerUnscopedTarget() throws IOException
    {
        String world = "unpinned_cross_scope";
        Path unscopedGlobal = writeJsonAt("forgematica_" + world + ".json", "{\"version\":\"unscoped-jun\"}", "2025-06-01T00:00:00Z");
        writeJsonAt("forgematica_" + world + "_server_" + UUID_OLDER + ".json", "{\"scope\":\"A-jan\"}", "2025-01-01T00:00:00Z");
        writeJsonAt("forgematica_" + world + "_server_" + UUID_OLDER + "_dim_minecraft_overworld.json", "{\"scope\":\"A-sep-dim\"}", "2025-09-01T00:00:00Z");
        Path scopeBGlobal = writeJsonAt("forgematica_" + world + "_server_" + UUID_NEWER + ".json", "{\"scope\":\"B-aug\"}", "2025-08-01T00:00:00Z");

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
