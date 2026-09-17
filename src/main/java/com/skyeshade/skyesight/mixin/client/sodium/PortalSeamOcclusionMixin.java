package com.skyeshade.skyesight.mixin.client.sodium;
import com.skyeshade.skyesight.client.portal.PortalSeamFaces;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockOcclusionCache;
import net.minecraft.core.*;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(BlockOcclusionCache.class)
public abstract class PortalSeamOcclusionMixin {
    @Inject(method="shouldDrawSide",at=@At("HEAD"),cancellable=true,remap=false)
    private void skyesight$face(BlockState state,BlockGetter level,BlockPos pos,Direction face,CallbackInfoReturnable<Boolean> cir) {
        if(PortalSeamFaces.preserve(level,pos,face))cir.setReturnValue(true);
    }
}
