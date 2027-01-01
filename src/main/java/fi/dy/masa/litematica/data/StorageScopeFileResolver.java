package fi.dy.masa.litematica.data;

import com.google.gson.JsonElement;
import com.google.gson.JsonIOException;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import fi.dy.masa.litematica.util.StorageScopeState;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Pure-Java one-time migration and recovery helper for scoped storage JSON files.
 * Must only be invoked from load paths, never from save paths.
 */
public final class StorageScopeFileResolver
{
    private static final String FILE_PREFIX = "forgematica_";
    private static final String SERVER_PROPERTIES_FILE = "forgematica-server.properties";
    private static final String MP_MIGRATING_PREFIX = ".forgematica_migrating_mp_";
    private static final String MP_MIGRATED_PREFIX = ".forgematica_migrated_mp_";
    private static final String LEGACY_CLAIMED_PREFIX = ".forgematica_claimed_legacy_";
    private static final String LEGACY_MIGRATING_PREFIX = ".forgematica_migrating_legacy_";
    private static final String LEGACY_MIGRATED_PREFIX = ".forgematica_migrated_legacy_";
    private static final String SP_RECOVERING_PREFIX = ".forgematica_recovering_sp_";
    private static final String SP_RECOVERED_PREFIX = ".forgematica_recovered_sp_";

    private static final Pattern SANITIZED_UUID_PATTERN =
            Pattern.compile("^[0-9a-f]{8}_[0-9a-f]{4}_[0-9a-f]{4}_[0-9a-f]{4}_[0-9a-f]{12}$");
    private static final Pattern DIM_TAIL_PATTERN =
            Pattern.compile("^(?:__fallback|[a-z0-9_.-]+_[a-z0-9_.-]+)$");

    private StorageScopeFileResolver()
    {
    }

    public static Set<String> readKnownLocalScopes(@Nullable Path configDir)
    {
        if (configDir == null)
        {
            return Collections.emptySet();
        }

        Path propertiesPath = configDir.resolve(SERVER_PROPERTIES_FILE);

        if (Files.isRegularFile(propertiesPath) == false)
        {
            return Collections.emptySet();
        }

        Properties properties = new Properties();

        try (Reader reader = Files.newBufferedReader(propertiesPath, StandardCharsets.UTF_8))
        {
            properties.load(reader);
        }
        catch (MalformedInputException e)
        {
            properties.clear();

            try (Reader reader = Files.newBufferedReader(propertiesPath, StandardCharsets.ISO_8859_1))
            {
                properties.load(reader);
            }
            catch (IOException | IllegalArgumentException retryEx)
            {
                return Collections.emptySet();
            }
        }
        catch (IOException | IllegalArgumentException e)
        {
            return Collections.emptySet();
        }

        Set<String> scopes = new HashSet<>();
        addKnownScopeVariants(scopes, properties.getProperty("serverStorageScopeId"));
        addKnownScopeVariants(scopes, properties.getProperty("serverStorageScopeName"));
        return scopes;
    }

    public static void migrateUnscopedToFirstBackendIfNeeded(
            Path dir,
            String safeWorldName,
            String serverScope,
            Consumer<String> infoLogger,
            Consumer<String> warnLogger)
    {
        migrateUnscopedToFirstBackendIfNeeded(
                dir,
                safeWorldName,
                serverScope,
                StorageScopeFileResolver::validateJsonObjectFile,
                infoLogger,
                warnLogger);
    }

    static void migrateUnscopedToFirstBackendIfNeeded(
            Path dir,
            String safeWorldName,
            String serverScope,
            Function<Path, JsonValidationResult> validator,
            Consumer<String> infoLogger,
            Consumer<String> warnLogger)
    {
        if (dir == null || isBlank(safeWorldName) || isBlank(serverScope) || Files.isDirectory(dir) == false)
        {
            return;
        }

        Function<Path, JsonValidationResult> effectiveValidator =
                validator != null ? validator : StorageScopeFileResolver::validateJsonObjectFile;

        Path completedMarker = dir.resolve(MP_MIGRATED_PREFIX + safeWorldName);

        if (Files.exists(completedMarker))
        {
            return;
        }

        Path inProgressMarker = dir.resolve(MP_MIGRATING_PREFIX + safeWorldName);
        boolean resuming = Files.exists(inProgressMarker);
        Set<String> previousFailedTargets = Collections.emptySet();

        if (resuming)
        {
            String recordedScope = readMarkerValue(inProgressMarker, "scope");

            if (serverScope.equals(recordedScope) == false)
            {
                return;
            }

            previousFailedTargets = readFailedTargets(inProgressMarker);
        }

        String globalFileName = FILE_PREFIX + safeWorldName + ".json";
        String dimPrefix = FILE_PREFIX + safeWorldName + "_dim_";
        String scopedPrefix = FILE_PREFIX + safeWorldName + "_server_";

        List<Path> unscopedFiles = new ArrayList<>();
        boolean anyScopedExists = false;

        try (Stream<Path> entries = Files.list(dir))
        {
            for (Path path : entries.toList())
            {
                if (Files.isRegularFile(path) == false)
                {
                    continue;
                }

                String fileName = path.getFileName().toString();

                if (fileName.startsWith(scopedPrefix) && fileName.endsWith(".json"))
                {
                    anyScopedExists = true;
                    continue;
                }

                if (fileName.equals(globalFileName) ||
                    (fileName.startsWith(dimPrefix) && fileName.endsWith(".json")))
                {
                    unscopedFiles.add(path);
                }
            }
        }
        catch (IOException | UncheckedIOException e)
        {
            warnLogger.accept("Failed to scan storage directory '" + dir + "' for migration: " + e.getMessage());
            return;
        }

        if (resuming == false && anyScopedExists)
        {
            return;
        }

        if (unscopedFiles.isEmpty())
        {
            return;
        }

        if (resuming == false)
        {
            boolean markerWritten = writeMarkerAtomically(
                    inProgressMarker,
                    "scope=" + serverScope + "\ntimestamp=" + Instant.now() + "\n",
                    warnLogger);

            if (markerWritten == false)
            {
                return;
            }
        }

        unscopedFiles.sort(Comparator.comparing(p -> p.getFileName().toString()));
        int copied = 0;
        Set<String> failedTargets = new LinkedHashSet<>();
        Set<String> unverifiedTargets = new LinkedHashSet<>();

        for (Path source : unscopedFiles)
        {
            String fileName = source.getFileName().toString();
            String targetName;

            if (fileName.equals(globalFileName))
            {
                targetName = scopedPrefix + serverScope + ".json";
            }
            else
            {
                String dimSuffix = fileName.substring(dimPrefix.length());
                targetName = scopedPrefix + serverScope + "_dim_" + dimSuffix;
            }

            Path target = dir.resolve(targetName);
            boolean retryTarget = resuming && previousFailedTargets.contains(targetName);

            if (Files.exists(target))
            {
                if (Files.isRegularFile(target) == false)
                {
                    failedTargets.add(targetName);
                    warnLogger.accept("Existing target '" + targetName + "' is not a regular file; refusing to overwrite");
                    continue;
                }

                if (retryTarget)
                {
                    if (backupTargetIfRegular(dir, target, targetName, warnLogger) == false)
                    {
                        failedTargets.add(targetName);
                        continue;
                    }
                }
                else if (resuming)
                {
                    JsonValidationResult validation = effectiveValidator.apply(target);

                    if (validation == JsonValidationResult.VALID)
                    {
                        continue;
                    }

                    if (validation == JsonValidationResult.IO_ERROR)
                    {
                        unverifiedTargets.add(targetName);
                        warnLogger.accept("Failed to validate existing target '" + targetName +
                                "' due to I/O error; refusing to overwrite");
                        continue;
                    }

                    if (backupTargetIfRegular(dir, target, targetName, warnLogger) == false)
                    {
                        failedTargets.add(targetName);
                        continue;
                    }
                }
                else
                {
                    continue;
                }
            }

            try
            {
                copyAtomically(source, target);
                ++copied;
            }
            catch (IOException e)
            {
                failedTargets.add(targetName);
                warnLogger.accept("Failed to migrate unscoped storage file '" + fileName + "' to '" + targetName + "': " + e.getMessage());
            }
        }

        if (failedTargets.isEmpty() && unverifiedTargets.isEmpty())
        {
            promoteMarkerAtomically(inProgressMarker, completedMarker, warnLogger);

            if (copied > 0)
            {
                infoLogger.accept("Migrated " + copied + " unscoped storage file(s) for '" + safeWorldName +
                        "' to initial backend scope '" + serverScope + "'");
            }
        }
        else
        {
            StringBuilder markerContent = new StringBuilder();
            markerContent.append("scope=").append(serverScope).append('\n');

            if (failedTargets.isEmpty() == false)
            {
                markerContent.append("failedTargets=").append(String.join(",", failedTargets)).append('\n');
            }

            markerContent.append("timestamp=").append(Instant.now()).append('\n');
            writeMarkerAtomically(inProgressMarker, markerContent.toString(), warnLogger);
            warnLogger.accept("Multiplayer storage migration for '" + safeWorldName + "' to scope '" + serverScope +
                    "' had " + failedTargets.size() + " failure(s) and " + unverifiedTargets.size() +
                    " unverified target(s); keeping in-progress marker for retry");
        }
    }

