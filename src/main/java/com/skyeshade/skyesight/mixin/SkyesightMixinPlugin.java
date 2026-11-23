package com.skyeshade.skyesight.mixin;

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

    /**
     * True on Sodium 0.8+, where createTerrainRenderList returns a boolean and needs its own hook. Reads the class
     * file instead of loading it; the plugin runs on both sides and must not touch client classes, ours included.
     */
    private static boolean isSodium08() {
        return SkyesightMixinPlugin.class.getClassLoader()
                .getResource("net/caffeinemc/mods/sodium/client/render/chunk/lists/OcclusionSectionCollector.class") != null;
    }

    @Override
    public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
        if (mixinClassName != null && mixinClassName.contains(".sodium.")) {
            LoadingModList loadingMods = LoadingModList.get();
            if (loadingMods == null || loadingMods.getModFileById("sodium") == null) {
                return false;
            }
            // createTerrainRenderList changed its return type in Sodium 0.8, so its hook comes in two versions.
            if (mixinClassName.endsWith(".RenderSectionManagerRenderLayerDebugMixin")) {
                return !isSodium08();
            }
            if (mixinClassName.endsWith(".RenderSectionManagerRenderLayerDebugMixin08")) {
                return isSodium08();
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
