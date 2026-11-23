package com.skyeshade.skyesight.network;

import com.skyeshade.skyesight.api.*;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/**
 * Server-only origin. The pair revision fences stale definitions and removals.
 */
public record SkyesightPortalPairPayload(UUID owner, long revision, int action,
                                         PortalEndpoint a, PortalEndpoint b,
                                         PortalPairSettings settings) implements CustomPacketPayload {
    public static final int DEFINE = 0, REMOVE = 1;
    public static final Type<SkyesightPortalPairPayload> TYPE = new Type<>(ResourceLocation.parse("skyesight:portal_pair"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SkyesightPortalPairPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                buf.writeUUID(p.owner);
                buf.writeVarLong(p.revision);
                buf.writeVarInt(p.action);
                if (p.action == DEFINE) {
                    writeEndpoint(buf, p.a);
                    writeEndpoint(buf, p.b);
                    PortalPairWire.write(buf, p.settings);
                }
            }, buf -> {
                UUID owner = buf.readUUID();
                long revision = buf.readVarLong();
                int action = buf.readVarInt();
                if (action != DEFINE) return remove(owner, revision);
                return define(owner, revision, readEndpoint(buf), readEndpoint(buf), PortalPairWire.read(buf));
            });

    public static SkyesightPortalPairPayload define(UUID owner, long revision, PortalEndpoint a, PortalEndpoint b,
                                                    PortalPairSettings settings) {
        return new SkyesightPortalPairPayload(owner, revision, DEFINE, a, b, settings);
    }

    public static SkyesightPortalPairPayload remove(UUID owner, long revision) {
        return new SkyesightPortalPairPayload(owner, revision, REMOVE, null, null, null);
    }

    private static void writeEndpoint(RegistryFriendlyByteBuf buf, PortalEndpoint endpoint) {
        buf.writeResourceLocation(endpoint.dimension().location());
        buf.writeDouble(endpoint.center().x);
        buf.writeDouble(endpoint.center().y);
        buf.writeDouble(endpoint.center().z);
        buf.writeEnum(endpoint.facing());
        buf.writeUtf(endpoint.id());
        buf.writeFloat(endpoint.width());
        buf.writeFloat(endpoint.height());
        buf.writeQuaternion(endpoint.rotation());
    }

    private static PortalEndpoint readEndpoint(RegistryFriendlyByteBuf buf) {
        var dimension = ResourceKey.create(Registries.DIMENSION, buf.readResourceLocation());
        Vec3 position = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
        var facing = buf.readEnum(Direction.class);
        var id = buf.readUtf();
        float width = buf.readFloat(), height = buf.readFloat();
        return new PortalEndpoint(id, dimension, position, facing, buf.readQuaternion(), width, height);
    }

    public static String portalId(UUID owner, boolean a) {
        return "skyesight:pair_" + owner + (a ? "_a" : "_b");
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