    public static void migrateLegacyNonAsciiScopedFilesIfNeeded(
            Path dir,
            String safeWorldName,
            String legacyScope,
            String hashedScope,
            Consumer<String> infoLogger,
            Consumer<String> warnLogger)
    {
        migrateLegacyNonAsciiScopedFilesIfNeeded(
                dir,
                safeWorldName,
                legacyScope,
                hashedScope,
                StorageScopeFileResolver::validateJsonObjectFile,
                infoLogger,
                warnLogger);
    }

    static void migrateLegacyNonAsciiScopedFilesIfNeeded(
            Path dir,
            String safeWorldName,
            String legacyScope,
            String hashedScope,
            Function<Path, JsonValidationResult> validator,
            Consumer<String> infoLogger,
            Consumer<String> warnLogger)
    {
        if (dir == null || isBlank(safeWorldName) || isBlank(legacyScope) || isBlank(hashedScope) ||
            legacyScope.equals(hashedScope) || Files.isDirectory(dir) == false)
        {
            return;
        }

        Function<Path, JsonValidationResult> effectiveValidator =
                validator != null ? validator : StorageScopeFileResolver::validateJsonObjectFile;

        String markerSuffix = safeWorldName + "_" + hashedScope;
        Path completedMarker = dir.resolve(LEGACY_MIGRATED_PREFIX + markerSuffix);

        if (Files.exists(completedMarker))
        {
            return;
        }

        Path claimMarker = dir.resolve(LEGACY_CLAIMED_PREFIX + safeWorldName + "_" + legacyScope);

        if (validateLegacyClaimMarker(claimMarker, hashedScope, warnLogger) == false)
        {
            return;
        }

        Path inProgressMarker = dir.resolve(LEGACY_MIGRATING_PREFIX + markerSuffix);
        boolean resuming = Files.exists(inProgressMarker);
        Set<String> previousFailedTargets = resuming ? readFailedTargets(inProgressMarker) : Collections.emptySet();

        String legacyGlobalName = FILE_PREFIX + safeWorldName + "_server_" + legacyScope + ".json";
        String legacyDimPrefix = FILE_PREFIX + safeWorldName + "_server_" + legacyScope + "_dim_";
        String hashedGlobalName = FILE_PREFIX + safeWorldName + "_server_" + hashedScope + ".json";
        String hashedDimPrefix = FILE_PREFIX + safeWorldName + "_server_" + hashedScope + "_dim_";

        LegacyScanResult scanResult = scanLegacyNonAsciiFiles(
                dir, legacyGlobalName, legacyDimPrefix, hashedGlobalName, hashedDimPrefix, warnLogger);

        if (scanResult == null || (resuming == false && scanResult.anyHashedExists) || scanResult.legacyFiles.isEmpty())
        {
            return;
        }

        if (ensureLegacyMigrationMarkers(claimMarker, inProgressMarker, resuming, legacyScope, hashedScope, warnLogger) == false)
        {
            return;
        }

        scanResult.legacyFiles.sort(Comparator.comparing(p -> p.getFileName().toString()));
        int copied = 0;
        Set<String> failedTargets = new LinkedHashSet<>();
        Set<String> unverifiedTargets = new LinkedHashSet<>();

        for (Path source : scanResult.legacyFiles)
        {
            String fileName = source.getFileName().toString();
            String targetName = fileName.equals(legacyGlobalName)
                    ? hashedGlobalName
                    : hashedDimPrefix + fileName.substring(legacyDimPrefix.length());

            if (migrateLegacyTargetFile(dir, source, targetName, resuming, previousFailedTargets,
                    effectiveValidator, failedTargets, unverifiedTargets, warnLogger))
            {
                ++copied;
            }
        }

        finalizeLegacyMigration(inProgressMarker, completedMarker, safeWorldName, legacyScope,
                hashedScope, copied, failedTargets, unverifiedTargets, infoLogger, warnLogger);
    }

