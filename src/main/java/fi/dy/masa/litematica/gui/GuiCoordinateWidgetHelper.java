package fi.dy.masa.litematica.gui;

import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.GuiTextFieldInteger;
import fi.dy.masa.malilib.gui.button.ButtonGeneric;
import fi.dy.masa.malilib.gui.button.IButtonActionListener;
import fi.dy.masa.malilib.gui.interfaces.ISelectionListener;
import fi.dy.masa.malilib.gui.interfaces.ITextFieldListener;
import fi.dy.masa.malilib.gui.widgets.WidgetCheckBox;
import fi.dy.masa.malilib.util.PositionUtils.CoordinateType;
import fi.dy.masa.malilib.util.StringUtils;
import net.minecraft.util.math.BlockPos;

/**
 * Shared widget builders for placement and sub-region configuration screens.
 */
final class GuiCoordinateWidgetHelper
{
    private GuiCoordinateWidgetHelper()
    {
    }

    static int getCoordinate(BlockPos pos, CoordinateType type)
    {
        return switch (type)
        {
            case X -> pos.getX();
            case Y -> pos.getY();
            case Z -> pos.getZ();
        };
    }

    static BlockPos withCoordinate(BlockPos pos, CoordinateType type, int value)
    {
        return switch (type)
        {
            case X -> new BlockPos(value, pos.getY(), pos.getZ());
            case Y -> new BlockPos(pos.getX(), value, pos.getZ());
            case Z -> new BlockPos(pos.getX(), pos.getY(), value);
        };
    }

    static void addCoordinateLockCheckbox(
            GuiBase gui,
            int x,
            int y,
            int width,
            int labelOffset,
            boolean locked,
            ISelectionListener<WidgetCheckBox> listener)
    {
        String hover = StringUtils.translate("litematica.hud.schematic_placement.hover_info.lock_coordinate");
        WidgetCheckBox cb = new WidgetCheckBox(x + labelOffset + width + 20, y + 3,
                Icons.CHECKBOX_UNSELECTED, Icons.CHECKBOX_SELECTED, "", hover);
        cb.setChecked(locked, false);
        cb.setListener(listener);
        gui.addWidget(cb);
    }

    static GuiTextFieldInteger createCoordinateField(
            GuiBase gui,
            int x,
            int y,
            int width,
            int labelOffset,
            BlockPos pos,
            CoordinateType type,
            ITextFieldListener<GuiTextFieldInteger> listener)
    {
        GuiTextFieldInteger textField = new GuiTextFieldInteger(x + labelOffset, y + 2, width, 14, gui.mc.textRenderer);
        textField.setText(String.valueOf(getCoordinate(pos, type)));
        return textField;
    }

    static ButtonGeneric createToggleRenderingButton(
            int x,
            int y,
            int width,
            boolean enabled,
            String displayName)
    {
        String pre = enabled ? GuiBase.TXT_GREEN : GuiBase.TXT_RED;
        String label = pre + displayName + GuiBase.TXT_RST;
        String state = pre + StringUtils.translate("litematica.message.value." + (enabled ? "on" : "off")) + GuiBase.TXT_RST;
        String hover = StringUtils.translate("litematica.gui.button.schematic_placement.hover.rendering", state);
        return new ButtonGeneric(x, y, width, 20, label, hover);
    }

    static ButtonGeneric createNudgeButton(int x, int y, IButtonActionListener listener)
    {
        String hover = StringUtils.translate("litematica.gui.button.hover.plus_minus_tip");
        return new ButtonGeneric(x, y, Icons.BUTTON_PLUS_MINUS_16, hover);
    }

    @FunctionalInterface
    interface RowAction
    {
        void add(int x, int y, int width);
    }

    @FunctionalInterface
    interface TypedButtonAction<T>
    {
        void add(int x, int y, int width, T type);
    }

    static <T> int addCoordinateInputsAndTransformButtons(
            int x,
            int y,
            int width,
            int lastRowSpacing,
            java.util.function.BiConsumer<Integer, CoordinateType> createInput,
            TypedButtonAction<T> addButton,
            T[] buttonTypes)
    {
        int btnX = x - 2;
        createInput.accept(y, CoordinateType.X);
        addButton.add(x + 85, y + 1, -1, buttonTypes[0]);
        y += 18;

        createInput.accept(y, CoordinateType.Y);
        addButton.add(x + 85, y + 1, -1, buttonTypes[1]);
        y += 18;

        createInput.accept(y, CoordinateType.Z);
        addButton.add(x + 85, y + 1, -1, buttonTypes[2]);
        y += lastRowSpacing;

        for (int i = 3; i < 6; ++i)
        {
            addButton.add(btnX, y, width, buttonTypes[i]);
            y += 21;
        }
        return y;
    }

    static int addCoordinateInputsAndTransformButtons(
            int x,
            int y,
            int width,
            int lastRowSpacing,
            java.util.function.BiConsumer<Integer, CoordinateType> createInput,
            RowAction nudgeX,
            RowAction nudgeY,
            RowAction nudgeZ,
            RowAction moveToPlayer,
            RowAction rotate,
            RowAction mirror)
    {
        int btnX = x - 2;
        createInput.accept(y, CoordinateType.X);
        nudgeX.add(x + 85, y + 1, -1);
        y += 18;

        createInput.accept(y, CoordinateType.Y);
        nudgeY.add(x + 85, y + 1, -1);
        y += 18;

        createInput.accept(y, CoordinateType.Z);
        nudgeZ.add(x + 85, y + 1, -1);
        y += lastRowSpacing;

        moveToPlayer.add(btnX, y, width);
        y += 21;
        rotate.add(btnX, y, width);
        y += 21;
        mirror.add(btnX, y, width);
        return y + 21;
    }
}
