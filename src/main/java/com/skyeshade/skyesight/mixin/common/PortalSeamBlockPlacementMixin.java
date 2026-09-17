package com.skyeshade.skyesight.mixin.common;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.skyeshade.skyesight.portal.*;
import com.skyeshade.skyesight.server.portal.PortalInteractionContext;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(BlockItem.class)
public abstract class PortalSeamBlockPlacementMixin {
    @WrapMethod(method="place")
    private InteractionResult skyesight$ownedCell(BlockPlaceContext context,Operation<InteractionResult> original) {
        var player=context.getPlayer(); var scope=PortalInteractionContext.forEntity(player);
        if(scope==null)return original.call(context);
        var pos=PortalSeamPlacement.sourceCell(scope.link,context.getClickedPos(),scope.sourcePosition.add(0,player.getEyeHeight(),0));
        if(pos==null)return original.call(context);
        var level=scope.sourceLevel;
        if(level instanceof ServerLevel server) {
            for(int x=(pos.getX()-1)>>4;x<=(pos.getX()+1)>>4;x++)
                for(int z=(pos.getZ()-1)>>4;z<=(pos.getZ()+1)>>4;z++)
                    if(server.getChunkSource().getChunkNow(x,z)==null)return InteractionResult.FAIL;
        }
        if(!level.getWorldBorder().isWithinBounds(pos)||!level.mayInteract(player,pos))return InteractionResult.FAIL;
        var hit=PortalTraversalMath.position(scope.link.target(),scope.link.source(),context.getClickLocation());
        var normal=PortalTraversalMath.rotate(Vec3.atLowerCornerOf(context.getClickedFace().getNormal()),
                PortalTraversalMath.rotation(scope.link.target().rotation(),scope.link.source().rotation()));
        var face=Direction.getNearest(normal.x,normal.y,normal.z);
        try(var ignored=PortalInteractionContext.sourceScope()) {
            if(!player.mayUseItemAt(pos,face,context.getItemInHand()))return InteractionResult.FAIL;
            var mapped=new BlockPlaceContext(level,player,context.getHand(),context.getItemInHand(),new BlockHitResult(hit,face,pos,false)) {
                @Override public boolean canPlace() { return getLevel().getBlockState(pos).canBeReplaced(this); }
                @Override public net.minecraft.core.BlockPos getClickedPos() { return pos; }
            };
            return original.call(mapped);
        }
    }
}
