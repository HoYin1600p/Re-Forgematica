package fi.dy.masa.litematica.schematic.container;

import javax.annotation.Nullable;
import java.util.function.IntConsumer;

public class LitematicaBitArray
{
    /** The long array that is used to store the data for this BitArray. */
    private final long[] longArray;
    /** Number of bits a single entry takes up */
    private final int bitsPerEntry;
    /**
     * The maximum value for a single entry. This also works as a bitmask for a single entry.
     * For instance, if bitsPerEntry were 5, this value would be 31 (ie, {@code 0b00011111}).
     */
    private final long maxEntryValue;
    /** Number of entries in this array (<b>not</b> the length of the long array that internally backs this array) */
    private final long arraySize;

    public LitematicaBitArray(int bitsPerEntryIn, long arraySizeIn)
    {
        this(bitsPerEntryIn, arraySizeIn, null);
    }

    public LitematicaBitArray(int bitsPerEntryIn, long arraySizeIn, @Nullable long[] longArrayIn)
    {
        validateBackingArray(bitsPerEntryIn, arraySizeIn, longArrayIn);
        this.arraySize = arraySizeIn;
        this.bitsPerEntry = bitsPerEntryIn;
        this.maxEntryValue = (1L << bitsPerEntryIn) - 1L;

        if (longArrayIn != null)
        {
            this.longArray = longArrayIn;
        }
        else
        {
            this.longArray = new long[requiredLongCount(bitsPerEntryIn, arraySizeIn)];
        }
    }

    public static int requiredLongCount(int bitsPerEntry, long arraySize)
    {
        if (bitsPerEntry < 1 || bitsPerEntry > 32)
        {
            throw new IllegalArgumentException("bitsPerEntry must be between 1 and 32, got: " + bitsPerEntry);
        }

        if (arraySize <= 0L)
        {
            throw new IllegalArgumentException("arraySize must be positive, got: " + arraySize);
        }

        long totalBits = Math.multiplyExact(arraySize, (long) bitsPerEntry);
        long requiredLongs = Math.addExact(totalBits, 63L) >>> 6;

        if (requiredLongs > Integer.MAX_VALUE)
        {
            throw new ArithmeticException("Required backing array length exceeds Integer.MAX_VALUE: " + requiredLongs);
        }

        return (int) requiredLongs;
    }

    public static void validateBackingArray(int bitsPerEntry, long arraySize, @Nullable long[] backingArray)
    {
        int requiredLongs = requiredLongCount(bitsPerEntry, arraySize);

        if (backingArray != null && backingArray.length < requiredLongs)
        {
            throw new IllegalArgumentException(
                    "Backing array too short for bitsPerEntry=" + bitsPerEntry +
                    ", arraySize=" + arraySize + ": got " + backingArray.length +
                    ", required " + requiredLongs);
        }
    }

    public void validatePaletteIndices(int paletteSize)
    {
        validatePaletteIndices(this.bitsPerEntry, this.arraySize, this.longArray, paletteSize);
    }

    public static void validatePaletteIndices(int bitsPerEntry, long arraySize, long[] backingArray, int paletteSize)
    {
        if (paletteSize <= 0)
        {
            throw new IllegalArgumentException("paletteSize must be positive, got: " + paletteSize);
        }

        if (backingArray == null)
        {
            throw new IllegalArgumentException("backingArray must not be null");
        }

        validateBackingArray(bitsPerEntry, arraySize, backingArray);

        long mask = (1L << bitsPerEntry) - 1L;
        long maxValid = (long) paletteSize - 1L;

        for (long index = 0L; index < arraySize; ++index)
        {
            long startOffset = Math.multiplyExact(index, (long) bitsPerEntry);
            int startArrIndex = (int) (startOffset >>> 6);
            int endArrIndex = (int) ((startOffset + (long) bitsPerEntry - 1L) >>> 6);
            int startBitOffset = (int) (startOffset & 0x3FL);
            long value;

            if (startArrIndex == endArrIndex)
            {
                value = (backingArray[startArrIndex] >>> startBitOffset) & mask;
            }
            else
            {
                int endOffset = 64 - startBitOffset;
                value = ((backingArray[startArrIndex] >>> startBitOffset) | (backingArray[endArrIndex] << endOffset)) & mask;
            }

            if (value > maxValid)
            {
                throw new IllegalArgumentException(
                        "Palette index out of range at entry " + index +
                        ": got " + value + ", paletteSize=" + paletteSize);
            }
        }
    }

    /**
     * Loads a serialized palette into a destination palette after clearing any pre-registered
     * entries (such as AIR at index 0), preserving exact serialized IDs [0..size-1].
     */
    public static void loadSerializedPalette(int paletteSize, int maxEntries, Runnable clearPalette, IntConsumer loadEntryAt)
    {
        if (paletteSize < 0)
        {
            throw new IllegalArgumentException("paletteSize must not be negative, got: " + paletteSize);
        }

        if (paletteSize > maxEntries)
        {
            throw new IllegalArgumentException(
                    "Serialized palette size " + paletteSize + " exceeds palette capacity " + maxEntries);
        }

        clearPalette.run();

        for (int i = 0; i < paletteSize; ++i)
        {
            loadEntryAt.accept(i);
        }
    }

    public void setAt(long index, int value)
    {
        //Validate.inclusiveBetween(0L, this.arraySize - 1L, index);
        //Validate.inclusiveBetween(0L, this.maxEntryValue, value);
        long startOffset = index * (long) this.bitsPerEntry;
        int startArrIndex = (int) (startOffset >> 6); // startOffset / 64
        int endArrIndex = (int) (((index + 1L) * (long) this.bitsPerEntry - 1L) >> 6);
        int startBitOffset = (int) (startOffset & 0x3F); // startOffset % 64
        this.longArray[startArrIndex] = this.longArray[startArrIndex] & ~(this.maxEntryValue << startBitOffset) | ((long) value & this.maxEntryValue) << startBitOffset;

        if (startArrIndex != endArrIndex)
        {
            int endOffset = 64 - startBitOffset;
            int j1 = this.bitsPerEntry - endOffset;
            this.longArray[endArrIndex] = this.longArray[endArrIndex] >>> j1 << j1 | ((long) value & this.maxEntryValue) >> endOffset;
        }
    }

    public int getAt(long index)
    {
        //Validate.inclusiveBetween(0L, this.arraySize - 1L, index);
        long startOffset = index * (long) this.bitsPerEntry;
        int startArrIndex = (int) (startOffset >> 6); // startOffset / 64
        int endArrIndex = (int) (((index + 1L) * (long) this.bitsPerEntry - 1L) >> 6);
        int startBitOffset = (int) (startOffset & 0x3F); // startOffset % 64

        if (startArrIndex == endArrIndex)
        {
            return (int) (this.longArray[startArrIndex] >>> startBitOffset & this.maxEntryValue);
        }
        else
        {
            int endOffset = 64 - startBitOffset;
            return (int) ((this.longArray[startArrIndex] >>> startBitOffset | this.longArray[endArrIndex] << endOffset) & this.maxEntryValue);
        }
    }

    public long[] getBackingLongArray()
    {
        return this.longArray;
    }

    public long size()
    {
        return this.arraySize;
    }

    public static long roundUp(long value, long interval)
    {
        if (interval == 0L)
        {
            return 0L;
        }
        else if (value == 0L)
        {
            return interval;
        }
        else
        {
            if (value < 0L)
            {
                interval *= -1L;
            }

            long remainder = value % interval;

            return remainder == 0L ? value : value + interval - remainder;
        }
    }
}
