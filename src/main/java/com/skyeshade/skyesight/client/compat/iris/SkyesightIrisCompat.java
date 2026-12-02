package com.skyeshade.skyesight.client.compat.iris;

import com.skyeshade.skyesight.Skyesight;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LevelRenderer;
import net.neoforged.fml.ModList;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Iris is optional and only ever touched by reflection, so nothing here loads an Iris class unless Iris is installed.
 *
 * <p>Under a shader pack Iris draws the world into its own targets and composites them onto the main target when
 * {@code LevelRenderer.renderLevel} returns, and while its pipeline is current every vanilla and Sodium draw uses
 * the pack's programs and lands in those targets. Portal views are drawn after that composite, in plain vanilla, by
 * making Iris believe for the length of {@link #useVanillaPipeline()} that no pack is loaded.
 */
public final class SkyesightIrisCompat {
    private static final String IRIS_MOD_ID = "iris";
    private static final String IRIS_CLASS = "net.irisshaders.iris.Iris";
    private static final String PIPELINE_MANAGER_CLASS = "net.irisshaders.iris.pipeline.PipelineManager";
    private static final String PIPELINE_INTERFACE = "net.irisshaders.iris.pipeline.WorldRenderingPipeline";
    private static final String VANILLA_PIPELINE_CLASS = "net.irisshaders.iris.pipeline.VanillaRenderingPipeline";

    private static final VanillaPipelineScope NO_SCOPE = new VanillaPipelineScope(null, null, null, null);

    private static Boolean irisLoaded;
    private static Object irisApi;
    private static Method isShaderPackInUse;
    private static Method getSunPathRotation;
    private static boolean apiFailed;

    private static boolean swapResolved;
    private static Method getPipelineManager;
    private static Field managerPipeline;
    private static Field levelRendererPipeline;
    private static Class<?> vanillaPipelineClass;
    private static Object vanillaPipeline;
    private static int scopeDepth;

    private SkyesightIrisCompat() {}

    public static boolean isIrisLoaded() {
        if (irisLoaded == null) {
            ModList mods = ModList.get();
            if (mods == null) {
                return false;
            }
            irisLoaded = mods.isLoaded(IRIS_MOD_ID);
        }
        return irisLoaded;
    }

    /** True while a pack is drawing the world; false inside {@link #useVanillaPipeline()}. */
    public static boolean isShaderPackInUse() {
        if (!isIrisLoaded() || !resolveApi()) {
            return false;
        }
        try {
            return (boolean) isShaderPackInUse.invoke(irisApi);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    public static float getSunPathRotation() {
        if (!isIrisLoaded() || !resolveApi()) {
            return 0.0F;
        }
        try {
            return (float) getSunPathRotation.invoke(irisApi);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return 0.0F;
        }
    }

    /**
     * True when a shader pack is active and its pipeline can be stood aside, so portal views should be drawn after
     * Iris's final composite inside {@link #useVanillaPipeline()} instead of during the world pass.
     */
    public static boolean shouldDrawPortalsAfterShaderPack() {
        return isShaderPackInUse() && resolveSwap();
    }

    /**
     * Makes Iris's current pipeline its vanilla one until the scope closes. Iris picks shader programs, Sodium chunk
     * programs and render targets from the pipeline manager on every draw, so everything drawn inside the scope is
     * plain vanilla and goes to whatever target is bound. Does nothing without Iris or without an active pack.
     */
    public static VanillaPipelineScope useVanillaPipeline() {
        if (scopeDepth > 0 || !isShaderPackInUse() || !resolveSwap()) {
            return NO_SCOPE;
        }
        try {
            Object manager = getPipelineManager.invoke(null);
            Object previous = managerPipeline.get(manager);
            if (previous == null || vanillaPipelineClass.isInstance(previous)) {
                return NO_SCOPE;
            }
            LevelRenderer levelRenderer = Minecraft.getInstance().levelRenderer;
            Object previousLevelPipeline = null;
            if (levelRendererPipeline != null && levelRenderer != null) {
                previousLevelPipeline = levelRendererPipeline.get(levelRenderer);
                // Iris's LevelRenderer hooks (sky phases, clouds, weather) call into this field, which is null
                // outside renderLevel. Give them the vanilla pipeline, whose phase calls do nothing.
                levelRendererPipeline.set(levelRenderer, vanillaPipeline);
            }
            managerPipeline.set(manager, vanillaPipeline);
            scopeDepth++;
            return new VanillaPipelineScope(manager, previous, levelRenderer, previousLevelPipeline);
        } catch (ReflectiveOperationException | RuntimeException e) {
            disableSwap("could not stand the shader pipeline aside", e);
            return NO_SCOPE;
        }
    }

    public static final class VanillaPipelineScope implements AutoCloseable {
        private final Object manager;
        private final Object previous;
        private final LevelRenderer levelRenderer;
        private final Object previousLevelPipeline;
        private boolean closed;

        private VanillaPipelineScope(Object manager, Object previous, LevelRenderer levelRenderer, Object previousLevelPipeline) {
            this.manager = manager;
            this.previous = previous;
            this.levelRenderer = levelRenderer;
            this.previousLevelPipeline = previousLevelPipeline;
        }

        /** True when the pack's pipeline really is stood aside. */
        public boolean active() {
            return manager != null && !closed;
        }

        @Override
        public void close() {
            if (manager == null || closed) {
                return;
            }
            closed = true;
            scopeDepth--;
            try {
                managerPipeline.set(manager, previous);
                if (levelRendererPipeline != null && levelRenderer != null) {
                    levelRendererPipeline.set(levelRenderer, previousLevelPipeline);
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                // Leaving Iris on the vanilla pipeline would silently turn the pack off; say so loudly.
                Skyesight.LOGGER.error("[Skyesight] Could not restore the Iris shader pipeline", e);
                disableSwap("could not restore the shader pipeline", e);
            }
        }
    }

    private static boolean resolveApi() {
        if (irisApi != null) {
            return true;
        }
        if (apiFailed) {
            return false;
        }
        try {
            Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object api = apiClass.getMethod("getInstance").invoke(null);
            isShaderPackInUse = api.getClass().getMethod("isShaderPackInUse");
            getSunPathRotation = api.getClass().getMethod("getSunPathRotation");
            irisApi = api;
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            apiFailed = true;
            Skyesight.LOGGER.warn("[Skyesight] Iris is installed but its API could not be read: {}", e.toString());
            return false;
        }
    }

    private static boolean resolveSwap() {
        if (swapResolved) {
            return vanillaPipeline != null;
        }
        swapResolved = true;
        try {
            Class<?> iris = Class.forName(IRIS_CLASS);
            Class<?> managerClass = Class.forName(PIPELINE_MANAGER_CLASS);
            Class<?> pipelineInterface = Class.forName(PIPELINE_INTERFACE);
            Class<?> vanillaClass = Class.forName(VANILLA_PIPELINE_CLASS);
            Method managerGetter = iris.getMethod("getPipelineManager");
            Field pipelineField = managerClass.getDeclaredField("pipeline");
            if (!pipelineInterface.isAssignableFrom(pipelineField.getType())) {
                throw new NoSuchFieldException("PipelineManager.pipeline has type " + pipelineField.getType().getName());
            }
            pipelineField.setAccessible(true);

            Field levelField = null;
            for (Field field : LevelRenderer.class.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers()) && field.getType() == pipelineInterface) {
                    field.setAccessible(true);
                    levelField = field;
                    break;
                }
            }

            Object vanilla = allocateWithoutConstructor(vanillaClass);
            getPipelineManager = managerGetter;
            managerPipeline = pipelineField;
            levelRendererPipeline = levelField;
            vanillaPipelineClass = vanillaClass;
            vanillaPipeline = vanilla;
            Skyesight.LOGGER.info("[Skyesight] Iris shader packs: portal views draw after the pack's composite, in vanilla"
                    + " (LevelRenderer pipeline field: {})", levelField == null ? "missing" : levelField.getName());
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            disableSwap("this Iris version is not supported", e);
            return false;
        }
    }

    /**
     * VanillaRenderingPipeline's constructor resets Iris's global world settings (chunk vertex format, AO, block ids),
     * which would make the pack rebuild every chunk. The class has no state, so allocate it without running it.
     */
    private static Object allocateWithoutConstructor(Class<?> type) throws ReflectiveOperationException {
        for (Field field : type.getDeclaredFields()) {
            if (!Modifier.isStatic(field.getModifiers())) {
                throw new NoSuchFieldException(type.getName() + " has state (" + field.getName() + "); refusing to allocate it");
            }
        }
        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field theUnsafe = unsafeClass.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        Object unsafe = theUnsafe.get(null);
        return unsafeClass.getMethod("allocateInstance", Class.class).invoke(unsafe, type);
    }

    private static void disableSwap(String reason, Throwable cause) {
        vanillaPipeline = null;
        swapResolved = true;
        Skyesight.LOGGER.warn("[Skyesight] Portal views under Iris shader packs disabled: {} ({})", reason, cause.toString());
    }
}