    private static boolean validateLegacyClaimMarker(Path claimMarker, String hashedScope, Consumer<String> warnLogger)
    {
        if (Files.exists(claimMarker) == false)
        {
            return true;
        }

        if (Files.isRegularFile(claimMarker) == false)
        {
            warnLogger.accept("Legacy non-ASCII claim marker '" + claimMarker.getFileName() +
                    "' is not a regular file; refusing migration");
            return false;
        }

        String claimedBy = readMarkerValue(claimMarker, "claimed_by");

        if (hashedScope.equals(claimedBy) == false)
        {
            warnLogger.accept("Legacy non-ASCII claim marker '" + claimMarker.getFileName() +
                    "' has owner '" + claimedBy + "' (expected '" + hashedScope + "'); refusing migration");
            return false;
        }

        return true;
    }

    @Nullable
    private static LegacyScanResult scanLegacyNonAsciiFiles(
            Path dir,
            String legacyGlobalName,
            String legacyDimPrefix,
            String hashedGlobalName,
            String hashedDimPrefix,
            Consumer<String> warnLogger)
    {
        List<Path> legacyFiles = new ArrayList<>();
        boolean anyHashedExists = false;

        try (Stream<Path> entries = Files.list(dir))
        {
            for (Path path : entries.toList())
            {
                if (Files.isRegularFile(path) == false)
                {
                    continue;
                }

                String fileName = path.getFileName().toString();

                if (fileName.equals(hashedGlobalName) ||
                    (fileName.startsWith(hashedDimPrefix) && fileName.endsWith(".json")))
                {
                    anyHashedExists = true;
                }
                else if (fileName.equals(legacyGlobalName) ||
                         (fileName.startsWith(legacyDimPrefix) && fileName.endsWith(".json")))
                {
                    legacyFiles.add(path);
                }
            }
        }
        catch (IOException | UncheckedIOException e)
        {
            warnLogger.accept("Failed to scan storage directory '" + dir + "' for legacy non-ASCII migration: " + e.getMessage());
            return null;
        }

        return new LegacyScanResult(legacyFiles, anyHashedExists);
    }

    private static boolean ensureLegacyMigrationMarkers(
            Path claimMarker,
            Path inProgressMarker,
            boolean resuming,
            String legacyScope,
            String hashedScope,
            Consumer<String> warnLogger)
    {
        if (Files.exists(claimMarker) == false &&
            writeMarkerAtomically(claimMarker,
                    "claimed_by=" + hashedScope + "\ntimestamp=" + Instant.now() + "\n",
                    warnLogger) == false)
        {
            return false;
        }

        if (resuming == false &&
            writeMarkerAtomically(inProgressMarker,
                    "legacy_scope=" + legacyScope + "\nhashed_scope=" + hashedScope + "\ntimestamp=" + Instant.now() + "\n",
                    warnLogger) == false)
        {
            return false;
        }

        return true;
    }

    private static boolean migrateLegacyTargetFile(
            Path dir,
            Path source,
            String targetName,
            boolean resuming,
            Set<String> previousFailedTargets,
            Function<Path, JsonValidationResult> effectiveValidator,
            Set<String> failedTargets,
            Set<String> unverifiedTargets,
            Consumer<String> warnLogger)
    {
        Path target = dir.resolve(targetName);
        boolean retryTarget = resuming && previousFailedTargets.contains(targetName);

        if (Files.exists(target) &&
            prepareExistingLegacyTarget(dir, target, targetName, resuming, retryTarget,
                    effectiveValidator, failedTargets, unverifiedTargets, warnLogger) == false)
        {
            return false;
        }

        try
        {
            copyAtomically(source, target);
            return true;
        }
        catch (IOException e)
        {
            failedTargets.add(targetName);
            warnLogger.accept("Failed to migrate legacy scoped file '" + source.getFileName() +
                    "' to '" + targetName + "': " + e.getMessage());
            return false;
        }
    }

    private static boolean prepareExistingLegacyTarget(
            Path dir,
            Path target,
            String targetName,
            boolean resuming,
            boolean retryTarget,
            Function<Path, JsonValidationResult> effectiveValidator,
            Set<String> failedTargets,
            Set<String> unverifiedTargets,
            Consumer<String> warnLogger)
    {
        if (Files.isRegularFile(target) == false)
        {
            failedTargets.add(targetName);
            warnLogger.accept("Existing target '" + targetName + "' is not a regular file; refusing to overwrite");
            return false;
        }

        if (retryTarget)
        {
            if (backupTargetIfRegular(dir, target, targetName, warnLogger) == false)
            {
                failedTargets.add(targetName);
                return false;
            }
            return true;
        }

        if (resuming == false)
        {
            return false;
        }

        JsonValidationResult validation = effectiveValidator.apply(target);

        if (validation == JsonValidationResult.VALID)
        {
            return false;
        }

        if (validation == JsonValidationResult.IO_ERROR)
        {
            unverifiedTargets.add(targetName);
            warnLogger.accept("Failed to validate existing target '" + targetName +
                    "' due to I/O error; refusing to overwrite");
            return false;
        }

        if (backupTargetIfRegular(dir, target, targetName, warnLogger) == false)
        {
            failedTargets.add(targetName);
            return false;
        }

        return true;
    }

