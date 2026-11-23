package com.skyeshade.skyesight.network;

import com.skyeshade.skyesight.Skyesight;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * @param restHeld the client already holds every chunk of the requested square that is not in {@code chunks}.
 *                 A request only lists what is missing, so without this the server cannot tell a client that
 *                 still has its terrain (a new view generation, or a lease renewed after expiry) from one that
 *                 has nothing, and would wait forever for deliveries that are never asked for.
 */
public record SkyesightChunkRequestPayload(
        ResourceLocation viewId,
        long viewGeneration,
        long requestSequence,
        ResourceKey<Level> dimension,
        int centerChunkX,
        int centerChunkZ,
        int radius,
        List<ChunkPos> chunks,
        boolean restHeld
) implements CustomPacketPayload {
    public SkyesightChunkRequestPayload(ResourceLocation viewId, long viewGeneration, long requestSequence,
            ResourceKey<Level> dimension, int centerChunkX, int centerChunkZ, int radius, List<ChunkPos> chunks) {
        this(viewId, viewGeneration, requestSequence, dimension, centerChunkX, centerChunkZ, radius, chunks, false);
    }

    /** Sequence zero is reserved for producers without a camera request (e.g. portals). */
    public SkyesightChunkRequestPayload(ResourceLocation viewId, long viewGeneration, ResourceKey<Level> dimension,
            int centerChunkX, int centerChunkZ, int radius, List<ChunkPos> chunks) {
        this(viewId, viewGeneration, 0L, dimension, centerChunkX, centerChunkZ, radius, chunks);
    }

    public static final Type<SkyesightChunkRequestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Skyesight.MODID, "chunk_request"));

    public static final StreamCodec<RegistryFriendlyByteBuf, SkyesightChunkRequestPayload> STREAM_CODEC =
            StreamCodec.of(
                    SkyesightChunkRequestPayload::write,
                    SkyesightChunkRequestPayload::read
            );

    private static SkyesightChunkRequestPayload read(RegistryFriendlyByteBuf buffer) {
        ResourceLocation viewId = buffer.readResourceLocation();
        long viewGeneration = buffer.readVarLong();
        long requestSequence = buffer.readVarLong();
        ResourceLocation dimensionId = buffer.readResourceLocation();

        int centerChunkX = buffer.readInt();
        int centerChunkZ = buffer.readInt();
        int radius = buffer.readVarInt();

        int count = buffer.readVarInt();
        if (count < 0 || count > 256) throw new DecoderException("Remote chunk request count must be 0..256");
        List<ChunkPos> chunks = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            chunks.add(new ChunkPos(buffer.readInt(), buffer.readInt()));
        }
        boolean restHeld = buffer.readBoolean();

        return new SkyesightChunkRequestPayload(
                viewId,
                viewGeneration,
                requestSequence,
                ResourceKey.create(Registries.DIMENSION, dimensionId),
                centerChunkX,
                centerChunkZ,
                radius,
                chunks,
                restHeld
        );
    }

    private static void write(RegistryFriendlyByteBuf buffer, SkyesightChunkRequestPayload payload) {
        buffer.writeResourceLocation(payload.viewId);
        buffer.writeVarLong(payload.viewGeneration);
        buffer.writeVarLong(payload.requestSequence);
        buffer.writeResourceLocation(payload.dimension.location());

        buffer.writeInt(payload.centerChunkX);
        buffer.writeInt(payload.centerChunkZ);
        buffer.writeVarInt(payload.radius);

        buffer.writeVarInt(payload.chunks.size());

        for (ChunkPos chunk : payload.chunks) {
            buffer.writeInt(chunk.x);
            buffer.writeInt(chunk.z);
        }
        buffer.writeBoolean(payload.restHeld);
    }

    @Override
    public Type<SkyesightChunkRequestPayload> type() {
        return TYPE;
    }
}
