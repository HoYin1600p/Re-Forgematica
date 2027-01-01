package fi.dy.masa.litematica.materials;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MaterialCachePolicyTest
{
    @Test
    void nonTempWorldNbtStacksAreNeverCachedPerBlockState()
    {
        // Clean temp-world items may be cached per BlockState
        assertTrue(MaterialCache.shouldCacheBuildItem(true, true, false));
        assertTrue(MaterialCache.shouldCacheBuildItem(true, true, true));

        // Clean real-world items may be cached per BlockState
        assertTrue(MaterialCache.shouldCacheBuildItem(true, false, false));

        // Filled shulkers / patterned banners from a real schematic position must NOT poison the shared state cache
        assertFalse(MaterialCache.shouldCacheBuildItem(true, false, true));

        // Error/non-cacheable entries are never cached
        assertFalse(MaterialCache.shouldCacheBuildItem(false, true, false));
        assertFalse(MaterialCache.shouldCacheBuildItem(false, false, false));
        assertFalse(MaterialCache.shouldCacheBuildItem(false, false, true));
    }
}
