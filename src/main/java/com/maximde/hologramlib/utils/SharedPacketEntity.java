package com.maximde.hologramlib.utils;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.protocol.ProtocolManager;
import com.github.retrooper.packetevents.netty.buffer.ByteBufHelper;
import com.github.retrooper.packetevents.protocol.entity.type.EntityType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import me.tofaa.entitylib.EntityLib;
import me.tofaa.entitylib.wrapper.WrapperEntity;
import org.jetbrains.annotations.ApiStatus;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Writes a packet for its viewers once per client version and sends each viewer a copy of the bytes. EntityLib
 * writes it again for every viewer, and for a text that means turning the whole component into NBT each time,
 * which was most of what a text change cost on the thread that made it. Packet listeners still get every
 * viewer's packet on its own and can change it, each copy has its own buffer.
 */
@ApiStatus.Internal
public class SharedPacketEntity extends WrapperEntity {

    public SharedPacketEntity(EntityType entityType) {
        super(entityType);
    }

    @Override
    public void sendPacketToViewers(PacketWrapper<?> packet) {
        if (viewers.size() < 2 || EntityLib.getApi().getSettings().shouldForceBundles()) {
            super.sendPacketToViewers(packet);
            return;
        }
        ProtocolManager protocol = PacketEvents.getAPI().getProtocolManager();
        Map<ClientVersion, Object[]> written = new HashMap<>(2);
        try {
            for (UUID viewer : viewers) {
                Object channel = protocol.getChannel(viewer);
                if (channel == null) continue;
                User user = protocol.getUser(channel);
                ClientVersion version = user == null ? null : user.getClientVersion();
                Object[] buffers = written.get(version);
                if (buffers == null) {
                    buffers = protocol.transformWrappers(packet, channel, true);
                    written.put(version, buffers);
                }
                Object[] copies = new Object[buffers.length];
                for (int i = 0; i < buffers.length; i++) copies[i] = ByteBufHelper.copy(buffers[i]);
                protocol.sendPackets(channel, copies);
            }
        } finally {
            for (Object[] buffers : written.values()) {
                for (Object buffer : buffers) ByteBufHelper.release(buffer);
            }
        }
    }
}
