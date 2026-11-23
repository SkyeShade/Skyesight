package com.skyeshade.skyesight.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.skyeshade.skyesight.server.portal.PortalSeamPlacements;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(BlockItem.class)
public abstract class PortalSeamBlockPlacementMixin {
    @WrapMethod(method="place")
    private InteractionResult skyesight$ownedCell(BlockPlaceContext context,Operation<InteractionResult> original) {
        return PortalSeamPlacements.place(context, original::call);
    }
}
