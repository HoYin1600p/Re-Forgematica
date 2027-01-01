package fi.dy.masa.litematica.materials;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MaterialListCountFormattingTest
{
    @Test
    void nonPositiveMaxStackSizeReturnsPlainCountWithoutDivisionByZero()
    {
        assertEquals("0", MaterialListCountFormatter.formatCountString(0, 0, "SB"));
        assertEquals("1", MaterialListCountFormatter.formatCountString(1, 0, "SB"));
        assertEquals("64", MaterialListCountFormatter.formatCountString(64, 0, "SB"));
        assertEquals("1728", MaterialListCountFormatter.formatCountString(1728, 0, "SB"));
        assertEquals("-5", MaterialListCountFormatter.formatCountString(-5, 0, "SB"));

        assertEquals("0", MaterialListCountFormatter.formatCountString(0, -1, "SB"));
        assertEquals("64", MaterialListCountFormatter.formatCountString(64, -1, "SB"));
        assertEquals("-10", MaterialListCountFormatter.formatCountString(-10, -1, "SB"));
        assertEquals("100", MaterialListCountFormatter.formatCountString(100, Integer.MIN_VALUE, "SB"));
    }

    private static void assertFormatted(String expected, int count, int maxStackSize, String boxLabel)
    {
        assertEquals(expected, MaterialListCountFormatter.formatCountString(count, maxStackSize, boxLabel));
    }

    @Test
    void maxStackSizeOneFormatsStacksAndShulkerBoxes()
    {
        assertFormatted("0", 0, 1, "SB");
        assertFormatted("1", 1, 1, "SB");
        assertFormatted("2 (2 x 1)", 2, 1, "SB");
        assertFormatted("26 (26 x 1)", 26, 1, "SB");
        assertFormatted(String.format("27 (%.2f SB)", 1.0), 27, 1, "SB");
        assertFormatted(String.format("54 (%.2f SB)", 2.0), 54, 1, "SB");
    }

    @Test
    void maxStackSizeSixteenFormatsBelowExactRemainderAndBoxes()
    {
        assertFormatted("0", 0, 16, "SB");
        assertFormatted("1", 1, 16, "SB");
        assertFormatted("16", 16, 16, "SB");
        assertFormatted("17 (1 x 16 + 1)", 17, 16, "SB");
        assertFormatted("32 (2 x 16)", 32, 16, "SB");
        assertFormatted("431 (26 x 16 + 15)", 431, 16, "SB");
        assertFormatted(String.format("432 (%.2f SB)", 1.0), 432, 16, "SB");
        assertFormatted(String.format("648 (%.2f SB)", 1.5), 648, 16, "SB");
    }

    @Test
    void maxStackSizeSixtyFourFormatsBelowExactRemainderAndBoxes()
    {
        assertFormatted("0", 0, 64, "SB");
        assertFormatted("1", 1, 64, "SB");
        assertFormatted("63", 63, 64, "SB");
        assertFormatted("64", 64, 64, "SB");
        assertFormatted("65 (1 x 64 + 1)", 65, 64, "SB");
        assertFormatted("128 (2 x 64)", 128, 64, "SB");
        assertFormatted("130 (2 x 64 + 2)", 130, 64, "SB");
        assertFormatted("1727 (26 x 64 + 63)", 1727, 64, "SB");
        assertFormatted(String.format("1728 (%.2f SB)", 1.0), 1728, 64, "SB");
        assertFormatted(String.format("2592 (%.2f boxes)", 1.5), 2592, 64, "boxes");
    }

    @Test
    void negativeCountsReturnPlainCount()
    {
        assertFormatted("-1", -1, 64, "SB");
        assertFormatted("-64", -64, 64, "SB");
        assertFormatted("-1728", -1728, 64, "SB");
        assertFormatted("-20", -20, 16, "SB");
        assertFormatted("-3", -3, 1, "SB");
    }
}
