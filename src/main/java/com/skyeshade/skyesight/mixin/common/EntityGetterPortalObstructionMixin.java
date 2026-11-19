package com.skyeshade.skyesight.mixin.common;

import com.skyeshade.skyesight.portal.PortalObstruction;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.EntityGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntityGetter.class)
public interface EntityGetterPortalObstructionMixin {
    // This is the one question vanilla asks before placing a block (BlockItem.canPlace), on both sides,
    // so answering it here keeps the refusal, and the missing swing, exactly where vanilla has them.
    @Inject(method = "isUnobstructed(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/shapes/VoxelShape;)Z",
            at = @At("RETURN"), cancellable = true)
    private void skyesight$throughPortal(Entity entity, VoxelShape shape, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && (Object) this instanceof Level level && PortalObstruction.blocked(level, entity, shape))
            cir.setReturnValue(false);
    }
}
