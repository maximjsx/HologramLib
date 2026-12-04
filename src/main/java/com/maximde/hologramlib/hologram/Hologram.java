package com.maximde.hologramlib.hologram;

import com.github.retrooper.packetevents.protocol.entity.type.EntityType;
import com.github.retrooper.packetevents.util.Quaternion4f;
import com.github.retrooper.packetevents.wrapper.PacketWrapper;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerSetPassengers;
import com.maximde.hologramlib.HologramLib;
import com.maximde.hologramlib.event.HologramHideEvent;
import com.maximde.hologramlib.event.HologramShowEvent;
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
import me.tofaa.entitylib.meta.display.AbstractDisplayMeta;
import me.tofaa.entitylib.wrapper.WrapperEntity;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.jetbrains.annotations.ApiStatus;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

import java.awt.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.logging.Level;

@SuppressWarnings({"unused", "UnusedReturnValue", "deprecation", "DeprecatedIsStillUsed"})
public abstract class Hologram<T extends Hologram<T>> {

    @SuppressWarnings("unchecked")
    protected T self() {
        return (T) this;
    }
    @Getter
    protected Location location;

    /**
     * Players which will not be automatically added as viewers no matter which render mode
     */
    private final Set<Player> blacklistedViewers = ConcurrentHashMap.newKeySet();

    /**
     * @return a snapshot of the blacklisted viewers; use {@link #addToViewerBlacklist(Player)} and
     * {@link #removeFromViewerBlacklist(Player)} to modify the blacklist
     */
    public List<Player> getBlacklistedViewers() {
        return new ArrayList<>(this.blacklistedViewers);
    }

    /**
     * Checked on every viewer update. Ignored in {@link RenderMode#VIEWER_LIST}.
     */
    @Getter
    protected volatile Predicate<Player> viewCondition = player -> true;

    @Getter
    protected volatile boolean dead = true;

    @Getter
    @Accessors(chain = true)
    protected boolean glowing = false;

    @Getter @Accessors(chain = true)
    protected long updateTaskPeriod = 20L;

    @Getter @Accessors(chain = true)
    protected double maxPlayerRenderDistanceSquared = 62500;

    @Getter @Accessors(chain = true)
    protected Display.Billboard billboard = Display.Billboard.CENTER;

    @Getter @Accessors(chain = true)
    protected int teleportDuration = 10;

    @Getter @Accessors(chain = true)
    protected int interpolationDurationTransformation = 10;

    @Getter @Accessors(chain = true)
    protected double viewRange = 1.0;

    @Getter @Accessors(chain = true)
    protected int brightness = -1;

    @Getter @Accessors(chain = true)
    protected boolean isInvisible = true;

    @Accessors(chain = true) @Getter
    protected int glowColor = 0;

    @Getter
    protected final String id;

    @Getter @Accessors(chain = true)
    protected int entityID;

    protected Vector3f scale = new Vector3f(1, 1, 1);
    protected Vector3f translation = new Vector3f(0, 0F, 0);

    protected Quaternion4f rightRotation = new Quaternion4f(0, 0, 0, 1);
    protected Quaternion4f leftRotation = new Quaternion4f(0, 0, 0, 1);

    /**
     * The render mode determines which players can see the hologram:
     * - NEARBY: Only players within viewing distance
     * - ALL: All players on the server
     * - VIEWER_LIST: Only specific players added as viewers
     * - NONE: Hologram is not visible to any players
     */
    @Getter
    protected RenderMode renderMode;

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

