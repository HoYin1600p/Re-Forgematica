package fi.dy.masa.litematica.materials;

import com.mojang.blaze3d.systems.RenderSystem;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.mixin.IMixinHandledScreen;
import fi.dy.masa.litematica.render.infohud.IInfoHudRenderer;
import fi.dy.masa.litematica.render.infohud.RenderPhase;
import fi.dy.masa.litematica.util.InventoryUtils;
import fi.dy.masa.litematica.util.RayTraceUtils;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.malilib.config.HudAlignment;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.render.RenderUtils;
import fi.dy.masa.malilib.util.Color4f;
import fi.dy.masa.malilib.util.GuiUtils;
import fi.dy.masa.malilib.util.StringUtils;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class MaterialListHudRenderer implements IInfoHudRenderer
{
    private static final long HIGHLIGHT_SCAN_INTERVAL_MS = 100L;

    protected static BlockState lastLookedAtBlock = Blocks.AIR.getDefaultState();
    protected static ItemStack lastLookedAtBlocksItem = ItemStack.EMPTY;

    private static WeakReference<HandledScreen<?>> lastHighlightGui = new WeakReference<>(null);
    private static WeakReference<World> lastHighlightWorld = new WeakReference<>(null);
    private static WeakReference<Entity> lastHighlightPlayer = new WeakReference<>(null);
    private static ItemStack lastHighlightItem = ItemStack.EMPTY;
    private static int lastHighlightSlotCount = -1;
    private static long lastHighlightScanTime = 0L;
    private static final List<Integer> cachedHighlightedSlotIndices = new ArrayList<>();

    protected final MaterialListBase materialList;
    protected final MaterialListSorter sorter;
    protected boolean shouldRender;
    protected long lastUpdateTime;

    public MaterialListHudRenderer(MaterialListBase materialList)
    {
        this.materialList = materialList;
        this.sorter = new MaterialListSorter(materialList);
    }

    @Override
    public boolean getShouldRenderText(RenderPhase phase)
    {
        return false;
    }

    @Override
    public boolean getShouldRenderCustom()
    {
        return this.shouldRender;
    }

    @Override
    public boolean shouldRenderInGuis()
    {
        return Configs.Generic.RENDER_MATERIALS_IN_GUI.getBooleanValue();
    }

    public void toggleShouldRender()
    {
        this.shouldRender = ! this.shouldRender;
    }

    @Override
    public List<String> getText(RenderPhase phase)
    {
        return Collections.emptyList();
    }

    @Override
    public int render(int xOffset, int yOffset, HudAlignment alignment, MatrixStack matrixStack)
    {
        MinecraftClient mc = MinecraftClient.getInstance();

        if (mc.player == null || mc.world == null)
        {
            return 0;
        }

        long currentTime = System.currentTimeMillis();
        List<MaterialListEntry> list;
        MatrixStack textStack = matrixStack;
        matrixStack = RenderSystem.getModelViewStack();

        if (currentTime - this.lastUpdateTime > 2000)
        {
            MaterialListUtils.updateAvailableCounts(this.materialList.getMaterialsAll(), mc.player);
            list = this.materialList.getMaterialsMissingOnly(true);
            Collections.sort(list, this.sorter);
            this.lastUpdateTime = currentTime;
        }
        else
        {
            list = this.materialList.getMaterialsMissingOnly(false);
        }

        if (list.size() == 0)
        {
            return 0;
        }

        TextRenderer font = mc.textRenderer;
        final double scale = Configs.InfoOverlays.MATERIAL_LIST_HUD_SCALE.getDoubleValue();
        final int maxLines = Configs.InfoOverlays.MATERIAL_LIST_HUD_MAX_LINES.getIntegerValue();
        int bgMargin = 2;
        int lineHeight = 16;
        int contentHeight = (Math.min(list.size(), maxLines) * lineHeight) + bgMargin + 10;
        int maxTextLength = 0;
        int maxCountLength = 0;
        int posX = xOffset + bgMargin;
        int posY = yOffset + bgMargin;
        int bgColor = 0xA0000000;
        int textColor = 0xFFFFFFFF;
        boolean useBackground = true;
        boolean useShadow = false;
        final int size = Math.min(list.size(), maxLines);

        // Only Chuck Norris can divide by zero
        if (scale == 0d)
        {
            return 0;
        }

        for (int i = 0; i < size; ++i)
        {
            MaterialListEntry entry = list.get(i);
            maxTextLength = Math.max(maxTextLength, font.getWidth(entry.getStack().getName().getString()));
            int multiplier = this.materialList.getMultiplier();
            int count = multiplier == 1 ? entry.getCountMissing() - entry.getCountAvailable() : entry.getCountTotal();
            count *= multiplier;
            String strCount = GuiBase.TXT_RED + this.getFormattedCountString(count, entry.getStack().getMaxCount()) + GuiBase.TXT_RST;
            maxCountLength = Math.max(maxCountLength, font.getWidth(strCount));
        }

        final int maxLineLength = maxTextLength + maxCountLength + 30;

        switch (alignment)
        {
            case TOP_RIGHT:
            case BOTTOM_RIGHT:
                posX = (int) ((GuiUtils.getScaledWindowWidth() / scale) - maxLineLength - xOffset - bgMargin);
                break;
            case CENTER:
                posX = (int) ((GuiUtils.getScaledWindowWidth() / scale / 2) - (maxLineLength / 2) - xOffset);
                break;
            default:
        }

        if (scale != 1 && scale != 0)
        {
            yOffset = (int) (yOffset / scale);
        }

        posY = RenderUtils.getHudPosY(posY, yOffset, contentHeight, scale, alignment);
        posY += RenderUtils.getHudOffsetForPotions(alignment, scale, mc.player);

        if (scale != 1d)
        {
            matrixStack.push();
            matrixStack.scale((float) scale, (float) scale, (float) scale);

            textStack.push();
            textStack.scale((float) scale, (float) scale, (float) scale);

            RenderSystem.applyModelViewMatrix();
        }

        if (useBackground)
        {
            RenderUtils.drawRect(posX - bgMargin, posY - bgMargin,
                                 maxLineLength + bgMargin * 2, contentHeight + bgMargin, bgColor);
        }

        int x = posX;
        int y = posY + 12;

        RenderUtils.setupBlend();

        for (int i = 0; i < size; ++i)
        {
            mc.getItemRenderer().renderInGui(list.get(i).getStack(), x, y);
            y += lineHeight;
        }

        if (scale != 1d)
        {
            matrixStack.pop();
            RenderSystem.applyModelViewMatrix();
        }

        String title = GuiBase.TXT_BOLD + StringUtils.translate("litematica.gui.button.material_list") + GuiBase.TXT_RST;

        if (useShadow)
        {
            font.drawWithShadow(textStack, title, posX + 2, posY + 2, textColor);
        }
        else
        {
            font.draw(textStack, title, posX + 2, posY + 2, textColor);
        }

        final int itemCountTextColor = Configs.Colors.MATERIAL_LIST_HUD_ITEM_COUNTS.getIntegerValue();
        x = posX + 18;
        y = posY + 16;

        for (int i = 0; i < size; ++i)
        {
            MaterialListEntry entry = list.get(i);
            String text = entry.getStack().getName().getString();
            int multiplier = this.materialList.getMultiplier();
            int count = multiplier == 1 ? entry.getCountMissing() - entry.getCountAvailable() : entry.getCountTotal();
            count *= multiplier;
            String strCount = this.getFormattedCountString(count, entry.getStack().getMaxCount());
            int cntLen = font.getWidth(strCount);
            int cntPosX = posX + maxLineLength - cntLen - 2;

            if (useShadow)
            {
                font.drawWithShadow(textStack, text, x, y, textColor);
                font.drawWithShadow(textStack, strCount, cntPosX, y, itemCountTextColor);
            }
            else
            {
                font.draw(textStack, text, x, y, textColor);
                font.draw(textStack, strCount, cntPosX, y, itemCountTextColor);
            }

            y += lineHeight;
        }

        if (scale != 1d)
        {
            textStack.pop();
        }

        return contentHeight + 4;
    }

    protected String getFormattedCountString(int count, int maxStackSize)
    {
        String shulkerBoxAbbr = StringUtils.translate("litematica.gui.label.material_list.abbr.shulker_box");
        return MaterialListCountFormatter.formatCountString(count, maxStackSize, shulkerBoxAbbr);
    }

    public static void renderLookedAtBlockInInventory(HandledScreen<?> gui, MinecraftClient mc)
    {
        if (Configs.Generic.HIGHLIGHT_BLOCK_IN_INV.getBooleanValue() == false)
        {
            clearHighlightCache();
            return;
        }

        if (gui == null || mc == null || mc.player == null || mc.world == null)
        {
            lastLookedAtBlock = Blocks.AIR.getDefaultState();
            lastLookedAtBlocksItem = ItemStack.EMPTY;
            clearHighlightCache();
            return;
        }

        World worldSchematic = SchematicWorldHandler.getSchematicWorld();

        if (worldSchematic == null)
        {
            lastLookedAtBlock = Blocks.AIR.getDefaultState();
            lastLookedAtBlocksItem = ItemStack.EMPTY;
            clearHighlightCache();
            return;
        }

        RayTraceUtils.RayTraceWrapper traceWrapper = RayTraceUtils.getHudBlockTrace(mc.world, mc.player, 10, true, true, false);

        if (traceWrapper != null && traceWrapper.getHitType() == RayTraceUtils.RayTraceWrapper.HitType.SCHEMATIC_BLOCK)
        {
            BlockPos pos = traceWrapper.getBlockHitResult().getBlockPos();
            BlockState state = worldSchematic.getBlockState(pos);

            if (state != lastLookedAtBlock)
            {
                lastLookedAtBlock = state;
                lastLookedAtBlocksItem = MaterialCache.getInstance().getRequiredBuildItemForState(state);
            }

            Color4f color = Configs.Colors.HIGHTLIGHT_BLOCK_IN_INV_COLOR.getColor();
            highlightSlotsWithItem(lastLookedAtBlocksItem, gui, color, mc);
        }
        else
        {
            clearHighlightCache();
        }
    }

    public static void highlightSlotsWithItem(ItemStack referenceItem, HandledScreen<?> gui, Color4f color, MinecraftClient mc)
    {
        if (gui == null || mc == null || mc.player == null || mc.world == null || referenceItem == null || referenceItem.isEmpty())
        {
            clearHighlightCache();
            return;
        }

        List<Slot> slots = gui.getScreenHandler().slots;
        long now = System.currentTimeMillis();
        boolean contextChanged = gui != lastHighlightGui.get()
                || mc.world != lastHighlightWorld.get()
                || mc.player != lastHighlightPlayer.get()
                || slots.size() != lastHighlightSlotCount
                || fi.dy.masa.malilib.util.InventoryUtils.areStacksEqual(referenceItem, lastHighlightItem) == false;
        boolean scanExpired = lastHighlightScanTime == 0L
                || now < lastHighlightScanTime
                || (now - lastHighlightScanTime) >= HIGHLIGHT_SCAN_INTERVAL_MS;

        if (contextChanged || scanExpired)
        {
            cachedHighlightedSlotIndices.clear();

            for (int i = 0; i < slots.size(); ++i)
            {
                Slot slot = slots.get(i);

                if (slot.hasStack() &&
                    (fi.dy.masa.malilib.util.InventoryUtils.areStacksEqual(slot.getStack(), referenceItem) ||
                     InventoryUtils.doesShulkerBoxContainItem(slot.getStack(), referenceItem)))
                {
                    cachedHighlightedSlotIndices.add(i);
                }
            }

            lastHighlightGui = new WeakReference<>(gui);
            lastHighlightWorld = new WeakReference<>(mc.world);
            lastHighlightPlayer = new WeakReference<>(mc.player);
            lastHighlightItem = referenceItem.copy();
            lastHighlightSlotCount = slots.size();
            lastHighlightScanTime = now;
        }

        if (cachedHighlightedSlotIndices.isEmpty())
        {
            return;
        }

        RenderSystem.disableTexture();
        RenderUtils.setupBlend();
        int guiX = ((IMixinHandledScreen) gui).litematica_getX();
        int guiY = ((IMixinHandledScreen) gui).litematica_getY();

        for (int index : cachedHighlightedSlotIndices)
        {
            if (index >= 0 && index < slots.size())
            {
                Slot slot = slots.get(index);

                if (slot.hasStack())
                {
                    renderOutlinedBox(guiX + slot.x, guiY + slot.y, 16, 16, color.intValue, color.intValue | 0xFF000000, 1f);
                }
            }
        }

        RenderUtils.color(1f, 1f, 1f, 1f);
        RenderSystem.enableTexture();
    }

    private static void clearHighlightCache()
    {
        lastHighlightGui = new WeakReference<>(null);
        lastHighlightWorld = new WeakReference<>(null);
        lastHighlightPlayer = new WeakReference<>(null);
        lastHighlightItem = ItemStack.EMPTY;
        lastHighlightSlotCount = -1;
        lastHighlightScanTime = 0L;
        cachedHighlightedSlotIndices.clear();
    }

    public static void renderOutlinedBox(int x, int y, int width, int height, int colorBg, int colorBorder, float zLevel)
    {
        // Draw the background
        RenderUtils.drawRect(x + 1, y + 1, width - 2, height - 2, colorBg, zLevel);

        // Draw the border
        RenderUtils.drawOutline(x, y, width, height, 1, colorBorder, zLevel);
    }
}
