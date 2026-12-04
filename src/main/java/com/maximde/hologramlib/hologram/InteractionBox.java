package com.maximde.hologramlib.hologram;


import com.github.retrooper.packetevents.protocol.entity.type.EntityType;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetPassengers;
import com.maximde.hologramlib.HologramLib;
import com.maximde.hologramlib.utils.BukkitTasks;
import com.maximde.hologramlib.utils.SharedPacketEntity;
import com.maximde.hologramlib.utils.PlayerPositions;
import com.maximde.hologramlib.utils.SleepableTask;
import com.maximde.hologramlib.utils.TaskHandle;
import com.maximde.hologramlib.utils.Vector3F;
import io.github.retrooper.packetevents.util.SpigotConversionUtil;
import lombok.Getter;
import lombok.NonNull;
import lombok.experimental.Accessors;
import me.tofaa.entitylib.meta.EntityMeta;
import me.tofaa.entitylib.meta.other.InteractionMeta;
import me.tofaa.entitylib.wrapper.WrapperEntity;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import java.util.logging.Level;

@SuppressWarnings({"unused", "UnusedReturnValue"})
@ApiStatus.Experimental
public class InteractionBox {

    @Getter
    protected Location location;

    @Getter
    protected boolean dead = true;

    @Getter @Accessors(chain = true)
    protected long updateTaskPeriod = 20L;

    @Getter @Accessors(chain = true)
    protected double maxPlayerRenderDistanceSquared = 62500;

    @Getter @Accessors(chain = true)
    protected float width = 1.0f;

    @Getter @Accessors(chain = true)
    protected float height = 1.0f;

    @Getter @Accessors(chain = true)
    protected boolean responsive = true;

    @Getter
    protected final String id;

    @Getter @Accessors(chain = true)
    protected int entityID;

    /**
     * The render mode determines which players can see the interaction:
     * - NEARBY: Only players within viewing distance
     * - ALL: All players on the server
     * - VIEWER_LIST: Only specific players added as viewers
     * - NONE: Interaction is not visible to any players
     */
    @Getter
    protected final RenderMode renderMode;

    @Getter
    protected final EntityType entityType;

    @Getter
    protected TaskHandle task;

    /**
     * Do not use this if you don't know what you are doing!
     * This interface for accessing specific setters is only for internal methods.
     */
    @Getter
    private final Internal internalAccess;

    protected WrapperEntity entity;

    private volatile int changes;

    protected @Nullable Integer attachedEntityId;

    // looked up once on attach, the viewer task would search every online player on each run otherwise
    private @Nullable Player attachedPlayer;

    // the hologram whose onInteract made this box, so a click finds it without a search
    @Nullable Hologram<?> owner;

    /**
     * Players which will not be automatically added as viewers no matter which render mode
     */
    // Read by the viewer update task while plugins hide and show players, so it has to be safe to share.
    @Getter
    private final List<Player> blacklistedViewers = new CopyOnWriteArrayList<>();

    /**
     * Checked on every viewer update. Ignored in {@link RenderMode#VIEWER_LIST}.
     */
    @Getter
    private volatile Predicate<Player> viewCondition = player -> true;

    public InteractionBox setViewCondition(@NonNull Predicate<Player> viewCondition) {
        this.viewCondition = viewCondition;
        return this;
    }

    public boolean hasViewer(UUID uuid) {
        return this.entity.hasViewer(uuid);
    }

    @FunctionalInterface
    public interface OnInteract {
        void onInteract(Player player);
    }

    private final OnInteract onInteract;

    public interface Internal {
        InteractionBox spawn(Location location, boolean ignorePitchYaw);
        void kill();
        void setLocation(Location location);
    }

    public InteractionBox(String id, OnInteract onInteract) {
        this(id, RenderMode.ALL, onInteract);
    }

    public InteractionBox(String id, RenderMode renderMode, OnInteract onInteract) {
        this.onInteract = onInteract;
        this.entityType = EntityTypes.INTERACTION;
        validateId(id);
        this.entity = new SharedPacketEntity(entityType);
        this.id = id;
        this.entityID = entity.getEntityId();
        this.renderMode = renderMode;
        this.internalAccess = new InternalSetters();
    }

    // started on spawn, a box that is never spawned or removed would keep its task forever
    private void startRunnable() {
        if (task != null && !task.isCancelled()) return;
        task = BukkitTasks.runTaskTimerSpread(this::runUpdateTick, updateTaskPeriod);
    }

