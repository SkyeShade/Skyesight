package com.skyeshade.skyesight.api.internal;

import com.skyeshade.skyesight.api.*;

public enum PortalCachePolicy {
    HARD_INVALIDATE,
    SOFT_REPLACE,
    DISABLE_RETAIN_CACHE,
    REMOVE,
    CLEAR,
    STALE_PACKET_DROP
}
