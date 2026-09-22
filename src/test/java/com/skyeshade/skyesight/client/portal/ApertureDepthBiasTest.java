package com.skyeshade.skyesight.client.portal;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the contract of the aperture coverage bias.
 * <p>
 * The bias itself can only be judged on a GPU, and is verified at runtime against measured pixel counts.
 * What can be pinned here is the part a future edit could break without anyone noticing: the direction and
 * the magnitude. Biasing away from the viewer would make the artifact worse rather than better, and a
 * magnitude large enough to be visually meaningful would let the portal win against geometry that is
 * genuinely in front of it, which is the failure this pass is specifically required to avoid.
 */
class ApertureDepthBiasTest {
    @AfterEach
    void restoreDefault() {
        SecondaryPortalCompositePass.apertureDepthBias(0.0F, -1.0F);
    }

    @Test
    void defaultsBiasTheApertureTowardTheViewer() {
        assertTrue(SecondaryPortalCompositePass.apertureDepthBiasUnits() < 0.0F,
                "the epsilon must pull the aperture toward the viewer");
    }

    @Test
    void defaultsUseNoSlopeFactor() {
        // glPolygonOffset's factor term multiplies the polygon's maximum depth slope. An aperture strip is
        // a quad hundreds of blocks long, so viewed obliquely that term is unbounded, and using it gave the
        // portal enough depth advantage to punch through walls and pillars plainly in front of it. The
        // epsilon must stay a bounded number of depth-buffer units.
        assertEquals(0.0F, SecondaryPortalCompositePass.apertureDepthBiasFactor(),
                "a slope factor makes the epsilon unbounded at oblique angles");
    }

    @Test
    void defaultEpsilonStaysATieBreak() {
        assertTrue(SecondaryPortalCompositePass.apertureDepthBiasUnits() >= -4.0F,
                "the epsilon is a tie-break between coplanar surfaces, not a depth offset");
    }

    @Test
    void biasIsConfigurableForDiagnosis() {
        SecondaryPortalCompositePass.apertureDepthBias(0.0F, 0.0F);
        assertEquals(0.0F, SecondaryPortalCompositePass.apertureDepthBiasFactor());
        assertEquals(0.0F, SecondaryPortalCompositePass.apertureDepthBiasUnits());
        SecondaryPortalCompositePass.apertureDepthBias(-3.5F, -0.5F);
        assertEquals(-3.5F, SecondaryPortalCompositePass.apertureDepthBiasFactor());
        assertEquals(-0.5F, SecondaryPortalCompositePass.apertureDepthBiasUnits());
    }
}
