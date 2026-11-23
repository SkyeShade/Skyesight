package com.skyeshade.skyesight.client.render.entity;

import com.skyeshade.skyesight.api.internal.PortalViews;
import com.skyeshade.skyesight.api.PortalDirectionality;
import com.skyeshade.skyesight.api.PortalEndpoint;
import com.skyeshade.skyesight.api.PortalPairSettings;
import com.skyeshade.skyesight.api.SkyesightPortalApi;
import com.skyeshade.skyesight.client.portal.PortalPairClient;
import com.skyeshade.skyesight.network.SkyesightPortalPairPayload;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PortalSpliceLinksTest {
    private static final PortalEndpoint A = PortalEndpoint.of("a", Level.OVERWORLD, new Vec3(.5, 64.5, 5), Direction.NORTH, 2, 3);
    private static final PortalEndpoint B = PortalEndpoint.of("b", Level.NETHER, new Vec3(.5, 64.5, 0), Direction.NORTH, 2, 3);

    private static void define(UUID id, long revision, PortalPairSettings settings) {
        PortalPairClient.receive(SkyesightPortalPairPayload.define(id, revision, A, B, settings));
    }

    @Test
    void splicingIsOffByDefaultAndCostsNothingThen() {
        UUID id = UUID.randomUUID();
        define(id, 1, PortalPairSettings.defaults());
        try {
            assertFalse(PortalPairSettings.defaults().entitySplicing());
            assertFalse(PortalSpliceLinks.any());
            assertTrue(PortalSpliceLinks.entering(Level.OVERWORLD).isEmpty());
            assertTrue(PortalSpliceLinks.exits(Level.NETHER).isEmpty());
        } finally {
            PortalPairClient.receive(SkyesightPortalPairPayload.remove(id, 1));
        }
    }

    @Test
    void bothDirectionsOfATwoWayPairNameEachOther() {
        UUID id = UUID.randomUUID();
        define(id, 1, PortalPairSettings.defaults().withEntitySplicing(true));
        try {
            assertTrue(PortalSpliceLinks.any());
            var a = PortalSpliceLinks.entering(Level.OVERWORLD);
            var b = PortalSpliceLinks.entering(Level.NETHER);
            assertEquals(1, a.size());
            assertEquals(1, b.size());
            assertEquals(b.getFirst().id(), a.getFirst().pairedId());
            assertEquals(a.getFirst().id(), b.getFirst().pairedId());
            assertEquals(A, a.getFirst().source());
            assertEquals(B, a.getFirst().target());
        } finally {
            PortalPairClient.receive(SkyesightPortalPairPayload.remove(id, 1));
        }
        assertFalse(PortalSpliceLinks.any());
        assertTrue(PortalSpliceLinks.entering(Level.OVERWORLD).isEmpty());
    }

    @Test
    void togglingSplicingKeepsTheExistingViewsAndTheirStreams() {
        UUID id = UUID.randomUUID();
        String a = SkyesightPortalPairPayload.portalId(id, true);
        define(id, 1, PortalPairSettings.defaults());
        try {
            var view = PortalViews.getPortal(a);
            define(id, 2, PortalPairSettings.defaults().withEntitySplicing(true));
            assertSame(view, PortalViews.getPortal(a));
            assertTrue(PortalSpliceLinks.any());
            define(id, 3, PortalPairSettings.defaults().withEntitySplicing(true).withRenderBackface(false));
            assertNotSame(view, PortalViews.getPortal(a));
        } finally {
            PortalPairClient.receive(SkyesightPortalPairPayload.remove(id, 3));
        }
    }

    @Test
    void oneWayPairOnlyLetsEntitiesIntoTheOpenDirectionButStillHasAnExit() {
        UUID id = UUID.randomUUID();
        define(id, 1, PortalPairSettings.defaults().withEntitySplicing(true).withDirectionality(PortalDirectionality.A_TO_B));
        try {
            assertEquals(1, PortalSpliceLinks.entering(Level.OVERWORLD).size());
            assertTrue(PortalSpliceLinks.entering(Level.NETHER).isEmpty());
            assertEquals(1, PortalSpliceLinks.exits(Level.NETHER).size());
        } finally {
            PortalPairClient.receive(SkyesightPortalPairPayload.remove(id, 1));
        }
    }
}