    // A subclass of another plugin may do anything in onUpdateTick, it keeps getting every run.
    private static final ClassValue<Boolean> RESTS_WITHOUT_VIEWERS = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            for (Class<?> current = type; current != null && current != Hologram.class; current = current.getSuperclass()) {
                try {
                    current.getDeclaredMethod("onUpdateTick");
                    return current.getPackageName().equals(Hologram.class.getPackageName());
                } catch (NoSuchMethodException ignored) {
                }
            }
            return true;
        }
    };

    private final boolean restsWithoutViewers = RESTS_WITHOUT_VIEWERS.get(getClass());

    protected @Nullable Integer attachedEntityId;

    // looked up once on attach, the viewer task would search every online player on each run otherwise
    private @Nullable Player attachedPlayer;

    @Getter
    protected boolean interactive;

    @Getter
    protected InteractionBox interactionBox;

    @Getter
    protected InteractionBox.OnInteract onInteract;

    public interface Internal {
        Hologram<?> spawn(Location location, boolean ignorePitchYaw);
        void kill();
        void setLocation(Location location);
    }

    protected Hologram(String id, EntityType entityType) {
        this(id, RenderMode.ALL, entityType);
    }


    protected Hologram(String id, RenderMode renderMode, EntityType entityType) {
        this.entityType = entityType;
        validateId(id);
        this.entity = new SharedPacketEntity(entityType);
        this.id = id;
        this.entityID = entity.getEntityId();
        this.renderMode = renderMode;
        this.internalAccess = new InternalSetters();
    }

    private void startRunnable() {
        if (task != null && !task.isCancelled()) return;
        // spread out, thousands of holograms spawned in one tick would check their viewers in the same tick forever
        task = BukkitTasks.runTaskTimerSpread(this::runUpdateTick, updateTaskPeriod);
    }

    private void runUpdateTick() {
        int before = this.changes;
        onUpdateTick();
        rest(before);
    }

    /**
     * Puts the viewer task to sleep while nobody sees this and no player is close enough to. On a big server that
     * is nearly every hologram, and their checks were what the task spent its time on.
     */
    private void rest(int changesBefore) {
        if (!(this.task instanceof SleepableTask sleepable) || this.dead || !this.restsWithoutViewers || !this.entity.getViewers().isEmpty()) return;
        double reach;
        if (this.renderMode == RenderMode.VIEWER_LIST) {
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
    @SuppressWarnings("NonAtomicOperationOnVolatileField")
    private void viewersMayChange() {
        this.changes++;
        if (this.task instanceof SleepableTask sleepable) sleepable.wake();
    }

    protected void onUpdateTick() {
        updateAffectedPlayers(true);
    }


    private class InternalSetters implements Internal {

        @Override
        public Hologram<?> spawn(Location location, boolean ignoreYawPitch) {
            Hologram.this.spawn(location, ignoreYawPitch);
            return Hologram.this;
        }

        @Override
        public void kill() {
            Hologram.this.kill();
        }

        @Override
        public void setLocation(Location location) {
            Hologram.this.setLocation(location);
        }
    }

    private void setLocation(Location location) {
        this.location = location;
        viewersMayChange();
    }

    /**
     * Updates the set properties for the entity (shows them to the players).
     * Should be called after making any changes to the hologram object.
     */
    public T update() {
        this.updateAffectedPlayers(false);
        sendChanges(this::applyMeta);
        return self();
    }

    // The manager's first update. Holograms spawned in the same tick share the player positions, each looking up
    // every player again is what made spawning thousands at once slow.
    void updateAfterSpawn() {
        this.updateAffectedPlayers(true);
        sendChanges(this::applyMeta);
    }

    /**
     * Sends viewers a new transformation that the client blends into over {@code interpolationTicks}, without
     * touching the hologram's own translation, rotation and scale.
     */
    void sendTransformation(Vector3f translation, Quaternionf leftRotation, Vector3f scale, int interpolationTicks) {
        AbstractDisplayMeta meta = (AbstractDisplayMeta) this.entity.getEntityMeta();
        sendChanges(() -> {
            // the delay is what starts a new interpolation
            meta.setInterpolationDelay(0);
            meta.setTransformationInterpolationDuration(interpolationTicks);
            meta.setTranslation(toVector3f(translation));
            meta.setLeftRotation(new Quaternion4f(leftRotation.x, leftRotation.y, leftRotation.z, leftRotation.w));
            meta.setScale(toVector3f(scale));
        });
    }

    /**
     * Like {@link #sendTransformation} with the second rotation too, for effects that move a hologram every tick.
     */
    @ApiStatus.Experimental
    public void showTransformation(Transformation transformation, int interpolationTicks) {
        Quaternionf left = transformation.getLeftRotation();
        Quaternionf right = transformation.getRightRotation();
        AbstractDisplayMeta meta = (AbstractDisplayMeta) this.entity.getEntityMeta();
        sendChanges(() -> {
            meta.setInterpolationDelay(0);
            meta.setTransformationInterpolationDuration(interpolationTicks);
            meta.setTranslation(toVector3f(transformation.getTranslation()));
            meta.setLeftRotation(new Quaternion4f(left.x, left.y, left.z, left.w));
            meta.setScale(toVector3f(transformation.getScale()));
            meta.setRightRotation(new Quaternion4f(right.x, right.y, right.z, right.w));
        });
    }

    /**
     * The hologram's own transformation, without any motion or effect that is playing on it.
     */
    public Transformation getTransformation() {
        return new Transformation(new Vector3f(translation),
                new Quaternionf(leftRotation.getX(), leftRotation.getY(), leftRotation.getZ(), leftRotation.getW()),
                new Vector3f(scale),
                new Quaternionf(rightRotation.getX(), rightRotation.getY(), rightRotation.getZ(), rightRotation.getW()));
    }

    protected void sendChanges(Runnable setters) {
        EntityMeta meta = this.entity.getEntityMeta();
        synchronized (meta) {
            meta.setNotifyAboutChanges(false);
            try {
                setters.run();
            } finally {
                meta.setNotifyAboutChanges(true);
            }
        }
    }

    public T setRenderMode(RenderMode newRenderMode) {
        if (newRenderMode == null) throw new IllegalArgumentException("RenderMode cannot be null");
        if (this.renderMode == newRenderMode) return self();
        BukkitTasks.runTask(() -> {
            if (this.renderMode == RenderMode.NOT_ATTACHED_PLAYER && attachedEntityId != null) {
                Player attachedPlayer = attachedPlayer();
                if (attachedPlayer != null) {
                    addViewer(attachedPlayer);
                }
            }
            this.renderMode = newRenderMode;
            viewersMayChange();
            updateAffectedPlayers(false);
        });
        return self();
    }

    protected void validateId(String id) {
        if (id.contains(" ")) {
            throw new IllegalArgumentException("The hologram ID cannot contain spaces! (" + id + ")");
        }
    }

    protected com.github.retrooper.packetevents.util.Vector3f toVector3f(Vector3f vector) {
        return new com.github.retrooper.packetevents.util.Vector3f(vector.x, vector.y, vector.z);
    }

    /**
     * THIS METHOD WILL BE MADE 'private' SOON!
     * Use HologramManager#remove(Hologram) instead!
     */
    @Deprecated
    public void kill() {
        if (HologramHideEvent.getHandlerList().getRegisteredListeners().length != 0) {
            this.entity.getViewers().forEach(this::viewerRemoved);
        }
        this.entity.remove();
        if (this.task != null) this.task.cancel();
        this.dead = true;
        if (attachedEntityId != null) PassengerManager.detach(attachedEntityId, this.entityID);
        if (this.interactionBox != null) this.interactionBox.kill();
        this.interactive = false;
    }

    public T teleport(Location newLocation) {
        this.location = newLocation;
        viewersMayChange();
        this.entity.teleport(SpigotConversionUtil.fromBukkitLocation(newLocation));
        if (this.interactionBox != null) this.interactionBox.teleport(newLocation);
        return self();
    }

    protected abstract EntityMeta applyMeta();

    public Vector3F getTranslation() {
        return new Vector3F(this.translation.x, this.translation.y, this.translation.z);
    }


    public Vector3F getScale() {
        return new Vector3F(this.scale.x, this.scale.y, this.scale.z);
    }

    /**
     * Updates which players should be able to see this hologram based on the render mode.
     * For ALL mode, adds all online players.
     * For VIEWER_LIST mode, only uses manually added viewers.
     * Removes viewers who are too far away or in different worlds.
     *
     * @param sharedPositions whether the player positions every hologram shares in a tick are close enough, as they
     *                        are for the viewer task. They can be a tick old.
     */
    private void updateAffectedPlayers(boolean sharedPositions) {
        if(this.dead) return;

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
            Bukkit.getLogger().log(Level.WARNING, "Tried to update hologram with ID " + this.id + " entity type " + this.entityType.getName().getKey() + ". But the location is not set!");
            return;
        }

        World world = this.location.getWorld();

        if (world != null &&  (this.renderMode == RenderMode.ALL || this.renderMode == RenderMode.NEARBY || this.renderMode == RenderMode.NOT_ATTACHED_PLAYER)) {
            PlayerPositions.Snapshot inWorld = sharedPositions ? PlayerPositions.of(world) : PlayerPositions.take(world);
            Player hiddenFrom = this.renderMode == RenderMode.NOT_ATTACHED_PLAYER ? attachedPlayer() : null;
            // most holograms of a big server have nobody close, they skip the copy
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

            if (viewersToRemove != null) viewersToRemove.forEach(this::removeViewer);
            if (this.interactionBox != null) this.interactionBox.followOwner();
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
        if (this.interactionBox != null) this.interactionBox.teleport(location);
    }

    private void spawn(Location location) {
        this.spawn(location, false);
    }

    /**
     * Attaches this hologram to a player.
     * @param player The player to attach the hologram to
     */
    public void attachToPlayer(Player player) {
        attach(player.getEntityId());
    }
    /**
     *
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
     * The player this hologram is attached to, null when it is attached to another entity, to none or the player left.
     */
    private @Nullable Player attachedPlayer() {
        Player player = this.attachedPlayer;
        return player != null && player.isOnline() ? player : null;
    }

    /**
     * Attaches this hologram to another entity, making it ride the target entity.
     * <b>Warning:</b> Keep in mind that the hologram's location is not automatically
     * updated when it is attached to another entity, so if the entity moves too far
     * away from the hologram's location, the hologram may be unloaded.
     * To work around this, you will need to teleport the hologram to the entity's
     * location when the entity is moved far away from the hologram's original location.
     *
     * @param entityId The entity id to attach the hologram to
     */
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
     * Detaches the hologram from its attached entity, if any.
     */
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
     *
     * @param array The input array to which the element may be added.
     * @param element The element to be added to the array.
     * @return A new array containing the original elements plus the new element if it was not already included.
     */
    public static int[] addElement(int[] array, int element) {
        for (int value : array) if (value == element) return array;

        int[] result = Arrays.copyOf(array, array.length + 1);
        result[array.length] = element;
        return result;
    }

    /**
     * Ignores render mode
     * @param player
     */
    public void show(Player player) {
        this.removeFromViewerBlacklist(player);
        this.addViewer(player);
        if (this.interactionBox != null) this.interactionBox.show(player);
    }

    /**
     * Ignores render mode
     * @param player
     */
    public void hide(Player player) {
        this.addToViewerBlacklist(player);
        this.removeViewer(player);
        if (this.interactionBox != null) this.interactionBox.hide(player);
    }

    public void addToViewerBlacklist(Player player) {
        this.blacklistedViewers.add(player);
    }

    public void removeFromViewerBlacklist(Player player) {
        this.blacklistedViewers.remove(player);
    }

    /**
     * Removes all occurrences of the specified element from the given array.
     *
     * @param array The input array from which the element will be removed.
     * @param element The element to be removed from the array.
     * @return A new array with all occurrences of the specified element removed.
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
     * Attaches entities to this hologram.
     *
     * @param entityIDs The passengers
     */
    public void addPassenger(int... entityIDs) {
        this.entity.addPassengers(entityIDs);
    }

    public Set<Integer> getPassengers() {
        return this.entity.getPassengers();
    }


    /**
     * Period in ticks between updates of the hologram's viewer list.
     * Lower values mean more frequent updates but higher server load.
     * Default is 20 ticks (1 second).
     */
    public T setUpdateTaskPeriod(long updateTaskPeriod) {
        this.updateTaskPeriod = updateTaskPeriod;
        if (task != null && !task.isCancelled()) {
            task.cancel();
            task = null;
            startRunnable();
        }
        return self();
    }

    public T setMaxPlayerRenderDistanceSquared(double maxPlayerRenderDistanceSquared) {
        this.maxPlayerRenderDistanceSquared = maxPlayerRenderDistanceSquared;
        viewersMayChange();
        return self();
    }

    public T setBillboard(Display.Billboard billboard) {
        this.billboard = billboard;
        return self();
    }

    @Deprecated(forRemoval = true)
    public int getInterpolationDurationRotation() {
        return this.teleportDuration;
    }

    @Deprecated(forRemoval = true)
    public T setInterpolationDurationRotation(int teleportDuration) {
        this.teleportDuration = teleportDuration;
        return self();
    }

    public T setTeleportDuration(int teleportDuration) {
        this.teleportDuration = teleportDuration;
        return self();
    }

    public T setInterpolationDurationTransformation(int interpolationDurationTransformation) {
        this.interpolationDurationTransformation = interpolationDurationTransformation;
        return self();
    }

    public T setViewRange(double viewRange) {
        this.viewRange = viewRange;
        return self();
    }

    /**
     * @return yaw and pitch
     */
    public Vector2f getRotation() {
        Quaternionf combined = new Quaternionf(
                leftRotation.getX(), leftRotation.getY(), leftRotation.getZ(), leftRotation.getW()
        ).mul(new Quaternionf(
                rightRotation.getX(), rightRotation.getY(), rightRotation.getZ(), rightRotation.getW()
        ));

        Vector3f eulerRadians = new Vector3f();
        combined.getEulerAnglesYXZ(eulerRadians);

        eulerRadians.x = (float) Math.toDegrees(eulerRadians.x);
        eulerRadians.y = (float) Math.toDegrees(eulerRadians.y);
        eulerRadians.z = (float) Math.toDegrees(eulerRadians.z);

        return new Vector2f(eulerRadians.y, eulerRadians.x);
    }

    public T setRotation(float yaw, float pitch) {
        float yawRadians = (float) Math.toRadians(yaw);
        float pitchRadians = (float) Math.toRadians(pitch);
        Quaternionf rotation = new Quaternionf()
                .rotateY(yawRadians)
                .rotateX(pitchRadians);

        this.leftRotation = new Quaternion4f(rotation.x, rotation.y, rotation.z, rotation.w);
        this.rightRotation = new Quaternion4f(0, 0, 0, 1);
        return self();
    }

    public T setLeftRotation(float x, float y, float z, float w) {
        this.leftRotation = new Quaternion4f(x, y, z, w);
        return self();
    }

    public T setRightRotation(float x, float y, float z, float w) {
        this.rightRotation = new Quaternion4f(x, y, z, w);
        return self();
    }

    public T setTranslation(float x, float y, float z) {
        this.translation = new Vector3f(x, y, z);
        return self();
    }

    public T setTranslation(Vector3F translation) {
        this.translation = new Vector3f(translation.x, translation.y, translation.z);
        return self();
    }

    @ApiStatus.Experimental
    public T onInteract(@NonNull InteractionBox.OnInteract onInteract) {
        this.onInteract = onInteract;
        this.interactive = true;
        this.interactionBox = new InteractionBox(this.id + "_interaction", this.onInteract)
                .setHeight(this.getHeight())
                .setWidth(this.getWidth())
                .setResponsive(true)
                .setViewCondition(this.viewCondition);
        this.interactionBox.owner = this;
        return self();
    }

    public T setViewCondition(@NonNull Predicate<Player> viewCondition) {
        this.viewCondition = viewCondition;
        if (this.interactionBox != null) this.interactionBox.setViewCondition(viewCondition);
        return self();
    }

    public T setViewPermission(@Nullable String permission) {
        return setViewCondition(permission == null ? player -> true : player -> player.hasPermission(permission));
    }

    public boolean hasViewer(UUID uuid) {
        return this.entity.hasViewer(uuid);
    }

    public T disableInteraction() {
        this.interactive = false;
        if(this.interactionBox != null) this.interactionBox.setResponsive(false);
        return self();
    }

    public T enableInteraction() {
        this.interactive = true;
        if(this.interactionBox != null) this.interactionBox.setResponsive(true);
        return self();
    }

    abstract int getHeight();

    abstract int getWidth();

    public T setTransformation(Transformation transformation) {
        this.translation = transformation.getTranslation();
        this.scale = transformation.getScale();
        Quaternionf rightRotation = transformation.getRightRotation();
        this.rightRotation = new Quaternion4f(rightRotation.x(), rightRotation.y(), rightRotation.z(), rightRotation.w());
        Quaternionf leftRotation = transformation.getLeftRotation();
        this.leftRotation = new Quaternion4f(leftRotation.x(), leftRotation.y(), leftRotation.z(), leftRotation.w());
        return self();
    }

    /**
     * Sets the RGB color for the item's glow effect. (The color can be wrong if server version is below 1.20.5)
     * Only applies when glowing is set to true.
     */
    public T setGlowColor(Color color) {
        int rgb = color.getRGB();
        this.glowColor = ((rgb & 0xFF0000) >> 16) |
                (rgb & 0x00FF00) |
                ((rgb & 0x0000FF) << 16);
        return self();
    }

    public T setGlowing(boolean glowing) {
        this.glowing = glowing;
        return self();
    }

    public T setTransformationMatrix(Matrix4f matrix4f) {
        Vector3f translation = new Vector3f();
        matrix4f.getTranslation(translation);
        this.translation = translation;
        Vector3f scale = new Vector3f();
        matrix4f.getScale(scale);
        this.scale = scale;
        this.rightRotation = new Quaternion4f(0,0,0,1);
        Quaternionf leftRotation = new Quaternionf();
        matrix4f.getNormalizedRotation(leftRotation);
        this.leftRotation = new Quaternion4f(leftRotation.x(), leftRotation.y(), leftRotation.z(), leftRotation.w());
        return self();
    }

    public T setBrightness(int brightness) {
        this.brightness = brightness;
        return self();
    }

    public T setBrightness(Display.Brightness brightness) {
        return self().setBrightness(brightness.getBlockLight(), brightness.getSkyLight());
    }

    public T setBrightness(int blockLight, int skyLight) {
        if (blockLight < 0 || blockLight > 15) {
            throw new IllegalArgumentException("blockLight must be between 0 and 15");
        }
        if (skyLight < 0 || skyLight > 15) {
            throw new IllegalArgumentException("skyLight must be between 0 and 15");
        }
        this.brightness = blockLight << 4 | skyLight << 20;
        return self();
    }

    public T addViewer(Player player) {
        if(this.entity.hasViewer(player.getUniqueId())) return self();
        this.entity.addViewer(player.getUniqueId());
        viewersMayChange();
        viewerAdded(player);
        if (attachedEntityId != null)
            sendPacket(new WrapperPlayServerSetPassengers(
                            attachedEntityId, addElement(PassengerManager.getPassengers(attachedEntityId), this.entityID)),
                    Collections.singletonList(player)
            );
        return self();
    }

    public T removeViewer(Player player) {
        removeViewer(player.getUniqueId());
        return self();
    }

    private void removeViewer(UUID viewer) {
        if (!this.entity.hasViewer(viewer)) return;
        this.entity.removeViewer(viewer);
        viewerRemoved(viewer);
    }

    // The events cost a look at an array while no plugin listens, which is all that thousands of viewer changes a
    // second may cost.
    private void viewerAdded(Player player) {
        if (HologramShowEvent.getHandlerList().getRegisteredListeners().length == 0) return;
        // The viewer checks run on Folia's global thread, which must not touch a player. A listener gets the event
        // on the player's own thread, as it expects of an event about a player.
        BukkitTasks.runForEntity(player,
                () -> Bukkit.getPluginManager().callEvent(new HologramShowEvent(this, player)),
                () -> {});
    }

    private void viewerRemoved(UUID viewer) {
        if (HologramHideEvent.getHandlerList().getRegisteredListeners().length == 0) return;
        Player player = Bukkit.getPlayer(viewer);
        Runnable withoutPlayer = () -> Bukkit.getPluginManager().callEvent(new HologramHideEvent(this, viewer, null));
        if (player == null) {
            withoutPlayer.run();
            return;
        }
        BukkitTasks.runForEntity(player,
                () -> Bukkit.getPluginManager().callEvent(new HologramHideEvent(this, viewer, player)),
                withoutPlayer);
    }

    /**
     * Whether the viewer checks are paused because nobody sees the hologram and no player is close enough to. They
     * start again by themselves.
     */
    public boolean isSleeping() {
        return this.task instanceof SleepableTask sleepable && sleepable.isAsleep();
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

    public T addAllViewers(List<Player> viewerList) {
        viewerList.forEach(this::addViewer);
        return self();
    }

    public T removeAllViewers() {
        this.entity.getViewers().forEach(this::removeViewer);
        return self();
    }

    public T setScale(float x, float y, float z) {
        this.scale = new Vector3f(x, y, z);
        return self();
    }

    public T setScale(Vector3F scale) {
        this.scale = new Vector3f(scale.x, scale.y, scale.z);
        return self();
    }

    /**
     * Sets the visibility state of the hologram.
     *
     * @param isInvisible A boolean indicating whether the hologram's blue line when using F3+B is invisible (true) or visible (false).
     * @return The current instance of the hologram for method chaining.
     */
    public T setIsInvisible(boolean isInvisible) {
        this.isInvisible = isInvisible;
        return self();
    }

    protected abstract T copy();
    protected abstract T copy(String id);
}
