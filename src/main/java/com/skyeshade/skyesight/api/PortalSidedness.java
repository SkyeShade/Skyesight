package com.skyeshade.skyesight.api;

/**
 * Which faces of an endpoint act as a window. The front is the side you stand on when you look in the
 * endpoint's {@link PortalEndpoint#facing() facing} direction, i.e. the positive side of its normal. Use
 * FRONT_ONLY for a window set into a wall, so the back doesn't draw inside the wall.
 */
public enum PortalSidedness {
    FRONT_ONLY, BACK_ONLY, BOTH;

    /** Whether a viewer at {@code signedDistance} along the endpoint normal sees through this endpoint. */
    public boolean allows(double signedDistance) {
        return this == BOTH || (this == FRONT_ONLY ? signedDistance >= 0 : signedDistance <= 0);
    }
}
