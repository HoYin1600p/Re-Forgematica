package fi.dy.masa.litematica.util;

import fi.dy.masa.litematica.Litematica;
import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.malilib.gui.GuiBase;
import fi.dy.masa.malilib.gui.Message.MessageType;
import fi.dy.masa.malilib.util.Constants;
import fi.dy.masa.malilib.util.InfoUtils;
import net.minecraft.block.ShulkerBoxBlock;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.player.PlayerInventory;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ToolItem;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtList;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.screen.ScreenHandler;
import net.minecraft.screen.slot.Slot;
import net.minecraft.util.Hand;
import net.minecraft.util.collection.DefaultedList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public class InventoryUtils
{
    private static final List<Integer> PICK_BLOCKABLE_SLOTS = new ArrayList<>();
    private static int nextPickSlotIndex;

    public static void setPickBlockableSlots(String configStr)
    {
        PICK_BLOCKABLE_SLOTS.clear();
        String[] parts = configStr.split(",");

        for (String str : parts)
        {
            try
            {
                int slotNum = Integer.parseInt(str) - 1;

                if (PlayerInventory.isValidHotbarIndex(slotNum) &&
                    PICK_BLOCKABLE_SLOTS.contains(slotNum) == false)
                {
                    PICK_BLOCKABLE_SLOTS.add(slotNum);
                }
            }
            catch (NumberFormatException ignore)
            {
                Litematica.logger.debug("Ignoring invalid pick-blockable hotbar slot value '{}'", str);
            }
        }
    }

    public static List<Integer> getPickBlockableHotbarSlots()
    {
        return new ArrayList<>(PICK_BLOCKABLE_SLOTS);
    }

    public static void setPickedItemToHand(ItemStack stack, MinecraftClient mc)
    {
        int slotNum = mc.player.getInventory().getSlotWithStack(stack);
        setPickedItemToHand(slotNum, stack, mc);
    }

    public static void setPickedItemToHand(int sourceSlot, ItemStack stack, MinecraftClient mc)
    {
        PlayerEntity player = mc.player;
        PlayerInventory inventory = player.getInventory();

        if (PlayerInventory.isValidHotbarIndex(sourceSlot))
        {
            inventory.selectedSlot = sourceSlot;
        }
        else
        {
            if (PICK_BLOCKABLE_SLOTS.size() == 0)
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.WARNING, "litematica.message.warn.pickblock.no_valid_slots_configured");
                return;
            }

            int hotbarSlot = sourceSlot;

            if (sourceSlot == -1 || PlayerInventory.isValidHotbarIndex(sourceSlot) == false)
            {
                hotbarSlot = getEmptyPickBlockableHotbarSlot(inventory);
            }

            if (hotbarSlot == -1)
            {
                boolean hasVerifiedSurvivalSource = EntityUtils.isCreativeMode(player) == false && sourceSlot != -1;
                hotbarSlot = getPickBlockTargetSlot(player, stack, hasVerifiedSurvivalSource);
            }

            if (hotbarSlot != -1)
            {
                inventory.selectedSlot = hotbarSlot;

                if (EntityUtils.isCreativeMode(player))
                {
                    inventory.main.set(hotbarSlot, stack.copy());
                }
                else
                {
                    fi.dy.masa.malilib.util.InventoryUtils.swapItemToMainHand(stack.copy(), mc);
                }

                WorldUtils.setEasyPlaceLastPickBlockTime();
            }
            else
            {
                InfoUtils.showGuiOrInGameMessage(MessageType.WARNING, "litematica.message.warn.pickblock.no_suitable_slot_found");
            }
        }
    }

    public static PrinterItemRequestResult trySelectItemForPrinter(@Nullable ItemStack stack, @Nullable MinecraftClient mc)
    {
        return trySelectItemForPrinter(stack, mc, true);
    }

    public static PrinterItemRequestResult trySelectItemForPrinter(
            @Nullable ItemStack stack,
            @Nullable MinecraftClient mc,
            boolean allowBackpackPull)
    {
        if (mc == null || mc.player == null || mc.world == null || stack == null || stack.isEmpty())
        {
            return PrinterItemRequestResult.MISSING_OR_COOLDOWN;
        }

        if (getPrinterUsedHandForItem(mc.player, stack) != null)
        {
            return PrinterItemRequestResult.AVAILABLE_IN_HAND;
        }

        if (SophisticatedBackpacksCompat.hasPendingTransfer())
        {
            return PrinterItemRequestResult.PENDING_TRANSFER;
        }

        PlayerInventory inv = mc.player.getInventory();
        ItemStack stackCopy = stack.copy();
        int slot = findPrinterMatchingSlot(inv, stackCopy);

        if (PlayerInventory.isValidHotbarIndex(slot))
        {
            inv.selectedSlot = slot;
            WorldUtils.setEasyPlaceLastPickBlockTime();
            return PrinterItemRequestResult.REQUESTED_PICK;
        }

        int safeHotbarSlot = selectSafeHotbarSlot(inv, true);

        if (slot != -1)
        {
            if (safeHotbarSlot == -1)
            {
                return PrinterItemRequestResult.BLOCKED_UNSAFE_SLOT;
            }

            if (EntityUtils.isCreativeMode(mc.player))
            {
                if (mc.interactionManager == null)
                {
                    return PrinterItemRequestResult.MISSING_OR_COOLDOWN;
                }

                inv.selectedSlot = safeHotbarSlot;
                inv.main.set(safeHotbarSlot, stackCopy);
                mc.interactionManager.clickCreativeStack(mc.player.getStackInHand(Hand.MAIN_HAND), 36 + safeHotbarSlot);
            }
            else
            {
                int prevSelected = inv.selectedSlot;
                ItemStack matchedStack = inv.main.get(slot).copy();
                inv.selectedSlot = safeHotbarSlot;
                boolean swapped = fi.dy.masa.malilib.util.InventoryUtils.swapItemToMainHand(matchedStack, mc);

                if (swapped == false)
                {
                    inv.selectedSlot = prevSelected;
                    return PrinterItemRequestResult.MISSING_OR_COOLDOWN;
                }
            }

            WorldUtils.setEasyPlaceLastPickBlockTime();
            return PrinterItemRequestResult.REQUESTED_PICK;
        }

        if (safeHotbarSlot == -1)
        {
            return PrinterItemRequestResult.BLOCKED_UNSAFE_SLOT;
        }

        if (EntityUtils.isCreativeMode(mc.player))
        {
            if (mc.interactionManager == null)
            {
                return PrinterItemRequestResult.MISSING_OR_COOLDOWN;
            }

            inv.selectedSlot = safeHotbarSlot;
            inv.main.set(safeHotbarSlot, stackCopy);
            mc.interactionManager.clickCreativeStack(mc.player.getStackInHand(Hand.MAIN_HAND), 36 + safeHotbarSlot);
            WorldUtils.setEasyPlaceLastPickBlockTime();
            return PrinterItemRequestResult.REQUESTED_PICK;
        }

        if (allowBackpackPull == false)
        {
            return PrinterItemRequestResult.MISSING_OR_COOLDOWN;
        }

        return SophisticatedBackpacksCompat.requestItemPull(stackCopy, mc, true)
                ? PrinterItemRequestResult.REQUESTED_PICK
                : PrinterItemRequestResult.MISSING_OR_COOLDOWN;
    }

    @Nullable
    public static Hand getPrinterUsedHandForItem(@Nullable PlayerEntity player, @Nullable ItemStack target)
    {
        if (player == null || target == null || target.isEmpty())
        {
            return null;
        }

        ItemStack mainHand = player.getMainHandStack();

        if (isPrinterStackMatch(mainHand, target))
        {
            return Hand.MAIN_HAND;
        }

        if ((mainHand == null || mainHand.isEmpty()) && isPrinterStackMatch(player.getOffHandStack(), target))
        {
            return Hand.OFF_HAND;
        }

        return null;
    }

    public static boolean isPrinterStackMatch(@Nullable ItemStack held, @Nullable ItemStack target)
    {
        if (held == null || target == null || held.isEmpty() || target.isEmpty())
        {
            return false;
        }

        boolean sameItemIgnoreDamage = ItemStack.areItemsEqualIgnoreDamage(held, target);
        boolean targetHasNbt = target.hasNbt();
        boolean exactNbtEqual = targetHasNbt && ItemStack.areNbtEqual(held, target);
        boolean heldHasProtectedData = hasProtectedPlacementNbt(held);

        return BackpackTransferState.isPrinterStackMatch(
                sameItemIgnoreDamage,
                targetHasNbt,
                exactNbtEqual,
                heldHasProtectedData);
    }

    /**
     * Returns true when a held stack carries valuable or unknown NBT that must not
     * be accidentally consumed for a plain (non-NBT) placement target. Uses an
     * allowlist via {@link BackpackTransferState#isCosmeticOnlyNbt} so only empty NBT,
     * banner patterns ({@code BlockEntityTag.Patterns/Base}), and skull textures
     * ({@code SkullOwner}) are treated as cosmetic.
     */
    public static boolean hasProtectedPlacementNbt(@Nullable ItemStack stack)
    {
        if (stack == null || stack.isEmpty())
        {
            return false;
        }

        NbtCompound nbt = stack.getNbt();
        boolean hasNbt = nbt != null;
        boolean nbtIsEmpty = hasNbt && nbt.isEmpty();
        java.util.Set<String> rootKeys = hasNbt ? nbt.getKeys() : java.util.Collections.emptySet();
        boolean hasBeTag = hasNbt && nbt.contains("BlockEntityTag", Constants.NBT.TAG_COMPOUND);
        NbtCompound beTag = hasBeTag ? nbt.getCompound("BlockEntityTag") : null;
        java.util.Set<String> beKeys = hasBeTag ? beTag.getKeys() : java.util.Collections.emptySet();
        boolean beItemsEmpty = hasBeTag && beTag.get("Items") instanceof NbtList list && list.isEmpty();

        return BackpackTransferState.isCosmeticOnlyNbt(
                SophisticatedBackpacksCompat.isSophisticatedBackpack(stack),
                stack.hasCustomName(),
                stack.hasEnchantments(),
                hasNbt,
                nbtIsEmpty,
                rootKeys,
                hasBeTag,
                beKeys,
                beItemsEmpty) == false;
    }

    private static int findPrinterMatchingSlot(PlayerInventory inv, ItemStack target)
    {
        int cosmeticFallback = -1;

        for (int i = 0; i < inv.main.size(); ++i)
        {
            ItemStack candidate = inv.main.get(i);

            if (isPrinterStackMatch(candidate, target) == false)
            {
                continue;
            }

            if (target.hasNbt() || candidate.hasNbt() == false || (candidate.getNbt() != null && candidate.getNbt().isEmpty()))
            {
                return i;
            }

            if (cosmeticFallback == -1)
            {
                cosmeticFallback = i;
            }
        }

        return cosmeticFallback;
    }

    public static boolean isContainerWithData(@Nullable ItemStack stack)
    {
        if (stack == null || stack.isEmpty())
        {
            return false;
        }

        if (stack.getItem() instanceof BlockItem blockItem)
        {
            if (blockItem.getBlock() instanceof ShulkerBoxBlock)
            {
                return true;
            }

            NbtCompound nbt = stack.getNbt();
            if (nbt != null && nbt.contains("BlockEntityTag", Constants.NBT.TAG_COMPOUND))
            {
                NbtCompound beTag = nbt.getCompound("BlockEntityTag");
                if (beTag.contains("Items", Constants.NBT.TAG_LIST) &&
                    beTag.getList("Items", Constants.NBT.TAG_COMPOUND).isEmpty() == false)
                {
                    return true;
                }
            }
        }

        return false;
    }

    public static boolean isSlotProtected(@Nullable ItemStack stack, boolean protectTools)
    {
        if (stack == null || stack.isEmpty())
        {
            return false;
        }

        if (SophisticatedBackpacksCompat.isSophisticatedBackpack(stack) ||
            isContainerWithData(stack) ||
            stack.hasCustomName() ||
            stack.hasEnchantments())
        {
            return true;
        }

        return protectTools && isToolOrDamageable(stack);
    }

    public static int selectSafeHotbarSlot(@Nullable PlayerInventory inventory)
    {
        return selectSafeHotbarSlot(inventory, true);
    }

    public static int selectSafeHotbarSlot(@Nullable PlayerInventory inventory, boolean protectTools)
    {
        if (inventory == null)
        {
            return -1;
        }

        int hotbarSize = PlayerInventory.getHotbarSize();
        BackpackTransferState.HotbarSlotInfo[] slotInfos = new BackpackTransferState.HotbarSlotInfo[hotbarSize];

        for (int i = 0; i < hotbarSize; ++i)
        {
            ItemStack slotStack = inventory.getStack(i);
            boolean empty = slotStack == null || slotStack.isEmpty();
            boolean blockItem = empty == false && slotStack.getItem() instanceof BlockItem;
            boolean backpack = empty == false && SophisticatedBackpacksCompat.isSophisticatedBackpack(slotStack);
            boolean containerWithData = empty == false && isContainerWithData(slotStack);
            boolean toolOrWeaponOrDamageable = empty == false && isToolOrDamageable(slotStack);
            boolean customNamed = empty == false && slotStack.hasCustomName();
            boolean enchanted = empty == false && slotStack.hasEnchantments();

            slotInfos[i] = new BackpackTransferState.HotbarSlotInfo(
                    i, empty, blockItem, backpack, containerWithData, toolOrWeaponOrDamageable, customNamed, enchanted);
        }

        return BackpackTransferState.selectSafeHotbarSlot(inventory.selectedSlot, slotInfos, PICK_BLOCKABLE_SLOTS, protectTools);
    }

    public static void schematicWorldPickBlock(@Nullable ItemStack stack, BlockPos pos,
                                               World schematicWorld, @Nullable MinecraftClient mc)
    {
        schematicWorldPickBlockWithResult(stack, pos, schematicWorld, mc);
    }

    public static ItemStack schematicWorldPickBlockWithResult(@Nullable ItemStack stack, BlockPos pos,
                                                              World schematicWorld, @Nullable MinecraftClient mc)
    {
        if (stack != null && stack.isEmpty() == false && mc != null && mc.player != null && mc.world != null)
        {
            PlayerInventory inv = mc.player.getInventory();
            stack = stack.copy();

            if (EntityUtils.isCreativeMode(mc.player))
            {
                BlockEntity te = schematicWorld.getBlockEntity(pos);

                // The creative mode pick block with NBT only works correctly
                // if the server world doesn't have a TileEntity in that position.
                // Otherwise it would try to write whatever that TE is into the picked ItemStack.
                if (GuiBase.isCtrlDown() && te != null && mc.world.isAir(pos))
                {
                    ItemUtils.storeTEInStack(stack, te);
                }

                setPickedItemToHand(stack, mc);
                mc.interactionManager.clickCreativeStack(mc.player.getStackInHand(Hand.MAIN_HAND), 36 + inv.selectedSlot);

                return stack.copy();
            }
            else
            {
                Hand existingHand = getPrinterUsedHandForItem(mc.player, stack);
                if (existingHand != null)
                {
                    return mc.player.getStackInHand(existingHand).copy();
                }

                int slot = findPrinterMatchingSlot(inv, stack);
                boolean shouldPick = inv.selectedSlot != slot;

                if (shouldPick && slot != -1)
                {
                    ItemStack matchedStack = inv.main.get(slot).copy();
                    setPickedItemToHand(slot, matchedStack, mc);
                    return matchedStack;
                }
                else if (slot == -1 && Configs.Generic.PICK_BLOCK_SHULKERS.getBooleanValue())
                {
                    slot = findSlotWithBoxWithItem(mc.player.playerScreenHandler, stack, false);

                    if (slot != -1)
                    {
                        ItemStack boxStack = mc.player.playerScreenHandler.slots.get(slot).getStack();
                        setPickedItemToHand(boxStack, mc);
                    }
                }

                if (slot == -1)
                {
                    SophisticatedBackpacksCompat.tryPullOrBlockPick(stack, mc);
                }

                return stack.copy();
            }
        }

        return stack != null ? stack.copy() : ItemStack.EMPTY;
    }

    private static boolean isShulkerBox(@Nullable ItemStack stack)
    {
        return stack != null && stack.isEmpty() == false &&
               stack.getItem() instanceof BlockItem blockItem &&
               blockItem.getBlock() instanceof ShulkerBoxBlock;
    }

    private static boolean canPickToSlot(
            PlayerInventory inventory,
            int slotNum,
            @Nullable ItemStack incomingStack,
            boolean creativeMode,
            boolean hasVerifiedSurvivalSourceSlot)
    {
        if (PICK_BLOCKABLE_SLOTS.contains(slotNum) == false)
        {
            return false;
        }

        ItemStack stack = inventory.getStack(slotNum);

        if (stack.isEmpty())
        {
            return true;
        }

        if (SophisticatedBackpacksCompat.isSophisticatedBackpack(stack))
        {
            return false;
        }

        if (isContainerWithData(stack))
        {
            if (BackpackTransferState.canOverwriteContainerSlot(
                    creativeMode,
                    isShulkerBox(stack),
                    isShulkerBox(incomingStack),
                    hasVerifiedSurvivalSourceSlot) == false)
            {
                return false;
            }
        }

        return (Configs.Generic.PICK_BLOCK_AVOID_DAMAGEABLE.getBooleanValue() == false ||
                stack.getItem().isDamageable() == false) &&
               (Configs.Generic.PICK_BLOCK_AVOID_TOOLS.getBooleanValue() == false ||
                (stack.getItem() instanceof ToolItem) == false);
    }

    private static int getPickBlockTargetSlot(
            PlayerEntity player,
            @Nullable ItemStack incomingStack,
            boolean hasVerifiedSurvivalSourceSlot)
    {
        if (PICK_BLOCKABLE_SLOTS.isEmpty())
        {
            return -1;
        }

        boolean creativeMode = EntityUtils.isCreativeMode(player);
        int slotNum = player.getInventory().selectedSlot;

        if (canPickToSlot(player.getInventory(), slotNum, incomingStack, creativeMode, hasVerifiedSurvivalSourceSlot))
        {
            return slotNum;
        }

        if (nextPickSlotIndex >= PICK_BLOCKABLE_SLOTS.size())
        {
            nextPickSlotIndex = 0;
        }

        for (int i = 0; i < PICK_BLOCKABLE_SLOTS.size(); ++i)
        {
            slotNum = PICK_BLOCKABLE_SLOTS.get(nextPickSlotIndex);

            if (++nextPickSlotIndex >= PICK_BLOCKABLE_SLOTS.size())
            {
                nextPickSlotIndex = 0;
            }

            if (canPickToSlot(player.getInventory(), slotNum, incomingStack, creativeMode, hasVerifiedSurvivalSourceSlot))
            {
                return slotNum;
            }
        }

        return -1;
    }

    private static int getEmptyPickBlockableHotbarSlot(PlayerInventory inventory)
    {
        for (int i = 0; i < PICK_BLOCKABLE_SLOTS.size(); ++i)
        {
            int slotNum = PICK_BLOCKABLE_SLOTS.get(i);

            if (PlayerInventory.isValidHotbarIndex(slotNum))
            {
                ItemStack stack = inventory.getStack(slotNum);

                if (stack.isEmpty())
                {
                    return slotNum;
                }
            }
        }

        return -1;
    }

    public static boolean isToolOrDamageable(@Nullable ItemStack stack)
    {
        return stack != null && stack.isEmpty() == false &&
               (stack.getItem() instanceof ToolItem || stack.getItem().isDamageable());
    }

    public static boolean doesShulkerBoxContainItem(ItemStack stack, ItemStack referenceItem)
    {
        DefaultedList<ItemStack> items = fi.dy.masa.malilib.util.InventoryUtils.getStoredItems(stack);

        if (items.size() > 0)
        {
            for (ItemStack item : items)
            {
                if (fi.dy.masa.malilib.util.InventoryUtils.areStacksEqual(item, referenceItem))
                {
                    return true;
                }
            }
        }

        return false;
    }

    public static int findSlotWithBoxWithItem(ScreenHandler container, ItemStack stackReference, boolean reverse)
    {
        final int startSlot = reverse ? container.slots.size() - 1 : 0;
        final int endSlot = reverse ? -1 : container.slots.size();
        final int increment = reverse ? -1 : 1;
        final boolean isPlayerInv = container instanceof PlayerScreenHandler;

        for (int slotNum = startSlot; slotNum != endSlot; slotNum += increment)
        {
            Slot slot = container.slots.get(slotNum);

            if ((isPlayerInv == false || fi.dy.masa.malilib.util.InventoryUtils.isRegularInventorySlot(slot.id, false)) &&
                doesShulkerBoxContainItem(slot.getStack(), stackReference))
            {
                return slot.id;
            }
        }

        return -1;
    }
}
