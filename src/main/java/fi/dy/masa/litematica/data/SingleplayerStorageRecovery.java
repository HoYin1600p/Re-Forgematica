package fi.dy.masa.litematica.data;

import fi.dy.masa.litematica.data.StorageScopeFileResolver.JsonValidationResult;
import fi.dy.masa.litematica.data.StorageScopeFileResolver.MarkerReadResult;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Package-private singleplayer recovery workflow extracted from {@link StorageScopeFileResolver}.
 */
final class SingleplayerStorageRecovery
{
    private static final Pattern SANITIZED_UUID_PATTERN =
            Pattern.compile("^[0-9a-f]{8}_[0-9a-f]{4}_[0-9a-f]{4}_[0-9a-f]{4}_[0-9a-f]{12}$");
    private static final Pattern DIM_TAIL_PATTERN =
            Pattern.compile("^(?:__fallback|[a-z0-9_.-]+_[a-z0-9_.-]+)$");

    private SingleplayerStorageRecovery()
    {
    }

    static void recoverIfNeeded(
            Path dir,
            String safeWorldName,
            Set<String> knownLocalScopes,
            Function<Path, JsonValidationResult> validator,
            Consumer<String> infoLogger,
            Consumer<String> warnLogger)
    {
        if (dir == null || StorageScopeFileResolver.isBlank(safeWorldName) || Files.isDirectory(dir) == false)
        {
            return;
        }

        Path completedMarker = dir.resolve(StorageScopeFileResolver.SP_RECOVERED_PREFIX + safeWorldName);

        if (Files.exists(completedMarker))
        {
            return;
        }

        Path inProgressMarker = dir.resolve(StorageScopeFileResolver.SP_RECOVERING_PREFIX + safeWorldName);
        MarkerReadResult markerResult = StorageScopeFileResolver.readInProgressMarker(inProgressMarker);

        if (markerResult.exists && markerResult.readable == false)
        {
            warnLogger.accept("In-progress recovery marker '" + inProgressMarker.getFileName() +
                    "' is unreadable or not a regular file; failing closed without copying or writing completion marker");
            return;
        }

        boolean resuming = markerResult.exists;
        Set<String> previousFailedTargets = resuming
                ? StorageScopeFileResolver.parseFailedTargets(markerResult.values.get("failedTargets"))
                : Collections.emptySet();
        Map<String, Set<String>> previousDeferredByScope = resuming
                ? parseDeferredTargetsByScope(markerResult.values.get("deferredTargets"))
                : Collections.emptyMap();
        String pinnedScope = resuming ? markerResult.values.get("recovered_scope") : null;
        Function<Path, JsonValidationResult> effectiveValidator =
                validator != null ? validator : StorageScopeFileResolver::validateJsonObjectFile;

        SingleplayerScanResult scan = scanCandidates(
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
            if (StorageScopeFileResolver.isBlank(pinnedScope) == false)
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
                ? StorageScopeFileResolver.FILE_PREFIX + safeWorldName + ".json"
                : StorageScopeFileResolver.FILE_PREFIX + safeWorldName + "_dim_" + dimId + ".json";
    }

    @Nullable
    private static SingleplayerScanResult scanCandidates(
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

        String prefix = StorageScopeFileResolver.FILE_PREFIX + safeWorldName + "_server_";
        SingleplayerScanResult result = new SingleplayerScanResult();

        try (Stream<Path> entries = Files.list(dir))
        {
            for (Path path : entries.toList())
            {
                scanSingleCandidate(dir, path, prefix, safeWorldName, allowedScopes,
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

    private static void scanSingleCandidate(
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

        if (parsed == null || (StorageScopeFileResolver.isBlank(pinnedScope) == false && pinnedScope.equals(parsed.scope) == false))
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
            if (StorageScopeFileResolver.isBlank(pinnedScope) == false)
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

        if (StorageScopeFileResolver.isBlank(pinnedScope) == false)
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

        if (StorageScopeFileResolver.isBlank(pinnedScope) == false)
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
        StorageScopeFileResolver.writeMarkerAtomically(inProgressMarker, markerContent.toString(), warnLogger);
        warnLogger.accept("Singleplayer recovery for '" + safeWorldName + "' encountered " +
                scan.discoveryIoErrors + " discovery I/O error(s); deferred without copying");
    }

    private static String selectBestRecoveryScope(Map<String, List<ScopedEntry>> groups, @Nullable String pinnedScope)
    {
        if (StorageScopeFileResolver.isBlank(pinnedScope) == false)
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
                    ((StorageScopeFileResolver.isBlank(pinnedScope) == false && previousFailedTargets.contains(targetName)) ||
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

            if (targetExists && StorageScopeFileResolver.backupTargetIfRegular(dir, target, targetName, warnLogger) == false)
            {
                exec.failedTargets.add(targetName);
                return;
            }

            StorageScopeFileResolver.copyAtomically(entry.file, target);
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
        if (StorageScopeFileResolver.isBlank(pinnedScope) == false && resuming)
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
            if (StorageScopeFileResolver.writeMarkerAtomically(completedMarker,
                    "recovered_scope=" + chosenScope + "\ntimestamp=" + Instant.now() + "\n",
                    warnLogger))
            {
                StorageScopeFileResolver.deleteQuietly(inProgressMarker);
            }

            if (exec.recovered > 0)
            {
                infoLogger.accept("Recovered " + exec.recovered + " singleplayer storage file(s) for '" + safeWorldName +
                        "' from scope '" + chosenScope + "'");
            }
        }
        else if (exec.failedTargets.isEmpty() == false)
        {
            StorageScopeFileResolver.writeMarkerAtomically(inProgressMarker,
                    "recovered_scope=" + chosenScope + "\nfailedTargets=" + String.join(",", exec.failedTargets) +
                            "\ntimestamp=" + Instant.now() + "\n",
                    warnLogger);
            warnLogger.accept("Singleplayer recovery for '" + safeWorldName + "' had " + exec.failedTargets.size() +
                    " copy failure(s); skipping completion marker");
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