    private void runUpdateTick() {
        int before = this.changes;
        updateAffectedPlayers(true);
        rest(before);
    }

    /**
     * Puts the viewer task to sleep while nobody sees this and no player is close enough to. On a big server that
     * is nearly every hologram, and their checks were what the task spent its time on.
     */
    private void rest(int changesBefore) {
        if (!(this.task instanceof SleepableTask sleepable) || this.dead || !this.entity.getViewers().isEmpty()) return;
        double reach;
        if (this.renderMode == RenderMode.VIEWER_LIST) {
            // follows the entity it rides on every run
            if (this.attachedEntityId != null) return;
            reach = -1;
        } else {
            reach = this.renderMode == RenderMode.NONE ? -1 : this.maxPlayerRenderDistanceSquared;
        }
        Location at = this.location;
        World world = at == null ? null : at.getWorld();
        if (world == null) return;
        sleepable.sleepUntilNear(world.getUID(), at.getX(), at.getY(), at.getZ(), reach);
        // something changed while the check ran, on another thread
        if (this.changes != changesBefore) sleepable.wake();
    }

    /**
     * Has to follow everything a sleeping viewer task would otherwise miss: a new place, reach, render mode or a
     * viewer added by hand.
     */
    @SuppressWarnings("NonAtomicOperationOnVolatileField") // only has to differ from what the task read
    private void viewersMayChange() {
        this.changes++;
        if (this.task instanceof SleepableTask sleepable) sleepable.wake();
    }

    private class InternalSetters implements Internal {

        @Override
        public InteractionBox spawn(Location location, boolean ignoreYawPitch) {
            InteractionBox.this.spawn(location, ignoreYawPitch);
            return InteractionBox.this;
        }

        @Override
        public void kill() {
            InteractionBox.this.kill();
        }

        @Override
        public void setLocation(Location location) {
            InteractionBox.this.setLocation(location);
        }
    }

    private void setLocation(Location location) {
        this.location = location;
        viewersMayChange();
    }

    public void show(Player player) {
        this.removeFromViewerBlacklist(player);
        this.addViewer(player);
    }

    public void hide(Player player) {
        this.addToViewerBlacklist(player);
        this.removeViewer(player);
    }

    public void addToViewerBlacklist(Player player) {
        if (!this.blacklistedViewers.contains(player)) this.blacklistedViewers.add(player);
    }

    public void removeFromViewerBlacklist(Player player) {
        this.blacklistedViewers.remove(player);
    }

    /**
     * Updates the set properties for the entity (shows them to the players).
     * Should be called after making any changes to the interaction object.
     */
    public InteractionBox update() {
        this.updateAffectedPlayers(false);
        // With notifications on, EntityLib resends every entry for each single setter.
        EntityMeta meta = this.entity.getEntityMeta();
        meta.setNotifyAboutChanges(false);
        try {
            this.applyMeta();
        } finally {
            meta.setNotifyAboutChanges(true);
        }
        return this;
    }

    // the manager's first update, see Hologram#updateAfterSpawn
    void updateAfterSpawn() {
        this.updateAffectedPlayers(true);
        EntityMeta meta = this.entity.getEntityMeta();
        meta.setNotifyAboutChanges(false);
        try {
            this.applyMeta();
        } finally {
            meta.setNotifyAboutChanges(true);
        }
    }

    /**
     * Whether this is the box of a hologram that is shown to the same players anyway. It then takes over the
     * hologram's viewers instead of working them out a second time, which halves the work of clickable holograms.
     * A box that was given its own render mode, view condition or a shorter distance keeps checking for itself.
     */
    private boolean followsOwner() {
        Hologram<?> owner = this.owner;
        if (owner == null || owner.isDead() || owner.getInteractionBox() != this) return false;
        if (this.renderMode != RenderMode.ALL && this.renderMode != RenderMode.NEARBY) return false;
        RenderMode ownerMode = owner.getRenderMode();
        if (ownerMode != RenderMode.ALL && ownerMode != RenderMode.NEARBY && ownerMode != RenderMode.NOT_ATTACHED_PLAYER) return false;
        return this.viewCondition == owner.getViewCondition()
                && this.maxPlayerRenderDistanceSquared >= owner.getMaxPlayerRenderDistanceSquared();
    }

