package com.maximde.hologramlib.hook;

import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.maximde.hologramlib.HologramLib;
import com.maximde.hologramlib.hologram.Hologram;
import com.maximde.hologramlib.hologram.TextHologram;
import com.maximde.hologramlib.hologram.custom.LeaderboardHologram;
import com.maximde.hologramlib.utils.MiniMessage;
import com.maximde.hologramlib.utils.PacketPeek;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Packet listener that filters out player head components from text displays
 * for bedrock players to prevent rendering issues.
 */
public class BedrockPlayerHeadFilter implements PacketListener {

    private static final Pattern HEAD_TAG_PATTERN = Pattern.compile("<head:[^>]+>");

    private final PacketEventsAPI<?> packetEventsAPI;
    private final PacketListenerCommon registration;

    public BedrockPlayerHeadFilter(PacketEventsAPI<?> packetEventsAPI) {
        this.packetEventsAPI = packetEventsAPI;
        // after the per player text listener or the heads come back
        this.registration = packetEventsAPI.getEventManager().registerListener(this, PacketListenerPriority.HIGH);
    }

    /**
     * Stops listening, for when HologramLib is disabled while PacketEvents keeps running.
     */
    public void unregister() {
        packetEventsAPI.getEventManager().unregisterListener(registration);
    }

    @Override
    public void onPacketSend(@NotNull PacketSendEvent event) {
        if (event.getPacketType() != PacketType.Play.Server.ENTITY_METADATA) return;

        Player player = event.getPlayer();

        handleMetadataPacket(event, player);
    }

    private void handleMetadataPacket(PacketSendEvent event, Player player) {
        // this runs for the metadata of every entity on the server, so only the id is read until it is a leaderboard
        int entityId = PacketPeek.firstVarInt(event);

        Optional<com.maximde.hologramlib.hologram.HologramManager> managerOpt = HologramLib.getManager();
        if (managerOpt.isEmpty()) return;

        Optional<Hologram<?>> hologramOptional = managerOpt.get().getHologramByEntityId(entityId);
        if (hologramOptional.isEmpty()) return;

        Hologram<?> hologram = hologramOptional.get();
        if (!(hologram instanceof TextHologram textHologram)) return;

        LeaderboardHologram leaderboard = findAssociatedLeaderboard(textHologram);
        if (leaderboard == null) return;

        LeaderboardHologram.LeaderboardOptions options = leaderboard.getOptions();

        if (!options.bedrockSupportEnabled()) return;

        LeaderboardHologram.BedrockPlayerDetector detector = options.bedrockPlayerDetector();
        if (detector == null || !detector.isBedrockPlayer(player)) return;

        WrapperPlayServerEntityMetadata packet = new WrapperPlayServerEntityMetadata(event);
        List<EntityData<?>> newMetadata = new ArrayList<>();
        boolean textModified = false;

        for (EntityData<?> data : packet.getEntityMetadata()) {
            if (data.getType() == EntityDataTypes.ADV_COMPONENT) {

                Component originalComponent = (Component) data.getValue();
                String serialized = net.kyori.adventure.text.minimessage.MiniMessage.miniMessage().serialize(originalComponent);

                String filteredText = HEAD_TAG_PATTERN.matcher(serialized).replaceAll("");

                if (!serialized.equals(filteredText)) {
                    Component filteredComponent = MiniMessage.get(filteredText);
                    newMetadata.add(new EntityData<>(
                            data.getIndex(),
                            EntityDataTypes.ADV_COMPONENT,
                            filteredComponent
                    ));
                    textModified = true;
                } else {
                    newMetadata.add(data);
                }
            } else {
                newMetadata.add(data);
            }
        }

        if (textModified) {
            packet.setEntityMetadata(newMetadata);
            event.markForReEncode(true);
        }
    }

    private LeaderboardHologram findAssociatedLeaderboard(TextHologram textHologram) {
        return LeaderboardHologram.getLeaderboardByTextHologramId(textHologram.getId());
    }
}