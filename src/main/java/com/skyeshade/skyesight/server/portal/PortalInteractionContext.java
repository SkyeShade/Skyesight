package com.skyeshade.skyesight.server.portal;

import com.skyeshade.skyesight.api.internal.PortalTraversalMath;
import com.skyeshade.skyesight.api.internal.SkyesightPortalRaycast.Link;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A synchronous, actor-specific interaction scope. Never moves an entity or changes world ownership.
 */
public final class PortalInteractionContext implements AutoCloseable {
    private static final ThreadLocal<PortalInteractionContext> CURRENT = new ThreadLocal<>();
    /** Open scopes on any thread. The entity getters this hooks are hot, so they check this before the ThreadLocal. */
    private static final java.util.concurrent.atomic.AtomicInteger OPEN = new java.util.concurrent.atomic.AtomicInteger();
    private final PortalInteractionContext previous;
    public final Player player;
    public final Level level;
    public final Level sourceLevel;
    public final Vec3 sourcePosition;
    /** The player's pose carried through the portal. Plain fields so the hot entity getters only read this class. */
    public final Vec3 position;
    public final float yaw, pitch;
    public final AABB bounds;
    public final Link link;

    private PortalInteractionContext(Player player, Level level, Link link) {
        this.player = player;
        this.link = link;
        this.level = level;
        this.sourceLevel = player.level();
        this.sourcePosition = player.position();
        var pose = PortalTraversalMath.transform(link.source(), link.target(), player.position(),
                player.getDeltaMovement(), player.getYRot(), player.getXRot());
        this.position = pose.position();
        this.yaw = pose.yaw();
        this.pitch = pose.pitch();
        this.bounds = PortalTraversalMath.transform(player.getBoundingBox(), link.source(), link.target());
        previous = CURRENT.get();
        CURRENT.set(this);
        OPEN.incrementAndGet();
    }

    public static PortalInteractionContext open(Player player, Level level, Link link) {
        return new PortalInteractionContext(player, level, link);
    }

    public static PortalInteractionContext forEntity(Entity entity) {
        if (OPEN.get() == 0) return null;
        var context = CURRENT.get();
        return context != null && context.player == entity ? context : null;
    }

    public static boolean active() {
        return OPEN.get() != 0 && CURRENT.get() != null;
    }
    /** Temporarily restore the physical actor for a placement cell owned by the source world. */
    public static SourceScope sourceScope() { return new SourceScope(); }
    public static final class SourceScope implements AutoCloseable {
        private final PortalInteractionContext saved=CURRENT.get();
        private SourceScope() { CURRENT.remove(); }
        public void close() { if(saved!=null)CURRENT.set(saved); }
    }

    public static boolean ownsConnection(Object listener) {
        if (OPEN.get() == 0) return false;
        var c = CURRENT.get();
        return c != null && c.player instanceof ServerPlayer serverPlayer && serverPlayer.connection == listener;
    }

    @Override
    public void close() {
        OPEN.decrementAndGet();
        if (previous == null) CURRENT.remove();
        else CURRENT.set(previous);
    }
}

