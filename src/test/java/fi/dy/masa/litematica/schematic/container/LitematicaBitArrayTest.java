package fi.dy.masa.litematica.schematic.container;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class LitematicaBitArrayTest
{
    @Test
    void requiredLongCountMatchesExactCeilingDivision()
    {
        assertEquals(1, LitematicaBitArray.requiredLongCount(1, 1L));
        assertEquals(1, LitematicaBitArray.requiredLongCount(1, 64L));
        assertEquals(2, LitematicaBitArray.requiredLongCount(1, 65L));
        assertEquals(128, LitematicaBitArray.requiredLongCount(2, 16L * 16L * 16L));
        assertEquals(192, LitematicaBitArray.requiredLongCount(3, 16L * 16L * 16L));
    }

    @Test
    void validateAndConstructAcceptValidBackingArray()
    {
        long[] backing = new long[128];

        assertDoesNotThrow(() -> LitematicaBitArray.validateBackingArray(2, 4096L, backing));

        LitematicaBitArray bitArray = new LitematicaBitArray(2, 4096L, backing);
        bitArray.setAt(4095L, 3);
        assertEquals(3, bitArray.getAt(4095L));
    }

    @Test
    void validateAndConstructRejectTruncatedBackingArray()
    {
        long[] truncated = new long[1];

        assertThrows(IllegalArgumentException.class, () ->
                LitematicaBitArray.validateBackingArray(2, 16L * 16L * 16L, truncated));

        assertThrows(IllegalArgumentException.class, () ->
                new LitematicaBitArray(2, 16L * 16L * 16L, truncated));
    }

    @Test
    void validateRejectsInvalidBitsPerEntryAndArraySize()
    {
        assertThrows(IllegalArgumentException.class, () -> LitematicaBitArray.validateBackingArray(0, 16L, null));
        assertThrows(IllegalArgumentException.class, () -> LitematicaBitArray.validateBackingArray(-1, 16L, null));
        assertThrows(IllegalArgumentException.class, () -> LitematicaBitArray.validateBackingArray(33, 16L, null));
        assertThrows(IllegalArgumentException.class, () -> LitematicaBitArray.validateBackingArray(2, 0L, null));
        assertThrows(IllegalArgumentException.class, () -> LitematicaBitArray.validateBackingArray(2, -10L, null));
    }

    @Test
    void validateGuardsAgainstIntegerOverflow()
    {
        assertThrows(ArithmeticException.class, () ->
                LitematicaBitArray.requiredLongCount(2, Long.MAX_VALUE));

        assertThrows(ArithmeticException.class, () ->
                LitematicaBitArray.requiredLongCount(32, (long) Integer.MAX_VALUE * 3L));
    }

    @Test
    void constructorAllocatesRequiredLengthWhenBackingArrayIsNull()
    {
        LitematicaBitArray bitArray = new LitematicaBitArray(2, 4096L);
        assertEquals(128, bitArray.getBackingLongArray().length);
    }

    @Test
    void validatePaletteIndicesAcceptsValidAndBoundaryIndices()
    {
        LitematicaBitArray bitArray = new LitematicaBitArray(3, 30L);
        bitArray.setAt(0L, 0);
        bitArray.setAt(21L, 4); // Straddles 64-bit word boundary (bit 63..65)
        bitArray.setAt(29L, 4);

        assertDoesNotThrow(() -> bitArray.validatePaletteIndices(5));
        assertDoesNotThrow(() -> LitematicaBitArray.validatePaletteIndices(3, 30L, bitArray.getBackingLongArray(), 5));
    }

    @Test
    void validatePaletteIndicesRejectsOutOfRangeIndex()
    {
        LitematicaBitArray bitArray = new LitematicaBitArray(2, 8L);
        bitArray.setAt(5L, 3);

        assertThrows(IllegalArgumentException.class, () -> bitArray.validatePaletteIndices(2));

        // Cross-word-boundary out-of-range value (3 bpb, entry 21 spans bits 63..65)
        LitematicaBitArray crossWord = new LitematicaBitArray(3, 22L);
        crossWord.setAt(21L, 6);

        assertThrows(IllegalArgumentException.class, () -> crossWord.validatePaletteIndices(6));
    }

    @Test
    void validatePaletteIndicesHandles32BitUnsignedEntries()
    {
        long[] backing = new long[] { 0xFFFFFFFF00000000L };

        assertDoesNotThrow(() -> LitematicaBitArray.validatePaletteIndices(32, 1L, backing, 2));
        assertThrows(IllegalArgumentException.class, () ->
                LitematicaBitArray.validatePaletteIndices(32, 2L, backing, 2));
    }

    @Test
    void validatePaletteIndicesRejectsNonPositivePaletteSize()
    {
        long[] backing = new long[1];

        assertThrows(IllegalArgumentException.class, () ->
                LitematicaBitArray.validatePaletteIndices(2, 4L, backing, 0));
        assertThrows(IllegalArgumentException.class, () ->
                LitematicaBitArray.validatePaletteIndices(2, 4L, backing, -1));
    }

    @Test
    void loadSerializedPalettePreservesNonAirIndexZeroWithoutShifting()
    {
        List<String> palette = new ArrayList<>();
        // Simulate pre-registered AIR at index 0 from LitematicaBlockStateContainer.setBits(...)
        palette.add("minecraft:air");

        List<String> serialized = List.of("minecraft:stone", "minecraft:dirt");
        LitematicaBitArray.loadSerializedPalette(
                serialized.size(),
                4,
                palette::clear,
                i -> palette.add(serialized.get(i)));

        assertEquals(serialized, palette);

        LitematicaBitArray storage = new LitematicaBitArray(2, 4L);
        storage.setAt(0L, 0);
        storage.setAt(1L, 1);
        storage.setAt(2L, 0);
        storage.setAt(3L, 1);

        assertEquals("minecraft:stone", palette.get(storage.getAt(0L)));
        assertEquals("minecraft:dirt", palette.get(storage.getAt(1L)));
        assertEquals("minecraft:stone", palette.get(storage.getAt(2L)));
        assertEquals("minecraft:dirt", palette.get(storage.getAt(3L)));
    }

    @Test
    void loadSerializedPalettePreservesAirAtNonZeroIndexAndDuplicates()
    {
        List<String> palette = new ArrayList<>();
        palette.add("minecraft:air");

        List<String> serialized = List.of(
                "minecraft:stone",
                "minecraft:air",
                "minecraft:dirt",
                "minecraft:air");
        LitematicaBitArray.loadSerializedPalette(
                serialized.size(),
                4,
                palette::clear,
                i -> palette.add(serialized.get(i)));

        assertEquals(serialized, palette);
    }

    @Test
    void loadSerializedPaletteRejectsOversizedOrNegativePalette()
    {
        List<String> palette = new ArrayList<>();
        palette.add("minecraft:air");

        assertThrows(IllegalArgumentException.class, () ->
                LitematicaBitArray.loadSerializedPalette(5, 4, palette::clear, i -> palette.add("x")));
        assertThrows(IllegalArgumentException.class, () ->
                LitematicaBitArray.loadSerializedPalette(-1, 4, palette::clear, i -> palette.add("x")));

        // Pre-existing palette state must remain untouched when validation fails before clear().
        assertEquals(List.of("minecraft:air"), palette);
    }
}