    private static void finalizeLegacyMigration(
            Path inProgressMarker,
            Path completedMarker,
            String safeWorldName,
            String legacyScope,
            String hashedScope,
            int copied,
            Set<String> failedTargets,
            Set<String> unverifiedTargets,
            Consumer<String> infoLogger,
            Consumer<String> warnLogger)
    {
        if (failedTargets.isEmpty() && unverifiedTargets.isEmpty())
        {
            promoteMarkerAtomically(inProgressMarker, completedMarker, warnLogger);

            if (copied > 0)
            {
                infoLogger.accept("Migrated " + copied + " legacy non-ASCII scoped file(s) for '" + safeWorldName +
                        "' from '" + legacyScope + "' to '" + hashedScope + "'");
            }
            return;
        }

        StringBuilder markerContent = new StringBuilder();
        markerContent.append("legacy_scope=").append(legacyScope).append('\n');
        markerContent.append("hashed_scope=").append(hashedScope).append('\n');

        if (failedTargets.isEmpty() == false)
        {
            markerContent.append("failedTargets=").append(String.join(",", failedTargets)).append('\n');
        }

        markerContent.append("timestamp=").append(Instant.now()).append('\n');
        writeMarkerAtomically(inProgressMarker, markerContent.toString(), warnLogger);
        warnLogger.accept("Legacy non-ASCII scoped migration for '" + safeWorldName + "' to '" + hashedScope +
                "' had " + failedTargets.size() + " failure(s) and " + unverifiedTargets.size() +
                " unverified target(s); keeping in-progress marker for retry");
    }

    private static final class LegacyScanResult
    {
        final List<Path> legacyFiles;
        final boolean anyHashedExists;

        LegacyScanResult(List<Path> legacyFiles, boolean anyHashedExists)
        {
            this.legacyFiles = legacyFiles;
            this.anyHashedExists = anyHashedExists;
        }
    }

    public static void recoverSingleplayerScopedFilesIfNeeded(
            Path dir,
            String safeWorldName,
            Consumer<String> infoLogger,
            Consumer<String> warnLogger)
    {
        recoverSingleplayerScopedFilesIfNeeded(dir, safeWorldName, Collections.emptySet(), infoLogger, warnLogger);
    }

    public static void recoverSingleplayerScopedFilesIfNeeded(
            Path dir,
            String safeWorldName,
            Set<String> knownLocalScopes,
            Consumer<String> infoLogger,
            Consumer<String> warnLogger)
    {
        recoverSingleplayerScopedFilesIfNeeded(
                dir,
                safeWorldName,
                knownLocalScopes,
                StorageScopeFileResolver::validateJsonObjectFile,
                infoLogger,
                warnLogger);
    }

    static void recoverSingleplayerScopedFilesIfNeeded(
            Path dir,
            String safeWorldName,
            Set<String> knownLocalScopes,
            Function<Path, JsonValidationResult> validator,
            Consumer<String> infoLogger,
            Consumer<String> warnLogger)
    {
        if (dir == null || isBlank(safeWorldName) || Files.isDirectory(dir) == false)
        {
            return;
        }

        Path completedMarker = dir.resolve(SP_RECOVERED_PREFIX + safeWorldName);

        if (Files.exists(completedMarker))
        {
            return;
        }

        Path inProgressMarker = dir.resolve(SP_RECOVERING_PREFIX + safeWorldName);
        MarkerReadResult markerResult = readInProgressMarker(inProgressMarker);

        if (markerResult.exists && markerResult.readable == false)
        {
            warnLogger.accept("In-progress recovery marker '" + inProgressMarker.getFileName() +
                    "' is unreadable or not a regular file; failing closed without copying or writing completion marker");
            return;
        }

        boolean resuming = markerResult.exists;
        Set<String> previousFailedTargets = resuming ? parseFailedTargets(markerResult.values.get("failedTargets")) : Collections.emptySet();
        Map<String, Set<String>> previousDeferredByScope = resuming
                ? parseDeferredTargetsByScope(markerResult.values.get("deferredTargets"))
                : Collections.emptyMap();
        String pinnedScope = resuming ? markerResult.values.get("recovered_scope") : null;
        Function<Path, JsonValidationResult> effectiveValidator =
                validator != null ? validator : StorageScopeFileResolver::validateJsonObjectFile;

        SingleplayerScanResult scan = scanSingleplayerRecoveryCandidates(
                dir, safeWorldName, knownLocalScopes, pinnedScope, effectiveValidator, warnLogger);

        if (scan == null)
        {
            return;
        }

        if (scan.discoveryIoErrors > 0)
        {
            writeDeferredDiscoveryMarker(dir, inProgressMarker, safeWorldName, pinnedScope,
                    previousFailedTargets, previousDeferredByScope, scan, warnLogger);
            return;
        }

        if (scan.groups.isEmpty())
        {
            if (isBlank(pinnedScope) == false)
            {
                warnLogger.accept("Pinned singleplayer recovery scope '" + pinnedScope + "' in '" +
                        inProgressMarker.getFileName() + "' for '" + safeWorldName +
                        "' is currently unavailable; refusing to switch to another scope group. " +
                        "Delete '" + inProgressMarker.getFileName() + "' to restart recovery.");
            }
            return;
        }

        String chosenScope = selectBestRecoveryScope(scan.groups, pinnedScope);
        warnOtherRecoveryScopes(scan.groups, chosenScope, safeWorldName, warnLogger);

        RecoveryExecutionResult exec = recoverSelectedScopeEntries(
                dir, safeWorldName, scan.groups.get(chosenScope), chosenScope, pinnedScope,
                resuming, previousFailedTargets, previousDeferredByScope, warnLogger);

        finalizeSingleplayerRecovery(inProgressMarker, completedMarker, safeWorldName,
                chosenScope, pinnedScope, resuming, previousFailedTargets, exec, infoLogger, warnLogger);
    }

    private static String deriveUnscopedTargetName(String safeWorldName, @Nullable String dimId)
    {
        return dimId == null
                ? FILE_PREFIX + safeWorldName + ".json"
                : FILE_PREFIX + safeWorldName + "_dim_" + dimId + ".json";
    }

    @Nullable
    private static SingleplayerScanResult scanSingleplayerRecoveryCandidates(
            Path dir,
            String safeWorldName,
            Set<String> knownLocalScopes,
            @Nullable String pinnedScope,
            Function<Path, JsonValidationResult> effectiveValidator,
            Consumer<String> warnLogger)
    {
        Set<String> allowedScopes = knownLocalScopes != null ? knownLocalScopes : Collections.emptySet();
        List<String> sortedKnownScopes = new ArrayList<>(allowedScopes);
        sortedKnownScopes.sort(Comparator.comparingInt(String::length).reversed().thenComparing(String::compareTo));

        String prefix = FILE_PREFIX + safeWorldName + "_server_";
        SingleplayerScanResult result = new SingleplayerScanResult();

        try (Stream<Path> entries = Files.list(dir))
        {
            for (Path path : entries.toList())
            {
                scanSingleRecoveryCandidate(dir, path, prefix, safeWorldName, allowedScopes,
                        sortedKnownScopes, pinnedScope, effectiveValidator, result, warnLogger);
            }
        }
        catch (IOException | UncheckedIOException e)
        {
            warnLogger.accept("Failed to scan storage directory '" + dir + "' for singleplayer recovery: " + e.getMessage());
            return null;
        }

        return result;
    }

