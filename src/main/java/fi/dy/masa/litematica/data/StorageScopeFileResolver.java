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

        if (Files.exists(claimMarker))
        {
            if (Files.isRegularFile(claimMarker) == false)
            {
                warnLogger.accept("Legacy non-ASCII claim marker '" + claimMarker.getFileName() +
                        "' is not a regular file; refusing migration");
                return;
            }

            String claimedBy = readMarkerValue(claimMarker, "claimed_by");

            if (hashedScope.equals(claimedBy) == false)
            {
                warnLogger.accept("Legacy non-ASCII claim marker '" + claimMarker.getFileName() +
                        "' has owner '" + claimedBy + "' (expected '" + hashedScope + "'); refusing migration");
                return;
            }
        }

        Path inProgressMarker = dir.resolve(LEGACY_MIGRATING_PREFIX + markerSuffix);
        boolean resuming = Files.exists(inProgressMarker);
        Set<String> previousFailedTargets = resuming ? readFailedTargets(inProgressMarker) : Collections.emptySet();

        String legacyGlobalName = FILE_PREFIX + safeWorldName + "_server_" + legacyScope + ".json";
        String legacyDimPrefix = FILE_PREFIX + safeWorldName + "_server_" + legacyScope + "_dim_";
        String hashedGlobalName = FILE_PREFIX + safeWorldName + "_server_" + hashedScope + ".json";
        String hashedDimPrefix = FILE_PREFIX + safeWorldName + "_server_" + hashedScope + "_dim_";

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
                    continue;
                }

                if (fileName.equals(legacyGlobalName) ||
                    (fileName.startsWith(legacyDimPrefix) && fileName.endsWith(".json")))
                {
                    legacyFiles.add(path);
                }
            }
        }
        catch (IOException | UncheckedIOException e)
        {
            warnLogger.accept("Failed to scan storage directory '" + dir + "' for legacy non-ASCII migration: " + e.getMessage());
            return;
        }

        if (resuming == false && anyHashedExists)
        {
            return;
        }

        if (legacyFiles.isEmpty())
        {
            return;
        }

        if (Files.exists(claimMarker) == false)
        {
            boolean claimWritten = writeMarkerAtomically(
                    claimMarker,
                    "claimed_by=" + hashedScope + "\ntimestamp=" + Instant.now() + "\n",
                    warnLogger);

            if (claimWritten == false)
            {
                return;
            }
        }

        if (resuming == false)
        {
            boolean markerWritten = writeMarkerAtomically(
                    inProgressMarker,
                    "legacy_scope=" + legacyScope + "\nhashed_scope=" + hashedScope + "\ntimestamp=" + Instant.now() + "\n",
                    warnLogger);

            if (markerWritten == false)
            {
                return;
            }
        }

        legacyFiles.sort(Comparator.comparing(p -> p.getFileName().toString()));
        int copied = 0;
        Set<String> failedTargets = new LinkedHashSet<>();
        Set<String> unverifiedTargets = new LinkedHashSet<>();

        for (Path source : legacyFiles)
        {
            String fileName = source.getFileName().toString();
            String targetName = fileName.equals(legacyGlobalName)
                    ? hashedGlobalName
                    : hashedDimPrefix + fileName.substring(legacyDimPrefix.length());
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
                warnLogger.accept("Failed to migrate legacy scoped file '" + fileName + "' to '" + targetName + "': " + e.getMessage());
            }
        }

        if (failedTargets.isEmpty() && unverifiedTargets.isEmpty())
        {
            promoteMarkerAtomically(inProgressMarker, completedMarker, warnLogger);

            if (copied > 0)
            {
                infoLogger.accept("Migrated " + copied + " legacy non-ASCII scoped file(s) for '" + safeWorldName +
                        "' from '" + legacyScope + "' to '" + hashedScope + "'");
            }
        }
        else
        {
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

        Set<String> allowedScopes = knownLocalScopes != null ? knownLocalScopes : Collections.emptySet();
        List<String> sortedKnownScopes = new ArrayList<>(allowedScopes);
        sortedKnownScopes.sort(Comparator.comparingInt(String::length).reversed().thenComparing(String::compareTo));

        String prefix = FILE_PREFIX + safeWorldName + "_server_";
        Map<String, List<ScopedEntry>> groups = new LinkedHashMap<>();
        Set<String> discoveryFailedTargets = new LinkedHashSet<>();
        Map<String, Set<String>> discoveryFailedByScope = new LinkedHashMap<>();
        int discoveryIoErrors = 0;

        try (Stream<Path> entries = Files.list(dir))
        {
            for (Path path : entries.toList())
            {
                if (Files.isRegularFile(path) == false)
                {
                    continue;
                }

                String fileName = path.getFileName().toString();

                if (fileName.startsWith(prefix) == false || fileName.endsWith(".json") == false)
                {
                    continue;
                }

                String middle = fileName.substring(prefix.length(), fileName.length() - ".json".length());
                ParsedScopedName parsed = parseRecoverableScopedName(
                        middle, allowedScopes, sortedKnownScopes, fileName, warnLogger);

                if (parsed == null)
                {
                    continue;
                }

                if (isBlank(pinnedScope) == false && pinnedScope.equals(parsed.scope) == false)
                {
                    continue;
                }

                JsonValidationResult validation = effectiveValidator.apply(path);

                if (validation == JsonValidationResult.INVALID_SYNTAX_OR_EMPTY)
                {
                    warnLogger.accept("Skipping empty or invalid JSON candidate '" + fileName +
                            "' during singleplayer recovery for '" + safeWorldName + "'");
                    continue;
                }

                if (validation == JsonValidationResult.IO_ERROR)
                {
                    String derivedTarget = parsed.dimId == null
                            ? FILE_PREFIX + safeWorldName + ".json"
                            : FILE_PREFIX + safeWorldName + "_dim_" + parsed.dimId + ".json";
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
                            discoveryFailedTargets.add(derivedTarget);
                        }
                        else
                        {
                            discoveryFailedByScope.computeIfAbsent(parsed.scope, k -> new LinkedHashSet<>()).add(derivedTarget);
                        }
                    }

                    ++discoveryIoErrors;
                    warnLogger.accept("Transient I/O error reading singleplayer recovery candidate '" + fileName +
                            "' for '" + safeWorldName + "'; aborting pass without copying");
                    continue;
                }

                long lastModified = Files.getLastModifiedTime(path).toMillis();
                long size = Files.size(path);

                groups.computeIfAbsent(parsed.scope, k -> new ArrayList<>())
                        .add(new ScopedEntry(path, parsed.dimId, lastModified, size));
            }
        }
        catch (IOException | UncheckedIOException e)
        {
            warnLogger.accept("Failed to scan storage directory '" + dir + "' for singleplayer recovery: " + e.getMessage());
            return;
        }

        if (discoveryIoErrors > 0)
        {
            Set<String> merged = new LinkedHashSet<>(previousFailedTargets);
            Map<String, Set<String>> mergedDeferred = new LinkedHashMap<>();

            for (Map.Entry<String, Set<String>> entry : previousDeferredByScope.entrySet())
            {
                mergedDeferred.put(entry.getKey(), new LinkedHashSet<>(entry.getValue()));
            }

            if (isBlank(pinnedScope) == false)
            {
                merged.addAll(discoveryFailedTargets);
                List<ScopedEntry> pinnedEntries = groups.get(pinnedScope);

                if (pinnedEntries != null)
                {
                    for (ScopedEntry scoped : pinnedEntries)
                    {
                        String derivedTarget = scoped.dimId == null
                                ? FILE_PREFIX + safeWorldName + ".json"
                                : FILE_PREFIX + safeWorldName + "_dim_" + scoped.dimId + ".json";
                        Path target = dir.resolve(derivedTarget);

                        try
                        {
                            if (Files.exists(target) == false ||
                                scoped.lastModifiedMillis > Files.getLastModifiedTime(target).toMillis())
                            {
                                merged.add(derivedTarget);
                            }
                        }
                        catch (IOException e)
                        {
                            merged.add(derivedTarget);
                        }
                    }
                }
            }
            else
            {
                for (Map.Entry<String, Set<String>> entry : discoveryFailedByScope.entrySet())
                {
                    mergedDeferred.computeIfAbsent(entry.getKey(), k -> new LinkedHashSet<>()).addAll(entry.getValue());
                }

                for (Map.Entry<String, List<ScopedEntry>> groupEntry : groups.entrySet())
                {
                    for (ScopedEntry scoped : groupEntry.getValue())
                    {
                        String derivedTarget = scoped.dimId == null
                                ? FILE_PREFIX + safeWorldName + ".json"
                                : FILE_PREFIX + safeWorldName + "_dim_" + scoped.dimId + ".json";
                        Path target = dir.resolve(derivedTarget);

                        try
                        {
                            if (Files.exists(target) == false ||
                                scoped.lastModifiedMillis > Files.getLastModifiedTime(target).toMillis())
                            {
                                mergedDeferred.computeIfAbsent(groupEntry.getKey(), k -> new LinkedHashSet<>()).add(derivedTarget);
                            }
                        }
                        catch (IOException e)
                        {
                            mergedDeferred.computeIfAbsent(groupEntry.getKey(), k -> new LinkedHashSet<>()).add(derivedTarget);
                        }
                    }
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
                    discoveryIoErrors + " discovery I/O error(s); deferred without copying");
            return;
        }

        if (groups.isEmpty())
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

        String chosenScope = null;

        if (isBlank(pinnedScope) == false)
        {
            chosenScope = pinnedScope;
        }
        else
        {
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

                boolean better = chosenScope == null ||
                        (groupHasDim && chosenHasDim == false) ||
                        (groupHasDim == chosenHasDim && groupNewest > chosenNewest) ||
                        (groupHasDim == chosenHasDim && groupNewest == chosenNewest && entry.getKey().compareTo(chosenScope) < 0);

                if (better)
                {
                    chosenScope = entry.getKey();
                    chosenHasDim = groupHasDim;
                    chosenNewest = groupNewest;
                }
            }
        }

        if (groups.size() > 1)
        {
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

        List<ScopedEntry> selectedEntries = groups.get(chosenScope);
        selectedEntries.sort(Comparator.comparing(e -> e.file.getFileName().toString()));
        Set<String> chosenDeferredTargets = previousDeferredByScope.getOrDefault(chosenScope, Collections.emptySet());
        int recovered = 0;
        int processed = 0;
        Set<String> failedTargets = new LinkedHashSet<>();
        Set<String> resolvedTargets = new LinkedHashSet<>();

        for (ScopedEntry entry : selectedEntries)
        {
            String targetName = entry.dimId == null
                    ? FILE_PREFIX + safeWorldName + ".json"
                    : FILE_PREFIX + safeWorldName + "_dim_" + entry.dimId + ".json";
            Path target = dir.resolve(targetName);
            boolean retryTarget = resuming &&
                    ((isBlank(pinnedScope) == false && previousFailedTargets.contains(targetName)) ||
                     chosenDeferredTargets.contains(targetName));

            try
            {
                boolean targetExists = Files.exists(target);

                if (targetExists && Files.isRegularFile(target) == false)
                {
                    failedTargets.add(targetName);
                    warnLogger.accept("Existing target '" + targetName + "' is not a regular file; refusing to overwrite");
                    continue;
                }

                boolean shouldCopy = targetExists == false ||
                        retryTarget ||
                        (entry.size > 0L && entry.lastModifiedMillis > Files.getLastModifiedTime(target).toMillis());

                if (shouldCopy == false)
                {
                    resolvedTargets.add(targetName);
                    ++processed;
                    continue;
                }

                if (targetExists)
                {
                    if (backupTargetIfRegular(dir, target, targetName, warnLogger) == false)
                    {
                        failedTargets.add(targetName);
                        continue;
                    }
                }

                copyAtomically(entry.file, target);
                resolvedTargets.add(targetName);
                ++recovered;
                ++processed;
            }
            catch (IOException e)
            {
                failedTargets.add(targetName);
                warnLogger.accept("Failed to recover singleplayer storage file '" + entry.file.getFileName() +
                        "' to '" + targetName + "': " + e.getMessage());
            }
        }

        if (isBlank(pinnedScope) == false && resuming)
        {
            for (String prev : previousFailedTargets)
            {
                if (resolvedTargets.contains(prev) == false)
                {
                    failedTargets.add(prev);
                }
            }
        }

        if (failedTargets.isEmpty() && processed > 0)
        {
            boolean written = writeMarkerAtomically(
                    completedMarker,
                    "recovered_scope=" + chosenScope + "\ntimestamp=" + Instant.now() + "\n",
                    warnLogger);

            if (written)
            {
                deleteQuietly(inProgressMarker);
            }

            if (recovered > 0)
            {
                infoLogger.accept("Recovered " + recovered + " singleplayer storage file(s) for '" + safeWorldName +
                        "' from scope '" + chosenScope + "'");
            }
        }
        else if (failedTargets.isEmpty() == false)
        {
            writeMarkerAtomically(
                    inProgressMarker,
                    "recovered_scope=" + chosenScope + "\nfailedTargets=" + String.join(",", failedTargets) +
                            "\ntimestamp=" + Instant.now() + "\n",
                    warnLogger);
            warnLogger.accept("Singleplayer recovery for '" + safeWorldName + "' had " + failedTargets.size() +
                    " copy failure(s); skipping completion marker");
        }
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

    private static void deleteQuietly(Path path)
    {
        try
        {
            Files.deleteIfExists(path);
        }
        catch (IOException ignore)
        {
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
