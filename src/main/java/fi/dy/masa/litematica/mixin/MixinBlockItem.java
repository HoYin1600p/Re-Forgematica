package fi.dy.masa.litematica.mixin;

import fi.dy.masa.litematica.config.Configs;
import fi.dy.masa.litematica.util.PlacementHandler;
import fi.dy.masa.litematica.util.PlacementHandler.UseContext;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(value = BlockItem.class, priority = 980)
public abstract class MixinBlockItem extends Item
{
    private MixinBlockItem(Item.Settings builder)
    {
        super(builder);
    }

    @Shadow protected abstract BlockState getPlacementState(ItemPlacementContext context);
    @Shadow protected abstract boolean canPlace(ItemPlacementContext context, BlockState state);
    @Shadow public abstract Block getBlock();

    @Inject(method = "getPlacementState", at = @At("HEAD"), cancellable = true)
    private void modifyPlacementState(ItemPlacementContext ctx, CallbackInfoReturnable<BlockState> cir)
    {
        // Printer mode and Easy Place both encode requested state into the hit vector.
        // Gate both paths on EASY_PLACE_SP_HANDLING so singleplayer protocol decoding can be disabled cleanly.
        if (Configs.Generic.EASY_PLACE_SP_HANDLING.getBooleanValue() &&
            (Configs.Generic.EASY_PLACE_MODE.getBooleanValue() ||
             PlacementHandler.hasPlacementProtocolData(ctx)))
        {
            BlockState stateOrig = this.getBlock().getPlacementState(ctx);

            if (stateOrig != null && this.canPlace(ctx, stateOrig))
            {
                UseContext context = UseContext.from(ctx, ctx.getHand());
                BlockState modifiedState = PlacementHandler.applyPlacementProtocolToPlacementState(stateOrig, context);

                if (modifiedState == null || this.canPlace(ctx, modifiedState) == false)
                {
                    cir.setReturnValue(null);
                }
                else
                {
                    cir.setReturnValue(modifiedState);
                }
            }
        }
    }
}