    private static void scanSingleRecoveryCandidate(
            Path dir,
            Path path,
            String prefix,
            String safeWorldName,
            Set<String> allowedScopes,
            List<String> sortedKnownScopes,
            @Nullable String pinnedScope,
            Function<Path, JsonValidationResult> effectiveValidator,
            SingleplayerScanResult result,
            Consumer<String> warnLogger) throws IOException
    {
        if (Files.isRegularFile(path) == false)
        {
            return;
        }

        String fileName = path.getFileName().toString();

        if (fileName.startsWith(prefix) == false || fileName.endsWith(".json") == false)
        {
            return;
        }

        String middle = fileName.substring(prefix.length(), fileName.length() - ".json".length());
        ParsedScopedName parsed = parseRecoverableScopedName(
                middle, allowedScopes, sortedKnownScopes, fileName, warnLogger);

        if (parsed == null || (isBlank(pinnedScope) == false && pinnedScope.equals(parsed.scope) == false))
        {
            return;
        }

        JsonValidationResult validation = effectiveValidator.apply(path);

        if (validation == JsonValidationResult.INVALID_SYNTAX_OR_EMPTY)
        {
            warnLogger.accept("Skipping empty or invalid JSON candidate '" + fileName +
                    "' during singleplayer recovery for '" + safeWorldName + "'");
            return;
        }

        if (validation == JsonValidationResult.IO_ERROR)
        {
            recordDiscoveryIoError(dir, path, safeWorldName, parsed, pinnedScope, result, warnLogger);
            return;
        }

        long lastModified = Files.getLastModifiedTime(path).toMillis();
        long size = Files.size(path);
        result.groups.computeIfAbsent(parsed.scope, k -> new ArrayList<>())
                .add(new ScopedEntry(path, parsed.dimId, lastModified, size));
    }

    private static void recordDiscoveryIoError(
            Path dir,
            Path path,
            String safeWorldName,
            ParsedScopedName parsed,
            @Nullable String pinnedScope,
            SingleplayerScanResult result,
            Consumer<String> warnLogger)
    {
        String derivedTarget = deriveUnscopedTargetName(safeWorldName, parsed.dimId);
        Path target = dir.resolve(derivedTarget);
        boolean targetAlreadyNewerOrEqual = false;

        try
        {
            if (Files.exists(target))
            {
                long candidateTime = Files.getLastModifiedTime(path).toMillis();
                long targetTime = Files.getLastModifiedTime(target).toMillis();
                targetAlreadyNewerOrEqual = targetTime >= candidateTime;
            }
        }
        catch (IOException ignore)
        {
            targetAlreadyNewerOrEqual = false;
        }

        if (targetAlreadyNewerOrEqual == false)
        {
            if (isBlank(pinnedScope) == false)
            {
                result.discoveryFailedTargets.add(derivedTarget);
            }
            else
            {
                result.discoveryFailedByScope.computeIfAbsent(parsed.scope, k -> new LinkedHashSet<>()).add(derivedTarget);
            }
        }

        ++result.discoveryIoErrors;
        warnLogger.accept("Transient I/O error reading singleplayer recovery candidate '" + path.getFileName() +
                "' for '" + safeWorldName + "'; aborting pass without copying");
    }

    private static void collectNewerTargets(Path dir, String safeWorldName, @Nullable List<ScopedEntry> entries, Set<String> out)
    {
        if (entries == null)
        {
            return;
        }

        for (ScopedEntry scoped : entries)
        {
            String derivedTarget = deriveUnscopedTargetName(safeWorldName, scoped.dimId);
            Path target = dir.resolve(derivedTarget);

            try
            {
                if (Files.exists(target) == false ||
                    scoped.lastModifiedMillis > Files.getLastModifiedTime(target).toMillis())
                {
                    out.add(derivedTarget);
                }
            }
            catch (IOException e)
            {
                out.add(derivedTarget);
            }
        }
    }

    private static void writeDeferredDiscoveryMarker(
            Path dir,
            Path inProgressMarker,
            String safeWorldName,
            @Nullable String pinnedScope,
            Set<String> previousFailedTargets,
            Map<String, Set<String>> previousDeferredByScope,
            SingleplayerScanResult scan,
            Consumer<String> warnLogger)
    {
        Set<String> merged = new LinkedHashSet<>(previousFailedTargets);
        Map<String, Set<String>> mergedDeferred = new LinkedHashMap<>();

        for (Map.Entry<String, Set<String>> entry : previousDeferredByScope.entrySet())
        {
            mergedDeferred.put(entry.getKey(), new LinkedHashSet<>(entry.getValue()));
        }

        if (isBlank(pinnedScope) == false)
        {
            merged.addAll(scan.discoveryFailedTargets);
            collectNewerTargets(dir, safeWorldName, scan.groups.get(pinnedScope), merged);
        }
        else
        {
            for (Map.Entry<String, Set<String>> entry : scan.discoveryFailedByScope.entrySet())
            {
                mergedDeferred.computeIfAbsent(entry.getKey(), k -> new LinkedHashSet<>()).addAll(entry.getValue());
            }

            for (Map.Entry<String, List<ScopedEntry>> groupEntry : scan.groups.entrySet())
            {
                Set<String> scopeTargets = mergedDeferred.computeIfAbsent(groupEntry.getKey(), k -> new LinkedHashSet<>());
                collectNewerTargets(dir, safeWorldName, groupEntry.getValue(), scopeTargets);
            }
        }

        StringBuilder markerContent = new StringBuilder();

        if (isBlank(pinnedScope) == false)
        {
            markerContent.append("recovered_scope=").append(pinnedScope).append('\n');
        }

        if (merged.isEmpty() == false)
        {
            markerContent.append("failedTargets=").append(String.join(",", merged)).append('\n');
        }

        String serializedDeferred = formatDeferredTargetsByScope(mergedDeferred);

        if (serializedDeferred.isEmpty() == false)
        {
            markerContent.append("deferredTargets=").append(serializedDeferred).append('\n');
        }

        markerContent.append("timestamp=").append(Instant.now()).append('\n');
        writeMarkerAtomically(inProgressMarker, markerContent.toString(), warnLogger);
        warnLogger.accept("Singleplayer recovery for '" + safeWorldName + "' encountered " +
                scan.discoveryIoErrors + " discovery I/O error(s); deferred without copying");
    }

