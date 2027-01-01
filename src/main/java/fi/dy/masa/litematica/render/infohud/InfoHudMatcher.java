package fi.dy.masa.litematica.render.infohud;

public final class InfoHudMatcher
{
    private InfoHudMatcher()
    {
    }

    /**
     * Returns true when {@code candidate} is the same type as or a subtype of {@code target}.
     */
    public static boolean matchesClass(Class<?> candidate, Class<?> target)
    {
        if (candidate == null || target == null)
        {
            return false;
        }

        return target.isAssignableFrom(candidate);
    }
}
