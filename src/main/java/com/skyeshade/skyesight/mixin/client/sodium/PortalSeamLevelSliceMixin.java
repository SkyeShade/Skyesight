package com.skyeshade.skyesight.mixin.client.sodium;
import com.skyeshade.skyesight.client.portal.PortalSeamFaces;
import net.caffeinemc.mods.sodium.client.world.LevelSlice;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.*;
@Mixin(LevelSlice.class)
public abstract class PortalSeamLevelSliceMixin implements PortalSeamFaces.Dimension {
    @Shadow @Final private ClientLevel level;
    public ResourceKey<Level> skyesight$dimension() { return level.dimension(); }
}
