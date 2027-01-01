package fi.dy.masa.litematica.util;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * Pure-Java state machine for multiplayer backend server storage scoping.
 * Intentionally free of Minecraft and MaFgLib dependencies so it can be unit tested directly.
 */
public final class StorageScopeState
{
    public static final long PENDING_SCOPE_TTL_NANOS = 15_000_000_000L;

    private final LongSupplier nanoClock;

    @Nullable private String activeScope;
    @Nullable private String activeLegacyScope;
    @Nullable private String pendingScope;
    @Nullable private String pendingLegacyScope;
    @Nullable private WeakReference<Object> pendingConnectionRef;
    @Nullable private WeakReference<Object> pendingFromLoadedUnscopedConnectionRef;
    private long pendingExpiresAtNanos;
    private boolean keepScopeDuringTransfer;
    private boolean pendingFromLoadedUnscopedWorld;
    private boolean allowUnscopedMigrationForActiveScope;
    private boolean transferredFromLoadedUnscopedWorld;
    @Nullable private WeakReference<Object> lastHandledJoinTokenRef;

    public StorageScopeState()
    {
        this(System::nanoTime);
    }

    public StorageScopeState(LongSupplier nanoClock)
    {
        this.nanoClock = nanoClock != null ? nanoClock : System::nanoTime;
    }

    public static Set<String> parseConfiguredCommands(@Nullable String csv)
    {
        if (csv == null || csv.isBlank())
        {
            return Collections.emptySet();
        }

        Set<String> commands = new HashSet<>();
        String[] parts = csv.split(",");

        for (String part : parts)
        {
            String command = part.strip().toLowerCase(Locale.ROOT);

            if (command.startsWith("/"))
            {
                command = command.substring(1);
            }

            if (command.isBlank() == false)
            {
                commands.add(command);
            }
        }

        return commands;
    }

    @Nullable
    public static String parseTransferCommandTarget(@Nullable String message, Set<String> configuredCommands)
    {
        if (message == null || message.length() < 2 || message.charAt(0) != '/' ||
            configuredCommands == null || configuredCommands.isEmpty())
        {
            return null;
        }

        String trimmed = message.substring(1).strip();

        if (trimmed.isBlank())
        {
            return null;
        }

        String[] parts = trimmed.split("\\s+");

        if (parts.length == 0 || parts[0].isBlank())
        {
            return null;
        }

        String cmd = parts[0].toLowerCase(Locale.ROOT);

        if (commandRequiresArgument(cmd))
        {
            if (parts.length == 2)
            {
                String target = parts[1].toLowerCase(Locale.ROOT);
                if (configuredCommands.contains(target))
                {
                    return target;
                }
            }

            return null;
        }

        if (parts.length == 1 && configuredCommands.contains(cmd))
        {
            return cmd;
        }

        return null;
    }

    @Nullable
    private static String normalizeNonBlankLower(@Nullable String raw)
    {
        if (raw == null)
        {
            return null;
        }

        String lower = raw.strip().toLowerCase(Locale.ROOT);
        return lower.isBlank() ? null : lower;
    }

    @Nullable
    public static String sanitizeLegacyScopeName(@Nullable String raw)
    {
        String lower = normalizeNonBlankLower(raw);

        if (lower == null)
        {
            return null;
        }

        // Match MaFgLib FileUtils.generateSimpleSafeFileName: lower.replaceAll("\\W", "_")
        String legacy = lower.replaceAll("\\W", "_");
        return legacy.isEmpty() ? null : legacy;
    }

    @Nullable
    public static String sanitizeScopeName(@Nullable String raw)
    {
        String lower = normalizeNonBlankLower(raw);

        if (lower == null)
        {
            return null;
        }

        // Match MaFgLib FileUtils.generateSimpleSafeFileName: lower.replaceAll("\\W", "_")
        String legacy = lower.replaceAll("\\W", "_");
        boolean allAscii = true;

        for (int i = 0; i < lower.length(); ++i)
        {
            if (lower.charAt(i) >= 128)
            {
                allAscii = false;
                break;
            }
        }

        if (allAscii)
        {
            return legacy.isEmpty() ? null : legacy;
        }

        return legacy + "_" + sha256Hex8(lower);
    }

    @Nullable
    public synchronized String getActiveScope(boolean scopingEnabled, boolean integratedServer)
    {
        if (scopingEnabled == false || integratedServer)
        {
            return null;
        }

        return this.activeScope;
    }

    @Nullable
    public synchronized String getActiveLegacyScope(boolean scopingEnabled, boolean integratedServer)
    {
        if (scopingEnabled == false || integratedServer)
        {
            return null;
        }

        return this.activeLegacyScope;
    }

    public synchronized boolean isUnscopedMigrationAllowed(boolean scopingEnabled, boolean integratedServer)
    {
        return scopingEnabled && integratedServer == false && this.allowUnscopedMigrationForActiveScope;
    }

    public synchronized boolean isKeepingScopeDuringTransfer()
    {
        return this.isKeepingScopeDuringTransfer(conn -> true);
    }

