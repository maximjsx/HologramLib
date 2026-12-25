package com.maximde.hologramlib.listener;

import com.github.retrooper.packetevents.event.PacketListener;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.protocol.entity.data.EntityData;
import com.github.retrooper.packetevents.protocol.entity.data.EntityDataTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityMetadata;
import com.maximde.hologramlib.HologramLib;
import com.maximde.hologramlib.hologram.HologramManager;
import com.maximde.hologramlib.hologram.TextHologram;
import com.maximde.hologramlib.hologram.ViewerText;
import com.maximde.hologramlib.utils.MiniMessage;
import com.maximde.hologramlib.utils.PacketPeek;
import lombok.RequiredArgsConstructor;
import me.tofaa.entitylib.meta.display.TextDisplayMeta;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Puts each viewer's own text, from {@link TextHologram#setTextProvider}, PlaceholderAPI and MiniPlaceholders, into
 * the text packets on their way out.
 */
@RequiredArgsConstructor
public class PerPlayerTextListener implements PacketListener {

    private static final int MAX_CACHED_TEXTS = 4096;

    // most viewers get the same text, so parse each one once
    private static final Map<String, Component> PARSED_TEXTS = new ConcurrentHashMap<>();

    private final HologramManager hologramManager;

    /**
     * Works out the text of every viewer of {@code hologram} again and sends it to those whose text changed since
     * the last refresh. Meant for the main thread, where placeholder expansions are safe to call.
     *
     * @param sentTexts the text each viewer got last time, kept by the hologram between refreshes
     */
    public static void refresh(TextHologram hologram, Map<UUID, ViewerText> sentTexts) {
        List<Player> viewers = hologram.getViewers();
        Set<UUID> viewerIds = viewers.stream().map(Player::getUniqueId).collect(Collectors.toSet());
        sentTexts.keySet().retainAll(viewerIds);

        for (Player viewer : viewers) {
            send(hologram, sentTexts, viewer);
        }
    }

    /**
     * Like {@link #refresh(TextHologram, Map)} for one viewer, when only what they see can have changed.
     */
    public static void refresh(TextHologram hologram, Map<UUID, ViewerText> sentTexts, Player viewer) {
        if (!hologram.hasViewer(viewer.getUniqueId())) return;
        send(hologram, sentTexts, viewer);
    }

    private static void send(TextHologram hologram, Map<UUID, ViewerText> sentTexts, Player viewer) {
        ViewerText text = hologram.getViewerText(viewer);
        if (text.equals(sentTexts.put(viewer.getUniqueId(), text))) return;
        // onPacketSend puts this text in, so it is not worked out a second time on a netty thread
        hologram.offerPendingText(viewer.getUniqueId(), text);
        HologramLib.getPlayerManager().sendPacket(viewer, new WrapperPlayServerEntityMetadata(hologram.getEntityID(),
                List.of(new EntityData<>(TextDisplayMeta.OFFSET, EntityDataTypes.ADV_COMPONENT, Component.empty()))));
    }

    @Override
    public void onPacketSend(@NotNull PacketSendEvent event) {
        if (event.getPacketType() != PacketType.Play.Server.ENTITY_METADATA) return;
        // this runs for the metadata of every entity on the server, most servers have no hologram it could be for
        if (!hologramManager.hasPerPlayerTexts()) return;
        // only the id is read until it is a hologram
        int entityId = PacketPeek.firstVarInt(event);
        if (!(hologramManager.findHologramByEntityId(entityId) instanceof TextHologram hologram)) return;
        if (!hologram.hasPerPlayerText()) return;
        if (!(event.getPlayer() instanceof Player player)) return;

        WrapperPlayServerEntityMetadata packet = new WrapperPlayServerEntityMetadata(event);
        List<EntityData<?>> metadata = packet.getEntityMetadata();
        if (metadata.stream().noneMatch(data -> data.getType() == EntityDataTypes.ADV_COMPONENT)) return;

        ViewerText pending = hologram.takePendingText(player.getUniqueId());
        Component text = parse(hologram, pending != null ? pending : hologram.getViewerText(player));
        List<EntityData<?>> filled = new ArrayList<>(metadata.size());
        for (EntityData<?> data : metadata) {
            filled.add(data.getType() == EntityDataTypes.ADV_COMPONENT
                    ? new EntityData<>(data.getIndex(), EntityDataTypes.ADV_COMPONENT, text)
                    : data);
        }
        packet.setEntityMetadata(filled);
        event.markForReEncode(true);
    }

    /**
     * Forgets the parsed texts, for when the same text parses to something else now.
     */
    public static void clearParsedTexts() {
        PARSED_TEXTS.clear();
    }

    private static Component parse(TextHologram hologram, ViewerText viewerText) {
        if (viewerText.parsed() != null) return viewerText.parsed();
        String text = viewerText.raw();
        Component cached = PARSED_TEXTS.get(text);
        if (cached != null) return cached;
        if (PARSED_TEXTS.size() >= MAX_CACHED_TEXTS) PARSED_TEXTS.clear();
        Component parsed = MiniMessage.get(hologram.replaceFontImages(text));
        PARSED_TEXTS.put(text, parsed);
        return parsed;
    }
}