    private static String selectBestRecoveryScope(Map<String, List<ScopedEntry>> groups, @Nullable String pinnedScope)
    {
        if (isBlank(pinnedScope) == false)
        {
            return pinnedScope;
        }

        String chosenScope = null;
        boolean chosenHasDim = false;
        long chosenNewest = Long.MIN_VALUE;

        for (Map.Entry<String, List<ScopedEntry>> entry : groups.entrySet())
        {
            boolean groupHasDim = false;
            long groupNewest = Long.MIN_VALUE;

            for (ScopedEntry scoped : entry.getValue())
            {
                if (scoped.dimId != null)
                {
                    groupHasDim = true;
                }
                if (scoped.lastModifiedMillis > groupNewest)
                {
                    groupNewest = scoped.lastModifiedMillis;
                }
            }

            if (isBetterRecoveryScope(entry.getKey(), groupHasDim, groupNewest, chosenScope, chosenHasDim, chosenNewest))
            {
                chosenScope = entry.getKey();
                chosenHasDim = groupHasDim;
                chosenNewest = groupNewest;
            }
        }

        return chosenScope;
    }

    private static boolean isBetterRecoveryScope(
            String candidateScope,
            boolean candidateHasDim,
            long candidateNewest,
            @Nullable String chosenScope,
            boolean chosenHasDim,
            long chosenNewest)
    {
        if (chosenScope == null)
        {
            return true;
        }
        if (candidateHasDim != chosenHasDim)
        {
            return candidateHasDim;
        }
        if (candidateNewest != chosenNewest)
        {
            return candidateNewest > chosenNewest;
        }
        return candidateScope.compareTo(chosenScope) < 0;
    }

    private static void warnOtherRecoveryScopes(
            Map<String, List<ScopedEntry>> groups,
            String chosenScope,
            String safeWorldName,
            Consumer<String> warnLogger)
    {
        if (groups.size() <= 1)
        {
            return;
        }

        List<String> others = new ArrayList<>();

        for (String candidate : groups.keySet())
        {
            if (candidate.equals(chosenScope) == false)
            {
                others.add(candidate);
            }
        }

        others.sort(String::compareTo);
        warnLogger.accept("Multiple scoped storage groups found for singleplayer world '" + safeWorldName +
                "'; recovering scope '" + chosenScope + "' and leaving other candidate scope(s) untouched: " +
                String.join(", ", others));
    }

    private static RecoveryExecutionResult recoverSelectedScopeEntries(
            Path dir,
            String safeWorldName,
            List<ScopedEntry> selectedEntries,
            String chosenScope,
            @Nullable String pinnedScope,
            boolean resuming,
            Set<String> previousFailedTargets,
            Map<String, Set<String>> previousDeferredByScope,
            Consumer<String> warnLogger)
    {
        selectedEntries.sort(Comparator.comparing(e -> e.file.getFileName().toString()));
        Set<String> chosenDeferredTargets = previousDeferredByScope.getOrDefault(chosenScope, Collections.emptySet());
        RecoveryExecutionResult exec = new RecoveryExecutionResult();

        for (ScopedEntry entry : selectedEntries)
        {
            String targetName = deriveUnscopedTargetName(safeWorldName, entry.dimId);
            Path target = dir.resolve(targetName);
            boolean retryTarget = resuming &&
                    ((isBlank(pinnedScope) == false && previousFailedTargets.contains(targetName)) ||
                     chosenDeferredTargets.contains(targetName));

            recoverSingleEntry(dir, entry, target, targetName, retryTarget, exec, warnLogger);
        }

        return exec;
    }

    private static void recoverSingleEntry(
            Path dir,
            ScopedEntry entry,
            Path target,
            String targetName,
            boolean retryTarget,
            RecoveryExecutionResult exec,
            Consumer<String> warnLogger)
    {
        try
        {
            boolean targetExists = Files.exists(target);

            if (targetExists && Files.isRegularFile(target) == false)
            {
                exec.failedTargets.add(targetName);
                warnLogger.accept("Existing target '" + targetName + "' is not a regular file; refusing to overwrite");
                return;
            }

            boolean shouldCopy = targetExists == false ||
                    retryTarget ||
                    (entry.size > 0L && entry.lastModifiedMillis > Files.getLastModifiedTime(target).toMillis());

            if (shouldCopy == false)
            {
                exec.resolvedTargets.add(targetName);
                ++exec.processed;
                return;
            }

            if (targetExists && backupTargetIfRegular(dir, target, targetName, warnLogger) == false)
            {
                exec.failedTargets.add(targetName);
                return;
            }

            copyAtomically(entry.file, target);
            exec.resolvedTargets.add(targetName);
            ++exec.recovered;
            ++exec.processed;
        }
        catch (IOException e)
        {
            exec.failedTargets.add(targetName);
            warnLogger.accept("Failed to recover singleplayer storage file '" + entry.file.getFileName() +
                    "' to '" + targetName + "': " + e.getMessage());
        }
    }

    private static void finalizeSingleplayerRecovery(
            Path inProgressMarker,
            Path completedMarker,
            String safeWorldName,
            String chosenScope,
            @Nullable String pinnedScope,
            boolean resuming,
            Set<String> previousFailedTargets,
            RecoveryExecutionResult exec,
            Consumer<String> infoLogger,
            Consumer<String> warnLogger)
    {
        if (isBlank(pinnedScope) == false && resuming)
        {
            for (String prev : previousFailedTargets)
            {
                if (exec.resolvedTargets.contains(prev) == false)
                {
                    exec.failedTargets.add(prev);
                }
            }
        }

        if (exec.failedTargets.isEmpty() && exec.processed > 0)
        {
            if (writeMarkerAtomically(completedMarker,
                    "recovered_scope=" + chosenScope + "\ntimestamp=" + Instant.now() + "\n",
                    warnLogger))
            {
                deleteQuietly(inProgressMarker);
            }

            if (exec.recovered > 0)
            {
                infoLogger.accept("Recovered " + exec.recovered + " singleplayer storage file(s) for '" + safeWorldName +
                        "' from scope '" + chosenScope + "'");
            }
        }
        else if (exec.failedTargets.isEmpty() == false)
        {
            writeMarkerAtomically(inProgressMarker,
                    "recovered_scope=" + chosenScope + "\nfailedTargets=" + String.join(",", exec.failedTargets) +
                            "\ntimestamp=" + Instant.now() + "\n",
                    warnLogger);
            warnLogger.accept("Singleplayer recovery for '" + safeWorldName + "' had " + exec.failedTargets.size() +
                    " copy failure(s); skipping completion marker");
        }
    }