    public synchronized boolean isKeepingScopeDuringTransfer(Predicate<Object> isConnectionOpen)
    {
        Object pendingConn = this.pendingConnectionRef != null ? this.pendingConnectionRef.get() : null;
        return this.keepScopeDuringTransfer &&
               this.isPendingExpired() == false &&
               pendingConn != null &&
               isConnectionOpen != null &&
               isConnectionOpen.test(pendingConn);
    }

    @Nullable
    public synchronized String recordPendingFromCommand(
            @Nullable String message,
            @Nullable String configuredCommandsCsv,
            boolean scopingEnabled,
            boolean integratedServer,
            @Nullable Object connection)
    {
        return this.recordPendingFromCommand(
                message, configuredCommandsCsv, scopingEnabled, integratedServer, connection, false);
    }

    @Nullable
    public synchronized String recordPendingFromCommand(
            @Nullable String message,
            @Nullable String configuredCommandsCsv,
            boolean scopingEnabled,
            boolean integratedServer,
            @Nullable Object connection,
            boolean hadLoadedWorld)
    {
        if (scopingEnabled == false || integratedServer || connection == null)
        {
            return null;
        }

        String target = parseTransferCommandTarget(message, parseConfiguredCommands(configuredCommandsCsv));
        String safe = sanitizeScopeName(target);

        if (safe == null)
        {
            return null;
        }

        this.pendingScope = safe;
        this.pendingLegacyScope = sanitizeLegacyScopeName(target);
        this.pendingConnectionRef = new WeakReference<>(connection);
        this.pendingExpiresAtNanos = this.nanoClock.getAsLong() + PENDING_SCOPE_TTL_NANOS;
        this.keepScopeDuringTransfer = true;
        this.pendingFromLoadedUnscopedWorld = hadLoadedWorld && this.activeScope == null;

        if (this.pendingFromLoadedUnscopedWorld)
        {
            this.pendingFromLoadedUnscopedConnectionRef = new WeakReference<>(connection);
        }

        return safe;
    }

    public synchronized boolean onPreGameJoin(
            @Nullable Object joinToken,
            @Nullable Object connection,
            @Nullable String initialScope,
            boolean scopingEnabled,
            boolean integratedServer)
    {
        return this.onPreGameJoin(joinToken, connection, initialScope, scopingEnabled, integratedServer, false);
    }

    public synchronized boolean onPreGameJoin(
            @Nullable Object joinToken,
            @Nullable Object connection,
            @Nullable String initialScope,
            boolean scopingEnabled,
            boolean integratedServer,
            boolean hadLoadedWorld)
    {
        Object lastToken = this.lastHandledJoinTokenRef != null ? this.lastHandledJoinTokenRef.get() : null;

        if (joinToken != null && joinToken == lastToken)
        {
            return false;
        }

        this.lastHandledJoinTokenRef = joinToken != null ? new WeakReference<>(joinToken) : null;

        if (scopingEnabled == false || integratedServer)
        {
            WeakReference<Object> currentJoinToken = this.lastHandledJoinTokenRef;
            this.resetAll();
            this.lastHandledJoinTokenRef = currentJoinToken;
            return true;
        }

        Object unscopedConn = this.pendingFromLoadedUnscopedConnectionRef != null
                ? this.pendingFromLoadedUnscopedConnectionRef.get()
                : null;
        boolean sameUnscopedTransferConn = connection != null && unscopedConn == connection;

        if (connection != null && unscopedConn != connection)
        {
            this.pendingFromLoadedUnscopedConnectionRef = null;
        }

        Object pendingConn = this.pendingConnectionRef != null ? this.pendingConnectionRef.get() : null;
        boolean pendingValid = this.pendingScope != null &&
                               this.isPendingExpired() == false &&
                               pendingConn != null &&
                               (connection == null || pendingConn == connection);

        if (pendingValid)
        {
            this.activeScope = this.pendingScope;
            this.activeLegacyScope = this.pendingLegacyScope;

            if (this.pendingFromLoadedUnscopedWorld || sameUnscopedTransferConn)
            {
                this.transferredFromLoadedUnscopedWorld = true;
                this.allowUnscopedMigrationForActiveScope = false;
            }
            else
            {
                this.allowUnscopedMigrationForActiveScope = this.transferredFromLoadedUnscopedWorld == false;
            }
        }
        else
        {
            String previousActiveScope = this.activeScope;
            this.activeScope = sanitizeScopeName(initialScope);
            this.activeLegacyScope = sanitizeLegacyScopeName(initialScope);

            if ((hadLoadedWorld && previousActiveScope == null) || sameUnscopedTransferConn)
            {
                this.transferredFromLoadedUnscopedWorld = true;
                this.allowUnscopedMigrationForActiveScope = false;
            }
            else
            {
                if (hadLoadedWorld == false)
                {
                    this.transferredFromLoadedUnscopedWorld = false;
                }

                this.allowUnscopedMigrationForActiveScope =
                        this.activeScope != null && this.transferredFromLoadedUnscopedWorld == false;
            }
        }

        this.clearPending();
        return true;
    }