    /**
     * Takes over the viewers of the hologram this box belongs to. Does nothing for a box that checks for itself.
     */
    void followOwner() {
        if (this.dead || !followsOwner()) return;
        Set<UUID> ownerViewers = this.owner.getViewerUUIDs();
        Set<UUID> viewers = this.entity.getViewers();
        if (viewers.isEmpty() && ownerViewers.isEmpty()) return;

        for (UUID viewer : viewers) {
            if (!ownerViewers.contains(viewer)) this.entity.removeViewer(viewer);
        }
        for (UUID viewer : ownerViewers) {
            if (viewers.contains(viewer)) continue;
            Player player = Bukkit.getPlayer(viewer);
            if (player == null || this.blacklistedViewers.contains(player)) continue;
            this.addViewer(player);
        }
    }

    protected void validateId(String id) {
        if (id.contains(" ")) {
            throw new IllegalArgumentException("The interaction ID cannot contain spaces! (" + id + ")");
        }
    }

    /**
     * THIS METHOD WILL BE MADE 'private' SOON!
     * Use HologramManager#remove(HologramInteraction) instead!
     */
    @Deprecated
    public void kill() {
        this.entity.remove();
        if (this.task != null) this.task.cancel();
        this.dead = true;
        if (attachedEntityId != null) PassengerManager.detach(attachedEntityId, this.entityID);
    }

    public InteractionBox teleport(Location newLocation) {
        this.location = newLocation;
        viewersMayChange();
        this.entity.teleport(SpigotConversionUtil.fromBukkitLocation(newLocation));
        return this;
    }

    protected EntityMeta applyMeta() {
        InteractionMeta meta = (InteractionMeta) this.entity.getEntityMeta();
        meta.setWidth(this.width);
        meta.setHeight(this.height);
        meta.setResponsive(this.responsive);
        return meta;
    }

    /**
     * Updates which players should be able to see this interaction based on the render mode.
     * For ALL mode, adds all online players.
     * For VIEWER_LIST mode, only uses manually added viewers.
     * Removes viewers who are too far away or in different worlds.
     *
     * @param sharedPositions whether the player positions every hologram shares in a tick are close enough, as they
     *                        are for the viewer task. They can be a tick old.
     */
    private void updateAffectedPlayers(boolean sharedPositions) {
        if(this.dead) return;

        if (followsOwner()) {
            followOwner();
            return;
        }

        if(renderMode == RenderMode.VIEWER_LIST) {
            if (attachedEntityId != null) {
                Player attachedPlayer = attachedPlayer();
                if (attachedPlayer != null) {
                    Location playerLocation = attachedPlayer.getLocation();
                    if (playerLocation.getWorld() != null) {
                        this.teleport(playerLocation);
                    }
                }
                Set<UUID> currentViewers = new HashSet<>(this.entity.getViewers());
                currentViewers.forEach(uuid -> {
                    Player player = Bukkit.getPlayer(uuid);
                    if (player != null && player.isOnline()) {
                        sendPacket(new WrapperPlayServerSetPassengers(
                                        attachedEntityId, addElement(PassengerManager.getPassengers(attachedEntityId), this.entityID)),
                                Collections.singletonList(player)
                        );
                    }
                });
            }
            return;
        }

        if(this.location == null) {
            Bukkit.getLogger().log(Level.WARNING, "Tried to update interaction with ID " + this.id + " entity type " + this.entityType.getName().getKey() + ". But the location is not set!");
            return;
        }

        World world = this.location.getWorld();

        if (world != null && (this.renderMode == RenderMode.ALL || this.renderMode == RenderMode.NEARBY || this.renderMode == RenderMode.NOT_ATTACHED_PLAYER)) {
            PlayerPositions.Snapshot inWorld = sharedPositions ? PlayerPositions.of(world) : PlayerPositions.take(world);
            Player hiddenFrom = this.renderMode == RenderMode.NOT_ATTACHED_PLAYER ? attachedPlayer() : null;
            Set<UUID> viewers = this.entity.getViewers();
            Set<UUID> viewersToRemove = viewers.isEmpty() ? null : new HashSet<>(viewers);

            for (int index = 0; index < inWorld.size(); index++) {
                // the distance comes first, it is the cheapest check and sorts out most players
                if (inWorld.distanceSquared(index, this.location) > this.maxPlayerRenderDistanceSquared) continue;
                Player player = inWorld.players()[index];
                if (!player.isOnline() || player.equals(hiddenFrom)) continue;
                if (this.blacklistedViewers.contains(player) || !this.viewCondition.test(player)) continue;
                if (viewersToRemove != null) viewersToRemove.remove(player.getUniqueId());
                this.addViewer(player);
            }

            if (viewersToRemove != null) viewersToRemove.forEach(this.entity::removeViewer);
        }
    }

