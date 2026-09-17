package com.skyeshade.skyesight.mixin.common;

import com.skyeshade.skyesight.server.SkyesightServerBlockUpdateBroadcaster;
import com.skyeshade.skyesight.server.SkyesightServerViewTracker;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Forwards destination block changes to the portal views watching them.
 * <p>
 * This deliberately hooks {@code markAndNotifyBlock} rather than {@code ServerLevel.sendBlockUpdated}.
 * Vanilla only calls {@code sendBlockUpdated} when the chunk is at least {@link
 * net.minecraft.server.level.FullChunkStatus#BLOCK_TICKING}, but remote portal terrain is held at FULL by a
 * non-ticking region ticket on purpose, so a hook on {@code sendBlockUpdated} never fires for exactly the
 * chunks a portal view is showing: the server would change the block while the secondary world kept
 * rendering (and colliding with) the stale one. {@code markAndNotifyBlock} runs for every real block change
 * regardless of chunk status and receives both states, so it is the one site that sees them all.
 */
@Mixin(Level.class)
public abstract class LevelPortalBlockUpdateMixin {
    @Inject(method = "markAndNotifyBlock", at = @At("HEAD"))
    private void skyesight$forwardToPortalViews(
            BlockPos pos,
            LevelChunk chunk,
            BlockState oldState,
            BlockState newState,
            int flags,
            int recursionLeft,
            CallbackInfo ci
    ) {
        // Cheapest rejections first: this runs for every block change on the server.
        if (SkyesightServerViewTracker.isEmpty()) {
            return;
        }

        if ((flags & Block.UPDATE_CLIENTS) == 0) {
            return;
        }

        if (oldState == newState || oldState.equals(newState)) {
            return;
        }

        if (!((Object) this instanceof ServerLevel level)) {
            return;
        }

        // Mirror vanilla's own guard: only broadcast a change that actually took effect.
        if (level.getBlockState(pos) != newState) {
            return;
        }

        SkyesightServerBlockUpdateBroadcaster.send(level, pos, newState);
    }
}
