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

    @Test
    void maxStackSizeOneFormatsStacksAndShulkerBoxes()
    {
        assertEquals("0", MaterialListCountFormatter.formatCountString(0, 1, "SB"));
        assertEquals("1", MaterialListCountFormatter.formatCountString(1, 1, "SB"));
        assertEquals("2 (2 x 1)", MaterialListCountFormatter.formatCountString(2, 1, "SB"));
        assertEquals("26 (26 x 1)", MaterialListCountFormatter.formatCountString(26, 1, "SB"));
        assertEquals(String.format("27 (%.2f SB)", 1.0), MaterialListCountFormatter.formatCountString(27, 1, "SB"));
        assertEquals(String.format("54 (%.2f SB)", 2.0), MaterialListCountFormatter.formatCountString(54, 1, "SB"));
    }

    @Test
    void maxStackSizeSixteenFormatsBelowExactRemainderAndBoxes()
    {
        assertEquals("0", MaterialListCountFormatter.formatCountString(0, 16, "SB"));
        assertEquals("1", MaterialListCountFormatter.formatCountString(1, 16, "SB"));
        assertEquals("16", MaterialListCountFormatter.formatCountString(16, 16, "SB"));
        assertEquals("17 (1 x 16 + 1)", MaterialListCountFormatter.formatCountString(17, 16, "SB"));
        assertEquals("32 (2 x 16)", MaterialListCountFormatter.formatCountString(32, 16, "SB"));
        assertEquals("431 (26 x 16 + 15)", MaterialListCountFormatter.formatCountString(431, 16, "SB"));
        assertEquals(String.format("432 (%.2f SB)", 1.0), MaterialListCountFormatter.formatCountString(432, 16, "SB"));
        assertEquals(String.format("648 (%.2f SB)", 1.5), MaterialListCountFormatter.formatCountString(648, 16, "SB"));
    }

    @Test
    void maxStackSizeSixtyFourFormatsBelowExactRemainderAndBoxes()
    {
        assertEquals("0", MaterialListCountFormatter.formatCountString(0, 64, "SB"));
        assertEquals("1", MaterialListCountFormatter.formatCountString(1, 64, "SB"));
        assertEquals("63", MaterialListCountFormatter.formatCountString(63, 64, "SB"));
        assertEquals("64", MaterialListCountFormatter.formatCountString(64, 64, "SB"));
        assertEquals("65 (1 x 64 + 1)", MaterialListCountFormatter.formatCountString(65, 64, "SB"));
        assertEquals("128 (2 x 64)", MaterialListCountFormatter.formatCountString(128, 64, "SB"));
        assertEquals("130 (2 x 64 + 2)", MaterialListCountFormatter.formatCountString(130, 64, "SB"));
        assertEquals("1727 (26 x 64 + 63)", MaterialListCountFormatter.formatCountString(1727, 64, "SB"));
        assertEquals(String.format("1728 (%.2f SB)", 1.0), MaterialListCountFormatter.formatCountString(1728, 64, "SB"));
        assertEquals(String.format("2592 (%.2f boxes)", 1.5), MaterialListCountFormatter.formatCountString(2592, 64, "boxes"));
    }

    @Test
    void negativeCountsReturnPlainCount()
    {
        assertEquals("-1", MaterialListCountFormatter.formatCountString(-1, 64, "SB"));
        assertEquals("-64", MaterialListCountFormatter.formatCountString(-64, 64, "SB"));
        assertEquals("-1728", MaterialListCountFormatter.formatCountString(-1728, 64, "SB"));
        assertEquals("-20", MaterialListCountFormatter.formatCountString(-20, 16, "SB"));
        assertEquals("-3", MaterialListCountFormatter.formatCountString(-3, 1, "SB"));
    }
}
