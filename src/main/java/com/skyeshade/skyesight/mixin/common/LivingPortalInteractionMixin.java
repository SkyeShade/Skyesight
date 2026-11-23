package com.skyeshade.skyesight.mixin.common;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.skyeshade.skyesight.server.portal.PortalInteractionContext;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LivingEntity.class)
public abstract class LivingPortalInteractionMixin {
    @ModifyReturnValue(method = "getViewYRot", at = @At("RETURN"))
    private float skyesight$look(float original, float partialTick) {
        var context = PortalInteractionContext.forEntity((LivingEntity) (Object) this);
        // LivingEntity overrides Entity's getter and reads yHeadRot directly. Direction.orderedByNearest
        // (observers/pistons/placement contexts) must see the same transformed yaw as getDirection().
        return context == null ? original : context.yaw;
    }
}