    private static final class SingleplayerScanResult
    {
        final Map<String, List<ScopedEntry>> groups = new LinkedHashMap<>();
        final Set<String> discoveryFailedTargets = new LinkedHashSet<>();
        final Map<String, Set<String>> discoveryFailedByScope = new LinkedHashMap<>();
        int discoveryIoErrors;
    }

    private static final class RecoveryExecutionResult
    {
        final Set<String> failedTargets = new LinkedHashSet<>();
        final Set<String> resolvedTargets = new LinkedHashSet<>();
        int recovered;
        int processed;
    }

    private static boolean backupTargetIfRegular(
            Path dir,
            Path target,
            String targetName,
            Consumer<String> warnLogger)
    {
        if (Files.isRegularFile(target) == false)
        {
            warnLogger.accept("Existing target '" + targetName + "' is not a regular file; refusing to overwrite");
            return false;
        }

        Path backup = dir.resolve(targetName + ".pre-recovery.bak");

        if (Files.exists(backup))
        {
            if (Files.isRegularFile(backup) == false)
            {
                warnLogger.accept("Backup path '" + backup.getFileName() +
                        "' exists and is not a regular file; refusing to overwrite '" + targetName + "'");
                return false;
            }

            try
            {
                if (Files.mismatch(backup, target) == -1L)
                {
                    return true;
                }

                long ts = System.currentTimeMillis();
                Path uniqueBackup = dir.resolve(targetName + ".pre-recovery-" + ts + ".bak");
                int counter = 1;

                while (Files.exists(uniqueBackup))
                {
                    uniqueBackup = dir.resolve(targetName + ".pre-recovery-" + ts + "-" + counter + ".bak");
                    ++counter;
                }

                copyAtomically(target, uniqueBackup);
                warnLogger.accept("Existing backup '" + backup.getFileName() + "' differs from current '" +
                        targetName + "'; saved newer target content to '" + uniqueBackup.getFileName() + "'");
                return true;
            }
            catch (IOException e)
            {
                warnLogger.accept("Failed to create unique pre-recovery backup for '" + targetName + "': " + e.getMessage());
                return false;
            }
        }

        try
        {
            copyAtomically(target, backup);
            warnLogger.accept("Created pre-recovery backup '" + backup.getFileName() + "' before replacing '" + targetName + "'");
            return true;
        }
        catch (IOException e)
        {
            warnLogger.accept("Failed to create pre-recovery backup '" + backup.getFileName() + "': " + e.getMessage());
            return false;
        }
    }

    @Nullable
    private static ParsedScopedName parseRecoverableScopedName(
            String middle,
            Set<String> knownLocalScopes,
            List<String> sortedKnownScopes,
            String fileName,
            Consumer<String> warnLogger)
    {
        if (middle.isEmpty())
        {
            return null;
        }

        if (SANITIZED_UUID_PATTERN.matcher(middle).matches() || knownLocalScopes.contains(middle))
        {
            return new ParsedScopedName(middle, null);
        }

        for (String knownScope : sortedKnownScopes)
        {
            String withDim = knownScope + "_dim_";

            if (middle.startsWith(withDim))
            {
                String tail = middle.substring(withDim.length());

                if (isValidDimTail(tail))
                {
                    return new ParsedScopedName(knownScope, tail);
                }

                warnLogger.accept("Skipping scoped storage file '" + fileName + "' with unparseable dimension tail '" + tail + "'");
                return null;
            }
        }

        if (middle.length() > 41 && "_dim_".equals(middle.substring(36, 41)))
        {
            String uuidPrefix = middle.substring(0, 36);

            if (SANITIZED_UUID_PATTERN.matcher(uuidPrefix).matches())
            {
                String tail = middle.substring(41);

                if (isValidDimTail(tail))
                {
                    return new ParsedScopedName(uuidPrefix, tail);
                }

                warnLogger.accept("Skipping scoped storage file '" + fileName + "' with unparseable dimension tail '" + tail + "'");
                return null;
            }
        }

        return null;
    }

    private static boolean isValidDimTail(String tail)
    {
        if (tail.isEmpty() || tail.contains("..") || tail.indexOf('/') >= 0 || tail.indexOf('\\') >= 0)
        {
            return false;
        }

        return DIM_TAIL_PATTERN.matcher(tail).matches();
    }

    static JsonValidationResult validateJsonFromReader(Reader reader)
    {
        try
        {
            JsonElement element = JsonParser.parseReader(reader);
            return element != null && element.isJsonObject()
                    ? JsonValidationResult.VALID
                    : JsonValidationResult.INVALID_SYNTAX_OR_EMPTY;
        }
        catch (JsonIOException e)
        {
            return e.getCause() instanceof CharacterCodingException
                    ? JsonValidationResult.INVALID_SYNTAX_OR_EMPTY
                    : JsonValidationResult.IO_ERROR;
        }
        catch (JsonParseException e)
        {
            return JsonValidationResult.INVALID_SYNTAX_OR_EMPTY;
        }
    }