    protected void sendPacket(PacketWrapper<?> packet, List<Player> players) {
        if (this.renderMode == RenderMode.NONE) return;

        players.forEach(player ->
                HologramLib.getPlayerManager().sendPacket(player, packet));
    }

    private void spawn(Location location, boolean ignorePitchYaw) {
        this.location = location;
        if(ignorePitchYaw) {
            this.location.setPitch(0);
            this.location.setYaw(0);
        }
        this.entity.spawn(SpigotConversionUtil.fromBukkitLocation(this.location));
        this.dead = false;
        startRunnable();
        viewersMayChange();
    }

    private void spawn(Location location) {
        this.spawn(location, false);
    }

    /**
     * Attaches this interaction to a player.
     * @param player The player to attach the interaction to
     */
    public void attachToPlayer(Player player) {
        attach(player.getEntityId());
    }

    /**
     * Gets the player associated with the given entity ID.
     * @param entityId The entity ID to search for
     * @return The player if found, null otherwise
     */
    private Player getPlayerByEntityId(int entityId) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getEntityId() == entityId) {
                return player;
            }
        }
        return null;
    }

    /**
     * The player this interaction is attached to, null when it is attached to another entity, to none or the player
     * left.
     */
    private @Nullable Player attachedPlayer() {
        Player player = this.attachedPlayer;
        return player != null && player.isOnline() ? player : null;
    }

    /**
     * Attaches this interaction to another entity, making it ride the target entity.
     * <b>Warning:</b> Keep in mind that the interaction's location is not automatically
     * updated when it is attached to another entity, so if the entity moves too far
     * away from the interaction's location, the interaction may be unloaded.
     * To work around this, you will need to teleport the interaction to the entity's
     * location when the entity is moved far away from the interaction's original location.
     *
     * @param entityId The entity id to attach the interaction to
     */
    @ApiStatus.Experimental
    public void attach(int entityId) {
        if (attachedEntityId != null) PassengerManager.detach(attachedEntityId, this.entityID);
        attachedEntityId = entityId;
        attachedPlayer = getPlayerByEntityId(entityId);
        PassengerManager.attach(entityId, this.entityID);
        viewersMayChange();

        if (renderMode == RenderMode.NOT_ATTACHED_PLAYER) {
            Player attachedPlayer = attachedPlayer();
            if (attachedPlayer != null) {
                removeViewer(attachedPlayer);
            }
        }

        WrapperPlayServerSetPassengers attachPacket = new WrapperPlayServerSetPassengers(entityId, addElement(PassengerManager.getPassengers(entityId), this.entityID));
        BukkitTasks.runTaskAsync(() -> this.entity.sendPacketsToViewers(attachPacket));
    }

    /**
     * Detaches the interaction from its attached entity, if any.
     */
    @ApiStatus.Experimental
    public void detach() {
        if (attachedEntityId != null) {
            if (renderMode == RenderMode.NOT_ATTACHED_PLAYER) {
                Player previouslyAttachedPlayer = attachedPlayer();
                if (previouslyAttachedPlayer != null) {
                    addViewer(previouslyAttachedPlayer);
                }
            }

            PassengerManager.detach(attachedEntityId, this.entityID);
            WrapperPlayServerSetPassengers detachPacket = new WrapperPlayServerSetPassengers(attachedEntityId, removeElement(PassengerManager.getPassengers(attachedEntityId), this.entityID));
            BukkitTasks.runTaskAsync(() -> this.entity.sendPacketsToViewers(detachPacket));
            attachedEntityId = null;
            attachedPlayer = null;
            viewersMayChange();
        }
    }

    /**
     * Adds an element to the array if it is not already present.
     */
    public static int[] addElement(int[] array, int element) {
        for (int value : array) if (value == element) return array;

        int[] result = Arrays.copyOf(array, array.length + 1);
        result[array.length] = element;
        return result;
    }

    /**
     * Removes all occurrences of the specified element from the given array.
     */
    public static int[] removeElement(int[] array, int element) {
        int count = 0;
        for (int value : array) if (value == element) count++;

        if (count == 0) return array;
        int[] result = new int[array.length - count];
        int i = 0;
        for (int value : array) if (value != element) result[i++] = value;
        return result;
    }

    /**
     * Attaches entities to this interaction.
     * @param entityIDs The passengers
     */
    public void addPassenger(int... entityIDs) {
        this.entity.addPassengers(entityIDs);
    }

    public Set<Integer> getPassengers() {
        return this.entity.getPassengers();
    }

    public InteractionBox setUpdateTaskPeriod(long updateTaskPeriod) {
        this.updateTaskPeriod = updateTaskPeriod;
        if (task != null && !task.isCancelled()) {
            task.cancel();
            task = null;
            startRunnable();
        }
        return this;
    }

    public InteractionBox setMaxPlayerRenderDistanceSquared(double maxPlayerRenderDistanceSquared) {
        this.maxPlayerRenderDistanceSquared = maxPlayerRenderDistanceSquared;
        viewersMayChange();
        return this;
    }

    public InteractionBox setWidth(float width) {
        this.width = width;
        return this;
    }

    public InteractionBox setHeight(float height) {
        this.height = height;
        return this;
    }

    public InteractionBox setSize(Vector3F size) {
        this.width = size.getX();
        this.height = size.getY();
        return this;
    }

    public InteractionBox setSize(float width, float height) {
        this.width = width;
        this.height = height;
        return this;
    }

    public InteractionBox setResponsive(boolean responsive) {
        this.responsive = responsive;
        return this;
    }

    public InteractionBox addViewer(Player player) {
        // The viewer task adds every player again each run, the passenger packet must only go to new viewers.
        if (this.entity.hasViewer(player.getUniqueId())) return this;
        this.entity.addViewer(player.getUniqueId());
        viewersMayChange();
        if (attachedEntityId != null)
            sendPacket(new WrapperPlayServerSetPassengers(
                            attachedEntityId, addElement(PassengerManager.getPassengers(attachedEntityId), this.entityID)),
                    Collections.singletonList(player)
            );
        return this;
    }

    /**
     * Whether the viewer checks are paused, see {@link Hologram#isSleeping()}.
     */
    public boolean isSleeping() {
        return this.task instanceof SleepableTask sleepable && sleepable.isAsleep();
    }

    public InteractionBox removeViewer(Player player) {
        this.entity.removeViewer(player.getUniqueId());
        return this;
    }

    public Set<UUID> getViewerUUIDs() {
        return this.entity.getViewers();
    }

    public List<Player> getViewers() {
        Set<UUID> viewerUUIDs = this.entity.getViewers();
        List<Player> viewers = new ArrayList<>(viewerUUIDs.size());
        viewerUUIDs.forEach(uuid -> {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                viewers.add(player);
            }
        });
        return viewers;
    }

    public InteractionBox addAllViewers(List<Player> viewerList) {
        viewerList.forEach(this::addViewer);
        return this;
    }

    public InteractionBox removeAllViewers() {
        this.entity.getViewers().forEach(this.entity::removeViewer);
        return this;
    }

    public void triggerInteraction(Player player) {
        this.onInteract.onInteract(player);
    }

    /**
     * Creates a copy of this interaction with a new ID.
     * The new ID will be the original ID with '_copy_' followed by a random number appended.
     * @return A new HologramInteraction instance with copied properties
     */
    public InteractionBox copy() {
        int randomNumber = ThreadLocalRandom.current().nextInt(100000);
        return this.copy(this.id + "_copy_" + randomNumber);
    }

    /**
     * Creates a copy of this interaction with a new ID.
     * @return A new HologramInteraction instance with copied properties
     */
    public InteractionBox copy(String id) {
        InteractionBox copy = new InteractionBox(id, this.renderMode, this.onInteract);
        copy.width = this.width;
        copy.height = this.height;
        copy.responsive = this.responsive;
        copy.setUpdateTaskPeriod(this.updateTaskPeriod);
        copy.maxPlayerRenderDistanceSquared = this.maxPlayerRenderDistanceSquared;
        copy.setViewCondition(this.viewCondition);
        return copy;
    }

    /**
     * Gets the size as a Vector3F (width, height, 0).
     */
    public Vector3F getSize() {
        return new Vector3F(this.width, this.height, 0);
    }
}
