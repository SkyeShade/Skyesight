package com.skyeshade.skyesight.mixin.client;
import com.skyeshade.skyesight.client.portal.PortalSeamFaces;
import net.minecraft.core.*;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
@Mixin(Block.class)
public abstract class PortalSeamFaceMixin {
    @Inject(method="shouldRenderFace",at=@At("HEAD"),cancellable=true)
    private static void skyesight$face(BlockState state,BlockGetter level,BlockPos pos,Direction face,BlockPos neighbor,CallbackInfoReturnable<Boolean> cir) {
        if(PortalSeamFaces.preserve(level,pos,face))cir.setReturnValue(true);
    }
}
