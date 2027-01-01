package fi.dy.masa.litematica.util;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

public final class PrinterPositionCache
{
    public static final int MIN_FAILURE_BACKOFF_TICKS = 4;
    public static final int MAX_ENTRIES = 1024;
    private static final int MAX_BACKOFF_MULTIPLIER = 4;
    private static final int DEFAULT_PLACEMENT_COOLDOWN_TICKS = 2;

    private final Map<PosKey, Long> cooldownUntilTick = new HashMap<>();
    private final LinkedHashMap<PosKey, Integer> failureCounts = new LinkedHashMap<>();
    private int backpackScanCursor;

    public static int computeBaseFailureBackoffTicks(int configuredInterval)
    {
        return Math.max(configuredInterval, MIN_FAILURE_BACKOFF_TICKS) + 2;
    }

    public static int computeFailureBackoffTicks(int configuredInterval, int failureCount)
    {
        int multiplier = Math.max(1, Math.min(failureCount, MAX_BACKOFF_MULTIPLIER));
        return computeBaseFailureBackoffTicks(configuredInterval) * multiplier;
    }

    public static int minReachableBlockCoord(double eyeCoord, double maxReach)
    {
        return (int) Math.floor(eyeCoord - maxReach - 0.5D);
    }

    public static int maxReachableBlockCoord(double eyeCoord, double maxReach)
    {
        return (int) Math.ceil(eyeCoord + maxReach - 0.5D);
    }

    public int getBackpackScanCursor(int candidateCount)
    {
        if (candidateCount <= 0)
        {
            return 0;
        }

        return Math.floorMod(this.backpackScanCursor, candidateCount);
    }

    public void advanceBackpackScanCursor(int step, int candidateCount)
    {
        if (candidateCount <= 0)
        {
            this.backpackScanCursor = 0;
            return;
        }

        int safeStep = Math.max(1, step);
        this.backpackScanCursor = Math.floorMod(this.backpackScanCursor + safeStep, candidateCount);
    }

    public boolean isOnCooldown(int x, int y, int z, long currentTick)
    {
        PosKey key = new PosKey(x, y, z);
        Long expiry = this.cooldownUntilTick.get(key);

        if (expiry == null)
        {
            return false;
        }

        if (currentTick >= expiry)
        {
            this.cooldownUntilTick.remove(key);
            return false;
        }

        return true;
    }

    public void recordAttempt(int x, int y, int z, long currentTick, int cooldownTicks)
    {
        int clampedCooldown = Math.max(1, cooldownTicks);
        this.recordCooldown(new PosKey(x, y, z), currentTick + clampedCooldown);
    }

    public void recordPlaced(int x, int y, int z, long currentTick, int configuredInterval)
    {
        PosKey key = new PosKey(x, y, z);
        this.failureCounts.remove(key);
        int cooldownTicks = Math.max(DEFAULT_PLACEMENT_COOLDOWN_TICKS, configuredInterval);
        this.recordCooldown(key, currentTick + cooldownTicks);
    }

    public int recordFailure(int x, int y, int z, long currentTick, int configuredInterval)
    {
        PosKey key = new PosKey(x, y, z);

        if (this.failureCounts.size() >= MAX_ENTRIES)
        {
            this.ensureBounded(this.failureCounts);
        }

        int failures = this.failureCounts.getOrDefault(key, 0) + 1;
        this.failureCounts.put(key, failures);

        int backoffTicks = computeFailureBackoffTicks(configuredInterval, failures);
        this.recordCooldown(key, currentTick + backoffTicks);
        return backoffTicks;
    }

    public int getFailureCount(int x, int y, int z)
    {
        return this.failureCounts.getOrDefault(new PosKey(x, y, z), 0);
    }

    public void pruneExpired(long currentTick)
    {
        Iterator<Map.Entry<PosKey, Long>> cooldownIt = this.cooldownUntilTick.entrySet().iterator();

        while (cooldownIt.hasNext())
        {
            if (currentTick >= cooldownIt.next().getValue())
            {
                cooldownIt.remove();
            }
        }
    }

    public int size()
    {
        return this.cooldownUntilTick.size();
    }

    public void clear()
    {
        this.cooldownUntilTick.clear();
        this.failureCounts.clear();
        this.backpackScanCursor = 0;
    }

    public void reset()
    {
        this.clear();
    }

    private void recordCooldown(PosKey key, long expiryTick)
    {
        if (this.cooldownUntilTick.size() >= MAX_ENTRIES)
        {
            this.ensureBounded(this.cooldownUntilTick);
        }

        this.cooldownUntilTick.put(key, expiryTick);
    }

    private <V> void ensureBounded(Map<PosKey, V> map)
    {
        if (map.size() < MAX_ENTRIES)
        {
            return;
        }

        Iterator<PosKey> it = map.keySet().iterator();
        int removeCount = map.size() - (MAX_ENTRIES / 2);

        while (it.hasNext() && removeCount > 0)
        {
            it.next();
            it.remove();
            --removeCount;
        }
    }

    public record PosKey(int x, int y, int z)
    {
    }
}
