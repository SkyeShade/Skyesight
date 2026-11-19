package com.skyeshade.skyesight.mixin;

import com.skyeshade.skyesight.client.compat.sodium.SkyesightSodiumCompat;
import net.neoforged.fml.loading.LoadingModList;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public final class SkyesightMixinPlugin implements IMixinConfigPlugin {
    @Override
    public void onLoad(String mixinPackage) {
    }

    @Override
    public String getRefMapperConfig() {
        return null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName != null && mixinClassName.contains(".sodium.")) {
            LoadingModList loadingMods = LoadingModList.get();
            if (loadingMods == null || loadingMods.getModFileById(SkyesightSodiumCompat.SODIUM_MOD_ID) == null) {
                return false;
            }
            // createTerrainRenderList changed its return type in Sodium 0.8, so its hook comes in two versions.
            if (mixinClassName.endsWith(".RenderSectionManagerRenderLayerDebugMixin")) {
                return !SkyesightSodiumCompat.isSodium08(SkyesightMixinPlugin.class.getClassLoader());
            }
            if (mixinClassName.endsWith(".RenderSectionManagerRenderLayerDebugMixin08")) {
                return SkyesightSodiumCompat.isSodium08(SkyesightMixinPlugin.class.getClassLoader());
            }
            return true;
        }
        return true;
    }

    @Override
    public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
    }

    @Override
    public List<String> getMixins() {
        return null;
    }

    @Override
    public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }

    @Override
    public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
    }
}
