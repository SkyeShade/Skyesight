package com.skyeshade.skyesight.client.compat.sodium;

import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.SortedRenderLists;
import net.caffeinemc.mods.sodium.client.render.viewport.Viewport;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;

/**
 * Builds Sodium render lists from hand-picked sections on both Sodium 0.6 and 0.8.
 * 0.6 has VisibleChunkCollector(frame); 0.8 replaced it with
 * OcclusionSectionCollector(frame, TaskQueueType, TaskQueueType), and from 0.8 on
 * RenderSectionManager builds renderLists from its sectionCollector in finalizeRenderLists.
 * Everything goes through reflection so neither class is linked when the other Sodium is loaded.
 */
public final class SodiumSectionCollectors {
    private static final String SODIUM_06_COLLECTOR =
            "net.caffeinemc.mods.sodium.client.render.chunk.lists.VisibleChunkCollector";
    private static final String SODIUM_08_COLLECTOR =
            "net.caffeinemc.mods.sodium.client.render.chunk.lists.OcclusionSectionCollector";
    private static final String SODIUM_08_TASK_QUEUE_TYPE =
            "net.caffeinemc.mods.sodium.client.render.chunk.TaskQueueType";

    private static final MethodHandle CREATE;
    private static final MethodHandle VISIT;
    private static final MethodHandle CREATE_RENDER_LISTS;
    // Only set on Sodium 0.8+, where the manager's render lists come from this field.
    private static final Field MANAGER_SECTION_COLLECTOR;

    static {
        try {
            MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            ClassLoader loader = RenderSectionManager.class.getClassLoader();
            Class<?> collector;
            MethodHandle create;
            Field sectionCollectorField = null;
            if (classExists(SODIUM_08_COLLECTOR, loader)) {
                collector = Class.forName(SODIUM_08_COLLECTOR, false, loader);
                Class<?> queueType = Class.forName(SODIUM_08_TASK_QUEUE_TYPE, false, loader);
                // The queue types only route pending rebuilds into task lists, which these
                // collectors never hand to Sodium's scheduler, so the least urgent one is used.
                Object alwaysDefer = queueType.getField("ALWAYS_DEFER").get(null);
                create = lookup.findConstructor(collector,
                        MethodType.methodType(void.class, int.class, queueType, queueType));
                create = MethodHandles.insertArguments(create, 1, alwaysDefer, alwaysDefer);
                sectionCollectorField = RenderSectionManager.class.getDeclaredField("sectionCollector");
                sectionCollectorField.setAccessible(true);
            } else {
                collector = Class.forName(SODIUM_06_COLLECTOR, false, loader);
                create = lookup.findConstructor(collector, MethodType.methodType(void.class, int.class));
            }
            CREATE = create.asType(MethodType.methodType(Object.class, int.class));
            VISIT = lookup.findVirtual(collector, "visit",
                            MethodType.methodType(void.class, RenderSection.class))
                    .asType(MethodType.methodType(void.class, Object.class, RenderSection.class));
            CREATE_RENDER_LISTS = lookup.findVirtual(collector, "createRenderLists",
                            MethodType.methodType(SortedRenderLists.class, Viewport.class))
                    .asType(MethodType.methodType(SortedRenderLists.class, Object.class, Viewport.class));
            MANAGER_SECTION_COLLECTOR = sectionCollectorField;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Unsupported Sodium version: no known section collector", e);
        }
    }

    private SodiumSectionCollectors() {}

    public static Object create(int frame) {
        try {
            return CREATE.invokeExact(frame);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public static void visit(Object collector, RenderSection section) {
        try {
            VISIT.invokeExact(collector, section);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    public static SortedRenderLists createRenderLists(Object collector, Viewport viewport) {
        try {
            return (SortedRenderLists) CREATE_RENDER_LISTS.invokeExact(collector, viewport);
        } catch (Throwable t) {
            throw rethrow(t);
        }
    }

    /**
     * Makes the manager draw this collector's sections this frame. Called from the end of
     * createTerrainRenderList: Sodium 0.6 reads renderLists directly, 0.8 builds them from
     * sectionCollector afterwards in finalizeRenderLists.
     *
     * @return the lists to store in renderLists on 0.6, or null on 0.8 where Sodium builds them
     */
    public static SortedRenderLists installForFrame(RenderSectionManager manager, Object collector, Viewport viewport) {
        if (MANAGER_SECTION_COLLECTOR == null) {
            return createRenderLists(collector, viewport);
        }
        try {
            MANAGER_SECTION_COLLECTOR.set(manager, collector);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        return null;
    }

    private static boolean classExists(String name, ClassLoader loader) {
        try {
            Class.forName(name, false, loader);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException runtime) return runtime;
        if (t instanceof Error error) throw error;
        return new IllegalStateException(t);
    }
}
