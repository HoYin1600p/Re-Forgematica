package fi.dy.masa.litematica.scheduler.tasks;

/**
 * Pure-Java coordinate packing and bounding-box Y-index math for fill-strip generation.
 */
public final class FillStripMath
{
    private FillStripMath()
    {
    }

    /**
     * Converts a world Y coordinate into a zero-based index relative to {@code boxMinY}.
     */
    public static int computeBoxArrayIndex(int y, int boxMinY)
    {
        int index = y - boxMinY;

        if (index < 0)
        {
            throw new IndexOutOfBoundsException("Y coordinate " + y + " is below box minY " + boxMinY);
        }

        return index;
    }

    /**
     * Returns the array height required to index all Y coordinates in {@code [boxMinY, boxMaxY]} inclusively.
     */
    public static int requiredArrayHeight(int boxMinY, int boxMaxY)
    {
        return Math.max(1, boxMaxY - boxMinY + 1);
    }

    /**
     * Packs chunk-local X/Z ({@code 0..15}) and signed world Y into a single 32-bit int.
     */
    public static int packCoordinate(int x, int y, int z)
    {
        return (y << 8) | ((z & 0xF) << 4) | (x & 0xF);
    }

    public static int unpackX(int packed)
    {
        return packed & 0xF;
    }

    public static int unpackZ(int packed)
    {
        return (packed >> 4) & 0xF;
    }

    /**
     * Unpacks the signed world Y coordinate using arithmetic right shift.
     */
    public static int unpackY(int packed)
    {
        return packed >> 8;
    }

    /**
     * Pure-Java eligibility check matching {@code shouldSetBlock} so fill strips and
     * individual {@code setblock} placement affect the exact same set of positions.
     */
    public static boolean isStripBlockEligible(boolean isSchematicAir,
                                               boolean isClientAir,
                                               boolean sameState,
                                               boolean hasBlockEntity,
                                               boolean ignoreBeEntirely,
                                               boolean changedBlockOnly,
                                               boolean replaceNone,
                                               boolean replaceWithNonAir)
    {
        return isStripBlockEligible(
                isSchematicAir,
                isClientAir,
                sameState,
                hasBlockEntity,
                ignoreBeEntirely,
                changedBlockOnly,
                replaceNone,
                replaceWithNonAir,
                false);
    }

    /**
     * Pure-Java eligibility check with optional block-entity NBT awareness.
     * When {@code changedBlockOnly && sameState && !hasBlockEntityNbt}, returns {@code false}.
     * When {@code hasBlockEntityNbt} is {@code true}, falls through to the replace-behavior
     * checks so existing containers are not overwritten under {@code ReplaceBehavior.NONE}.
     */
    public static boolean isStripBlockEligible(boolean isSchematicAir,
                                               boolean isClientAir,
                                               boolean sameState,
                                               boolean hasBlockEntity,
                                               boolean ignoreBeEntirely,
                                               boolean changedBlockOnly,
                                               boolean replaceNone,
                                               boolean replaceWithNonAir,
                                               boolean hasBlockEntityNbt)
    {
        if (hasBlockEntity && ignoreBeEntirely)
        {
            return false;
        }

        if (isSchematicAir && isClientAir)
        {
            return false;
        }

        if (changedBlockOnly && sameState && hasBlockEntityNbt == false)
        {
            return false;
        }

        return (replaceNone == false || isClientAir) &&
               (replaceWithNonAir == false || isSchematicAir == false);
    }
}
