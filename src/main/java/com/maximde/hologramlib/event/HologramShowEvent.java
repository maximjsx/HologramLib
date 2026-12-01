package com.maximde.hologramlib.event;

import com.maximde.hologramlib.hologram.Hologram;
import lombok.Getter;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
import org.jspecify.annotations.NonNull;

/**
 * A player became a viewer of a hologram, because they came into range, were added by hand or it was spawned next to
 * them. The place to work out content that is only worth having while somebody looks.
 * <p>
 * On Paper it is called on the thread the viewer was added on. That is the server thread for the viewer checks, and
 * the event is asynchronous when a plugin adds a viewer from another thread. On Folia it is called on the thread that
 * owns the player, a tick after the viewer was added. Nothing is built or called while no plugin listens.
 */
@Getter
public final class HologramShowEvent extends Event {

    private static final HandlerList HANDLERS = new HandlerList();

    private final Hologram<?> hologram;
    private final Player player;

    public HologramShowEvent(Hologram<?> hologram, Player player) {
        super(!Bukkit.isPrimaryThread());
        this.hologram = hologram;
        this.player = player;
    }

    @Override
    public @NonNull HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
