package com.skyeshade.skyesight.api.internal;

import com.skyeshade.skyesight.api.internal.SkyesightPortalRaycast.Link;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.*;

/** Clip the entering half-space without moving the mathematical ray or loading missing chunks. */
public final class PortalBlockRaycast {
    public static BlockHitResult clip(Level level,Vec3 from,Vec3 to,Entity actor,Link entry,int side) {
        var context=new ClipContext(from,to,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,actor);
        if(entry==null || !(entry.aperture() instanceof PortalRegionAperture)) return level.clip(context);
        return new BlockGetter() {
            public BlockState getBlockState(BlockPos pos) {
                if(PortalTraversalMath.local(entry.target(),Vec3.atCenterOf(pos)).z*side<0)
                    return Blocks.AIR.defaultBlockState();
                if(level instanceof net.minecraft.server.level.ServerLevel server) {
                    var chunk=server.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
                    return chunk==null?Blocks.AIR.defaultBlockState():chunk.getBlockState(pos);
                }
                return level.getBlockState(pos);
            }
            public BlockEntity getBlockEntity(BlockPos pos) { return null; }
            public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
            public int getHeight() { return level.getHeight(); }
            public int getMinBuildHeight() { return level.getMinBuildHeight(); }
        }.clip(context);
    }
}
