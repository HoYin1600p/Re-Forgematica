package fi.dy.masa.litematica.render.infohud;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InfoHudMatcherTest
{
    private interface Marker
    {
    }

    private static class BaseRenderer implements Marker
    {
    }

    private static class SubRenderer extends BaseRenderer
    {
    }

    private static class UnrelatedRenderer
    {
    }

    @Test
    void exactClassMatches()
    {
        assertTrue(InfoHudMatcher.matchesClass(BaseRenderer.class, BaseRenderer.class));
        assertTrue(InfoHudMatcher.matchesClass(SubRenderer.class, SubRenderer.class));
        assertTrue(InfoHudMatcher.matchesClass(Marker.class, Marker.class));
    }

    @Test
    void subclassMatchesSuperclassAndInterface()
    {
        assertTrue(InfoHudMatcher.matchesClass(SubRenderer.class, BaseRenderer.class));
        assertTrue(InfoHudMatcher.matchesClass(BaseRenderer.class, Marker.class));
        assertTrue(InfoHudMatcher.matchesClass(SubRenderer.class, Marker.class));
        assertTrue(InfoHudMatcher.matchesClass(SubRenderer.class, Object.class));
    }

    @Test
    void superclassDoesNotMatchSubclass()
    {
        assertFalse(InfoHudMatcher.matchesClass(BaseRenderer.class, SubRenderer.class));
        assertFalse(InfoHudMatcher.matchesClass(Marker.class, BaseRenderer.class));
        assertFalse(InfoHudMatcher.matchesClass(Object.class, BaseRenderer.class));
    }

    @Test
    void unrelatedClassesDoNotMatch()
    {
        assertFalse(InfoHudMatcher.matchesClass(UnrelatedRenderer.class, BaseRenderer.class));
        assertFalse(InfoHudMatcher.matchesClass(BaseRenderer.class, UnrelatedRenderer.class));
        assertFalse(InfoHudMatcher.matchesClass(UnrelatedRenderer.class, Marker.class));
    }

    @Test
    void nullInputsReturnFalse()
    {
        assertFalse(InfoHudMatcher.matchesClass(null, BaseRenderer.class));
        assertFalse(InfoHudMatcher.matchesClass(BaseRenderer.class, null));
        assertFalse(InfoHudMatcher.matchesClass(null, null));
    }
}
