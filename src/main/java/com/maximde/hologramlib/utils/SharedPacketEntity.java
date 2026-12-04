package com.maximde.hologramlib.utils;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.manager.protocol.ProtocolManager;
import com.github.retrooper.packetevents.netty.buffer.ByteBufHelper;
import com.github.retrooper.packetevents.netty.channel.ChannelHelper;
import com.github.retrooper.packetevents.protocol.entity.type.EntityType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import me.tofaa.entitylib.EntityLib;
import me.tofaa.entitylib.wrapper.WrapperEntity;
import org.jetbrains.annotations.ApiStatus;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

@ApiStatus.Internal
public final class SharedPacketEntity extends WrapperEntity {

    public SharedPacketEntity(EntityType entityType) {
        super(entityType);
    }

    @Override
    public void sendPacketToViewers(PacketWrapper<?> packet) {
        if (this.viewers.isEmpty()) return;
        if (EntityLib.getApi().getSettings().shouldForceBundles()) {
            super.sendPacketToViewers(packet);
            return;
        }
        ProtocolManager protocol = PacketEvents.getAPI().getProtocolManager();
        List<Object> channels = new ArrayList<>(this.viewers.size());
        for (UUID viewer : this.viewers) {
            Object channel = protocol.getChannel(viewer);
            if (channel != null && ChannelHelper.isOpen(channel)) channels.add(channel);
        }
        if (channels.isEmpty()) return;
        EncodedPacket encoded = new EncodedPacket(packet, protocol, channels.size());
        for (Object channel : channels) {
            try {
                ChannelHelper.runInEventLoop(channel, () -> encoded.send(channel));
            } catch (RuntimeException closed) {
                encoded.done();
            }
        }
    }

    private static final class EncodedPacket {
        private final PacketWrapper<?> packet;
        private final ProtocolManager protocol;
        private final AtomicInteger pending;
        private final Map<ClientVersion, Object[]> byVersion = new HashMap<>(2);

        EncodedPacket(PacketWrapper<?> packet, ProtocolManager protocol, int channels) {
            this.packet = packet;
            this.protocol = protocol;
            this.pending = new AtomicInteger(channels);
        }

        void send(Object channel) {
            try {
                if (!ChannelHelper.isOpen(channel)) return;
                Object[] buffers = buffers(channel);
                Object[] copies = new Object[buffers.length];
                for (int i = 0; i < buffers.length; i++) copies[i] = ByteBufHelper.copy(buffers[i]);
                this.protocol.sendPackets(channel, copies);
            } finally {
                done();
            }
        }

        private synchronized Object[] buffers(Object channel) {
            User user = this.protocol.getUser(channel);
            ClientVersion version = user == null ? null : user.getClientVersion();
            Object[] buffers = this.byVersion.get(version);
            if (buffers == null) {
                buffers = this.protocol.transformWrappers(this.packet, channel, true);
                this.byVersion.put(version, buffers);
            }
            return buffers;
        }

        void done() {
            if (this.pending.decrementAndGet() != 0) return;
            synchronized (this) {
                for (Object[] buffers : this.byVersion.values()) {
                    for (Object buffer : buffers) ByteBufHelper.release(buffer);
                }
                this.byVersion.clear();
            }
        }
    }
}
