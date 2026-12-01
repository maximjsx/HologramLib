package com.maximde.hologramlib.event;

import com.maximde.hologramlib.hologram.Hologram;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

import java.util.Optional;
import java.util.UUID;

/**
 * A player stopped being a viewer of a hologram, because they went out of range, left, were removed by hand or the
 * hologram was removed.
 * <p>
 * On Paper it is called on the thread the viewer was removed on. On Folia it is called on the thread that owns the
 * player, after the {@link HologramShowEvent} of the same player, or on the removing thread without a player when
 * they are gone. Nothing is built or called while no plugin listens.
 */
public final class HologramHideEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    @Getter
    private final Hologram<?> hologram;
    @Getter
    private final UUID playerId;
    private final @Nullable Player player;

    public HologramHideEvent(Hologram<?> hologram, UUID playerId, @Nullable Player player) {
        super(!Bukkit.isPrimaryThread());
        this.hologram = hologram;
        this.playerId = playerId;
        this.player = player;
    }

    /**
     * The player, empty when they are not online any more.
     */
    public Optional<Player> getPlayer() {
        return Optional.ofNullable(player);
    }

    @Override
    public @NonNull HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
