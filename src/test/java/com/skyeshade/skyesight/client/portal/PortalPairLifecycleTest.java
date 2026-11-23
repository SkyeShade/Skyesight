package com.skyeshade.skyesight.client.portal;

import com.skyeshade.skyesight.api.internal.PortalViews;
import com.skyeshade.skyesight.api.PortalEndpoint;
import com.skyeshade.skyesight.api.PortalPairSettings;
import com.skyeshade.skyesight.api.SkyesightPortalApi;
import com.skyeshade.skyesight.network.SkyesightPortalPairPayload;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PortalPairLifecycleTest {
    private static final PortalEndpoint A = PortalEndpoint.of("a", Vec3.ZERO, Direction.NORTH);
    private static final PortalEndpoint B = PortalEndpoint.of("b", new Vec3(20, 0, 0), Direction.EAST);

    private static void define(UUID id, long revision) {
        PortalPairClient.receive(SkyesightPortalPairPayload.define(id, revision, A, B, PortalPairSettings.defaults()));
    }

    private static void remove(UUID id, long revision) {
        PortalPairClient.receive(SkyesightPortalPairPayload.remove(id, revision));
    }

    @Test
    void stablePairIdSurvivesTwentyRemovalCyclesAndStalePackets() {
        UUID id = UUID.randomUUID();
        String a = SkyesightPortalPairPayload.portalId(id, true);
        String b = SkyesightPortalPairPayload.portalId(id, false);
        long generation = 0;
        for (int revision = 1; revision <= 20; revision++) {
            define(id, revision);
            var view = PortalViews.getPortal(a);
            assertNotNull(view);
            assertEquals(b, view.pairedId());
            assertTrue(view.generation() > generation);
            generation = view.generation();
            remove(id, revision - 1);
            assertSame(view, PortalViews.getPortal(a));
            remove(id, revision);
            assertNull(PortalViews.getPortal(a));
            assertNull(PortalViews.getPortal(b));
            define(id, revision);
            assertNull(PortalViews.getPortal(a));
        }
    }

    @Test
    void removalBeforeDefinitionLeavesTombstone() {
        UUID id = UUID.randomUUID();
        String a = SkyesightPortalPairPayload.portalId(id, true);
        remove(id, 8);
        define(id, 8);
        assertNull(PortalViews.getPortal(a));
        define(id, 9);
        assertNotNull(PortalViews.getPortal(a));
        remove(id, 9);
    }
}
