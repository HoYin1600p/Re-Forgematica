package org.thinkingstudio.forgematica.mixin;

import fi.dy.masa.litematica.world.WorldSchematic;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.world.World;
import net.minecraftforge.client.model.ModelDataManager;
import net.minecraftforge.client.model.data.IModelData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Desc;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Collections;
import java.util.Map;

@Mixin(ModelDataManager.class)
public abstract class MixinModelDataManager {

    /**
     * Prevents Forge's {@code ModelDataManager} from tracking or crashing on
     * {@link WorldSchematic} block entities (or unattached/null block entities),
     * since Forge only permits model data queries against the active client world.
     */
    @Inject(method = "requestModelDataRefresh", at = @At("HEAD"), cancellable = true, remap = false)
    private static void requestModelDataRefresh(BlockEntity blockEntity, CallbackInfo cir) {
        if (blockEntity == null || blockEntity.getWorld() == null || blockEntity.getWorld() instanceof WorldSchematic) {
            cir.cancel();
        }
    }

    @Inject(
            target = @Desc(value = "getModelData", args = {World.class, ChunkPos.class}, ret = Map.class),
            at = @At("HEAD"),
            cancellable = true,
            remap = false
    )
    private static void getModelData(World world, ChunkPos pos, CallbackInfoReturnable<Map<BlockPos, IModelData>> cir) {
        if (world == null || world instanceof WorldSchematic) {
            cir.setReturnValue(Collections.emptyMap());
        }
    }
}
