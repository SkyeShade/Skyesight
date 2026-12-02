package com.skyeshade.skyesight.mixin.server;

import com.skyeshade.skyesight.server.portal.PortalInteractionEcho;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Hands the acting player the sounds and break effects of what they do through a portal; see {@link PortalInteractionEcho}. */
@Mixin(ServerLevel.class)
public abstract class PortalInteractionEchoMixin {
    @Inject(method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
            at = @At("TAIL"))
    private void skyesight$echoSound(Player except, double x, double y, double z, Holder<SoundEvent> sound,
                                     SoundSource source, float volume, float pitch, long seed, CallbackInfo ci) {
        PortalInteractionEcho.sound((ServerLevel) (Object) this, except, x, y, z, sound, source, volume, pitch, seed);
    }

    @Inject(method = "levelEvent", at = @At("TAIL"))
    private void skyesight$echoBreak(Player excluded, int id, BlockPos pos, int data, CallbackInfo ci) {
        PortalInteractionEcho.levelEvent((ServerLevel) (Object) this, excluded, id, pos, data);
    }
}
