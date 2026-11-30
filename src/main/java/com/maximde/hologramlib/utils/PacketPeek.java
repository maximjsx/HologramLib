package com.maximde.hologramlib.utils;

import com.github.retrooper.packetevents.event.ProtocolPacketEvent;
import com.github.retrooper.packetevents.netty.buffer.ByteBufHelper;

/**
 * Reads from a packet without building a wrapper for it. A wrapper decodes the whole packet and makes PacketEvents
 * encode it again, far too much for the packets of entities that are not holograms.
 */
public final class PacketPeek {

    private PacketPeek() {

    }

    /**
     * The VarInt the packet starts with. That is the entity id in every entity packet HologramLib listens to.
     */
    public static int firstVarInt(ProtocolPacketEvent event) {
        Object buffer = event.getByteBuf();
        int start = ByteBufHelper.readerIndex(buffer);
        try {
            return ByteBufHelper.readVarInt(buffer);
        } finally {
            ByteBufHelper.readerIndex(buffer, start);
        }
    }

    /**
     * The VarInt array that follows the first VarInt, like the passengers after their vehicle.
     */
    public static int[] varIntArrayAfterFirst(ProtocolPacketEvent event) {
        Object buffer = event.getByteBuf();
        int start = ByteBufHelper.readerIndex(buffer);
        try {
            ByteBufHelper.readVarInt(buffer);
            int size = ByteBufHelper.readVarInt(buffer);
            if (size < 0 || size > ByteBufHelper.readableBytes(buffer)) {
                throw new IllegalStateException("VarInt array of size " + size + " does not fit its packet");
            }
            int[] values = new int[size];
            for (int index = 0; index < size; index++) {
                values[index] = ByteBufHelper.readVarInt(buffer);
            }
            return values;
        } finally {
            ByteBufHelper.readerIndex(buffer, start);
        }
    }
}
