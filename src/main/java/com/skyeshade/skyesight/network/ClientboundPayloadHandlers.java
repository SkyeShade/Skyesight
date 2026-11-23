package com.skyeshade.skyesight.network;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.neoforged.neoforge.network.handling.IPayloadHandler;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Clientbound payloads are registered on both sides, but their handlers are client code. The client installs them
 * here while the mod is constructed, so the common registration never names a client class and a dedicated server
 * never loads one. Installed handlers run on the client main thread.
 */
public final class ClientboundPayloadHandlers {
    private static final Map<CustomPacketPayload.Type<?>, Consumer<?>> HANDLERS = new ConcurrentHashMap<>();

    private ClientboundPayloadHandlers() {}

    public static <T extends CustomPacketPayload> void install(CustomPacketPayload.Type<T> type, Consumer<T> handler) {
        HANDLERS.put(type, handler);
    }

    @SuppressWarnings("unchecked")
    static <T extends CustomPacketPayload> IPayloadHandler<T> dispatch(CustomPacketPayload.Type<T> type) {
        return (payload, context) -> {
            var handler = (Consumer<T>) HANDLERS.get(type);
            if (handler != null) context.enqueueWork(() -> handler.accept(payload));
        };
    }
}