    static JsonValidationResult validateJsonObjectFile(Path path)
    {
        try
        {
            if (Files.isRegularFile(path) == false || Files.size(path) <= 0L)
            {
                return JsonValidationResult.INVALID_SYNTAX_OR_EMPTY;
            }

            try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8))
            {
                return validateJsonFromReader(reader);
            }
        }
        catch (CharacterCodingException e)
        {
            return JsonValidationResult.INVALID_SYNTAX_OR_EMPTY;
        }
        catch (IOException e)
        {
            return JsonValidationResult.IO_ERROR;
        }
    }

    @Nullable
    private static String readMarkerValue(Path marker, String key)
    {
        String prefix = key + "=";

        try
        {
            for (String line : Files.readAllLines(marker, StandardCharsets.UTF_8))
            {
                if (line.startsWith(prefix))
                {
                    return line.substring(prefix.length()).strip();
                }
            }
        }
        catch (IOException ignore)
        {
            return null;
        }

        return null;
    }

    private static MarkerReadResult readInProgressMarker(Path marker)
    {
        if (Files.notExists(marker, LinkOption.NOFOLLOW_LINKS))
        {
            return MarkerReadResult.absent();
        }

        if (Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS) == false)
        {
            return MarkerReadResult.unreadable();
        }

        Map<String, String> values = new LinkedHashMap<>();

        try
        {
            for (String line : Files.readAllLines(marker, StandardCharsets.UTF_8))
            {
                int idx = line.indexOf('=');

                if (idx > 0)
                {
                    values.put(line.substring(0, idx).strip(), line.substring(idx + 1).strip());
                }
            }

            return MarkerReadResult.readable(values);
        }
        catch (IOException e)
        {
            return MarkerReadResult.unreadable();
        }
    }

    private static String formatDeferredTargetsByScope(Map<String, Set<String>> byScope)
    {
        List<String> parts = new ArrayList<>();

        for (Map.Entry<String, Set<String>> entry : byScope.entrySet())
        {
            if (entry.getValue().isEmpty() == false)
            {
                parts.add(entry.getKey() + ":" + String.join("|", entry.getValue()));
            }
        }

        return String.join(";", parts);
    }

    private static Map<String, Set<String>> parseDeferredTargetsByScope(@Nullable String value)
    {
        if (value == null || value.isBlank())
        {
            return Collections.emptyMap();
        }

        Map<String, Set<String>> result = new LinkedHashMap<>();

        for (String group : value.split(";"))
        {
            int colon = group.indexOf(':');

            if (colon <= 0 || colon >= group.length() - 1)
            {
                continue;
            }

            String scope = group.substring(0, colon).strip();
            String targetsPart = group.substring(colon + 1).strip();

            if (scope.isEmpty() || targetsPart.isEmpty())
            {
                continue;
            }

            Set<String> targets = result.computeIfAbsent(scope, k -> new LinkedHashSet<>());

            for (String target : targetsPart.split("\\|"))
            {
                String trimmed = target.strip();

                if (trimmed.isEmpty() == false)
                {
                    targets.add(trimmed);
                }
            }
        }

        return result;
    }

    private static Set<String> parseFailedTargets(@Nullable String value)
    {
        if (value == null || value.isBlank())
        {
            return Collections.emptySet();
        }

        Set<String> targets = new HashSet<>();

        for (String part : value.split(","))
        {
            String trimmed = part.strip();

            if (trimmed.isEmpty() == false)
            {
                targets.add(trimmed);
            }
        }

        return targets;
    }

    private static Set<String> readFailedTargets(Path marker)
    {
        return parseFailedTargets(readMarkerValue(marker, "failedTargets"));
    }

    private static void addKnownScopeVariants(Set<String> target, @Nullable String raw)
    {
        if (raw == null)
        {
            return;
        }

        String stripped = raw.strip();

        if (stripped.isBlank())
        {
            return;
        }

        String hashed = StorageScopeState.sanitizeScopeName(stripped);
        String legacy = StorageScopeState.sanitizeLegacyScopeName(stripped);

        if (hashed != null)
        {
            target.add(hashed);
        }

        if (legacy != null)
        {
            target.add(legacy);
        }
    }

    private static void copyAtomically(Path source, Path target) throws IOException
    {
        Path dir = target.getParent();
        Path temp = Files.createTempFile(dir, ".tmp_", ".tmp");

        try
        {
            Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING);
            moveAtomically(temp, target);
        }
        catch (IOException e)
        {
            deleteQuietly(temp);
            throw e;
        }
    }

    private static boolean writeMarkerAtomically(Path marker, String content, Consumer<String> warnLogger)
    {
        Path dir = marker.getParent();
        Path temp = null;

        try
        {
            temp = Files.createTempFile(dir, ".tmp_marker_", ".tmp");
            Files.writeString(temp, content, StandardCharsets.UTF_8);
            moveAtomically(temp, marker);
            return true;
        }
        catch (IOException e)
        {
            if (temp != null)
            {
                deleteQuietly(temp);
            }

            warnLogger.accept("Failed to write storage scope marker '" + marker.getFileName() + "': " + e.getMessage());
            return false;
        }
    }

    private static void promoteMarkerAtomically(Path inProgressMarker, Path completedMarker, Consumer<String> warnLogger)
    {
        try
        {
            moveAtomically(inProgressMarker, completedMarker);
        }
        catch (IOException e)
        {
            warnLogger.accept("Failed to promote storage scope marker '" + inProgressMarker.getFileName() +
                    "' to '" + completedMarker.getFileName() + "': " + e.getMessage());
        }
    }

    private static void moveAtomically(Path source, Path target) throws IOException
    {
        try
        {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }
        catch (AtomicMoveNotSupportedException e)
        {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static boolean deleteQuietly(Path path)
    {
        try
        {
            return Files.deleteIfExists(path);
        }
        catch (IOException ignore)
        {
            return false;
        }
    }

    private static boolean isBlank(@Nullable String value)
    {
        return value == null || value.isBlank();
    }

    enum JsonValidationResult
    {
        VALID,
        INVALID_SYNTAX_OR_EMPTY,
        IO_ERROR
    }

    private static final class ParsedScopedName
    {
        final String scope;
        @Nullable final String dimId;

        ParsedScopedName(String scope, @Nullable String dimId)
        {
            this.scope = scope;
            this.dimId = dimId;
        }
    }

    private static final class MarkerReadResult
    {
        final boolean exists;
        final boolean readable;
        final Map<String, String> values;

        private MarkerReadResult(boolean exists, boolean readable, Map<String, String> values)
        {
            this.exists = exists;
            this.readable = readable;
            this.values = values;
        }

        static MarkerReadResult absent()
        {
            return new MarkerReadResult(false, true, Collections.emptyMap());
        }

        static MarkerReadResult unreadable()
        {
            return new MarkerReadResult(true, false, Collections.emptyMap());
        }

        static MarkerReadResult readable(Map<String, String> values)
        {
            return new MarkerReadResult(true, true, values);
        }
    }

    private static final class ScopedEntry
    {
        final Path file;
        @Nullable final String dimId;
        final long lastModifiedMillis;
        final long size;

        ScopedEntry(Path file, @Nullable String dimId, long lastModifiedMillis, long size)
        {
            this.file = file;
            this.dimId = dimId;
            this.lastModifiedMillis = lastModifiedMillis;
            this.size = size;
        }
    }
}