    public synchronized void onWorldLoadPost(
            boolean worldLoaded,
            boolean connectionStillOpen,
            @Nullable String initialScope,
            boolean scopingEnabled,
            boolean integratedServer)
    {
        this.onWorldLoadPost(worldLoaded, conn -> connectionStillOpen, initialScope, scopingEnabled, integratedServer);
    }

    public synchronized void onWorldLoadPost(
            boolean worldLoaded,
            Predicate<Object> isConnectionOpen,
            @Nullable String initialScope,
            boolean scopingEnabled,
            boolean integratedServer)
    {
        if (scopingEnabled == false || integratedServer)
        {
            this.resetAll();
            return;
        }

        if (worldLoaded)
        {
            // Clear pending state on world load: ordinary dimension changes must not consume
            // a denied or stale transfer command or let it linger into a later portal.
            this.clearPending();

            if (this.activeScope == null)
            {
                this.activeScope = sanitizeScopeName(initialScope);
                this.activeLegacyScope = sanitizeLegacyScopeName(initialScope);
                this.allowUnscopedMigrationForActiveScope =
                        this.activeScope != null && this.transferredFromLoadedUnscopedWorld == false;
            }
        }
        else
        {
            Object pendingConn = this.pendingConnectionRef != null ? this.pendingConnectionRef.get() : null;
            boolean retain = this.keepScopeDuringTransfer &&
                             this.isPendingExpired() == false &&
                             pendingConn != null &&
                             isConnectionOpen != null &&
                             isConnectionOpen.test(pendingConn);

            if (retain == false)
            {
                Object unscopedConn = this.pendingFromLoadedUnscopedConnectionRef != null
                        ? this.pendingFromLoadedUnscopedConnectionRef.get()
                        : null;
                boolean retainUnscopedLatch = unscopedConn != null &&
                                              isConnectionOpen != null &&
                                              isConnectionOpen.test(unscopedConn);
                this.resetAll();

                if (retainUnscopedLatch)
                {
                    this.pendingFromLoadedUnscopedConnectionRef = new WeakReference<>(unscopedConn);
                }
            }
        }
    }

    @Nullable
    public synchronized String peekChangedServerScope(
            @Nullable String rawScope,
            boolean scopingEnabled,
            boolean integratedServer)
    {
        if (scopingEnabled == false || integratedServer)
        {
            return null;
        }

        String safe = sanitizeScopeName(rawScope);

        if (safe == null)
        {
            return null;
        }

        if (safe.equals(this.activeScope))
        {
            this.clearPending();
            return null;
        }

        return safe;
    }

    public synchronized void commitServerProvidedScope(@Nullable String safeScope)
    {
        this.commitServerProvidedScope(safeScope, safeScope);
    }

    public synchronized void commitServerProvidedScope(@Nullable String safeScope, @Nullable String legacyScope)
    {
        this.activeScope = safeScope;
        this.activeLegacyScope = legacyScope;
        this.allowUnscopedMigrationForActiveScope =
                safeScope != null && this.transferredFromLoadedUnscopedWorld == false;
        this.clearPending();
    }

    public synchronized boolean applyServerProvidedScope(
            @Nullable String rawScope,
            boolean scopingEnabled,
            boolean integratedServer)
    {
        String safe = this.peekChangedServerScope(rawScope, scopingEnabled, integratedServer);

        if (safe == null)
        {
            return false;
        }

        this.commitServerProvidedScope(safe, sanitizeLegacyScopeName(rawScope));
        return true;
    }

    public synchronized void onPostDisconnected()
    {
        this.resetAll();
    }

    public synchronized void resetAll()
    {
        this.activeScope = null;
        this.activeLegacyScope = null;
        this.allowUnscopedMigrationForActiveScope = false;
        this.transferredFromLoadedUnscopedWorld = false;
        this.pendingFromLoadedUnscopedConnectionRef = null;
        this.clearPending();
        this.lastHandledJoinTokenRef = null;
    }

    synchronized void clearPendingConnectionRefForTesting()
    {
        this.pendingConnectionRef = new WeakReference<>(null);
    }

    private void clearPending()
    {
        this.pendingScope = null;
        this.pendingLegacyScope = null;
        this.pendingConnectionRef = null;
        this.pendingExpiresAtNanos = 0L;
        this.keepScopeDuringTransfer = false;
        this.pendingFromLoadedUnscopedWorld = false;
    }

    private boolean isPendingExpired()
    {
        return this.pendingScope == null || (this.nanoClock.getAsLong() - this.pendingExpiresAtNanos) >= 0L;
    }

    private static boolean commandRequiresArgument(String command)
    {
        return "server".equals(command) || "join".equals(command);
    }

    private static String sha256Hex8(String value)
    {
        try
        {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(8);

            for (int i = 0; i < 4; ++i)
            {
                int b = hash[i] & 0xFF;
                sb.append(Character.forDigit(b >>> 4, 16));
                sb.append(Character.forDigit(b & 0x0F, 16));
            }

            return sb.toString();
        }
        catch (NoSuchAlgorithmException e)
        {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
