package com.maximde.hologramlib.hologram;

import com.maximde.hologramlib.hologram.custom.LeaderboardHologram;
import com.maximde.hologramlib.hologram.custom.PagedLeaderboard;
import com.maximde.hologramlib.hologram.custom.TextLeaderboard;
import com.maximde.hologramlib.hologram.custom.SwitchableLeaderboard;
import com.maximde.hologramlib.listener.PerPlayerTextListener;
import com.maximde.hologramlib.utils.BukkitTasks;
import com.maximde.hologramlib.utils.MiniMessage;
import com.maximde.hologramlib.utils.TaskHandle;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.ApiStatus;
import org.jspecify.annotations.Nullable;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.logging.Level;

@SuppressWarnings({"unused", "UnusedReturnValue"})
@RequiredArgsConstructor
public class HologramManager {

    private final Map<TextHologram, TaskHandle> hologramAnimations = new ConcurrentHashMap<>();
    private final Map<Hologram<?>, RunningMotion> hologramMotions = new ConcurrentHashMap<>();
    private final Map<String, Hologram<?>> hologramsMap = new ConcurrentHashMap<>();
    private final Map<Integer, Hologram<?>> entityIdToHologramMap = new ConcurrentHashMap<>();
    private final Map<String, InteractionBox> interactionBoxesById = new ConcurrentHashMap<>();
    private final Map<Integer, InteractionBox> interactionBoxesByEntityId = new ConcurrentHashMap<>();

    // kept by the text holograms themselves, see TextHologram#countPerPlayerText
    final AtomicInteger perPlayerTexts = new AtomicInteger();



    /**
     * What the manager holds right now.
     *
     * @param sleeping         holograms whose viewer checks are paused, see {@link Hologram#isSleeping()}
     * @param watched          holograms with at least one viewer
     * @param viewers          viewers of all holograms together, a player counts once for every hologram they see
     * @param perPlayerTexts   text holograms that can show viewers different texts
     */
    public record Stats(int holograms, int text, int item, int block, int sleeping, int watched, int viewers,
                        int perPlayerTexts, int interactionBoxes, int sleepingInteractionBoxes, int textAnimations,
                        int motions) {}

    /**
     * Counts every hologram once. Safe off the main thread, which is where to call it with many holograms.
     */
    public Stats stats() {
        int holograms = 0, text = 0, item = 0, block = 0, sleeping = 0, watched = 0, viewers = 0;
        for (Hologram<?> hologram : hologramsMap.values()) {
            holograms++;
            if (hologram instanceof TextHologram) text++;
            else if (hologram instanceof ItemHologram) item++;
            else if (hologram instanceof BlockHologram) block++;
            if (hologram.isSleeping()) sleeping++;
            int seenBy = hologram.getViewerUUIDs().size();
            if (seenBy > 0) watched++;
            viewers += seenBy;
        }
        int sleepingBoxes = 0;
        for (InteractionBox box : interactionBoxesById.values()) {
            if (box.isSleeping()) sleepingBoxes++;
        }
        return new Stats(holograms, text, item, block, sleeping, watched, viewers, Math.max(0, perPlayerTexts.get()),
                interactionBoxesById.size(), sleepingBoxes, hologramAnimations.size(), hologramMotions.size());
    }

    public interface Events {
        void onJoin(Player player);
        void onQuit(Player player);
    }

    @Getter
    private final List<Events> eventHandlers = new ArrayList<>();

    public void registerEventHandler(Events eventHandler) {
        eventHandlers.add(eventHandler);
    }

    public void removeEventHandler(Events eventHandler) {
        eventHandlers.remove(eventHandler);
    }

    public boolean interactionBoxExists(String id) {
        return interactionBoxesById.containsKey(id);
    }

    public boolean interactionBoxExists(int entityId) {
        return interactionBoxesByEntityId.containsKey(entityId);
    }

    public Optional<InteractionBox> getInteractionBox(String id) {
        return Optional.ofNullable(interactionBoxesById.get(id));
    }

    public Optional<InteractionBox> getInteractionBoxByEntityId(int entityId) {
        return Optional.ofNullable(interactionBoxesByEntityId.get(entityId));
    }

    /**
     * The hologram whose {@link Hologram#onInteract} created {@code interactionBox}, empty for a box spawned on its own.
     */
    public Optional<Hologram<?>> getHologramOf(InteractionBox interactionBox) {
        if (interactionBox == null) return Optional.empty();
        Hologram<?> owner = interactionBox.owner;
        if (owner == null || owner.getInteractionBox() != interactionBox) return Optional.empty();
        return hologramsMap.get(owner.getId()) == owner ? Optional.of(owner) : Optional.empty();
    }

    public List<InteractionBox> getInteractionBoxes() {
        return new ArrayList<>(interactionBoxesById.values());
    }

    public List<String> getInteractionBoxIds() {
        return new ArrayList<>(interactionBoxesById.keySet());
    }

    public InteractionBox spawn(InteractionBox interactionBox, Location location) {
        return spawn(interactionBox, location, true);
    }

    public InteractionBox spawn(InteractionBox interactionBox, Location location,
                                 boolean ignorePitchYaw) {
        if(interactionBox == null) return interactionBox;
        register(interactionBox);

        BukkitTasks.runTask(() -> {
            try {
                interactionBox.getInternalAccess().spawn(location, ignorePitchYaw).updateAfterSpawn();

            } catch (Exception e) {
                Bukkit.getLogger().log(Level.WARNING, "Error spawning interaction box: " + interactionBox.getId(), e);
            }
        });

        return interactionBox;
    }

    public boolean register(InteractionBox interactionBox) {
        if (interactionBox == null) return false;

        String id = interactionBox.getId();
        int entityId = interactionBox.getEntityID();

        if (interactionBoxesById.containsKey(id)) {
            Bukkit.getLogger().severe("InteractionBox ID conflict: " + id);
            return false;
        }

        interactionBoxesById.put(id, interactionBox);
        interactionBoxesByEntityId.put(entityId, interactionBox);
        return true;
    }

    public boolean removeInteractionBox(InteractionBox interactionBox) {
        return interactionBox != null && removeInteractionBox(interactionBox.getId());
    }

    public boolean removeInteractionBox(String id) {
        InteractionBox interactionBox = interactionBoxesById.remove(id);
        if (interactionBox == null) return false;

        int entityId = interactionBox.getEntityID();
        interactionBoxesByEntityId.remove(entityId);

        interactionBox.getInternalAccess().kill();


        return true;
    }

    public void removeAllInteractionBoxes() {
        interactionBoxesById.values().forEach(box -> {
            box.getInternalAccess().kill();
        });

        interactionBoxesById.clear();
        interactionBoxesByEntityId.clear();
    }

    /**
     * Spawns a PagedLeaderboard at the specified location with persistence option
     */
    public PagedLeaderboard spawn(PagedLeaderboard pagedLeaderboard, Location location) {

        registerEventHandler(pagedLeaderboard);

        for (LeaderboardHologram page : pagedLeaderboard.getPages()) {
            page.setFixedRotation();
            spawn(page, location);
        }

        if (pagedLeaderboard.isShowArrows()) {
            if (!pagedLeaderboard.isSingleDirectionCycling()) {
                spawn(pagedLeaderboard.getLeftArrow(), location);
                spawn(pagedLeaderboard.getLeftInteraction(), location);
            }
            spawn(pagedLeaderboard.getRightArrow(), location);
            spawn(pagedLeaderboard.getRightInteraction(), location);
        }

        BukkitTasks.runTask(() -> {
            try {
                pagedLeaderboard.init(location);
            } catch (Exception e) {
                removeEventHandler(pagedLeaderboard);
                Bukkit.getLogger().log(Level.WARNING, "Error spawning PagedLeaderboard with id: " + pagedLeaderboard.getBaseId(), e);
            }
        });

        return pagedLeaderboard;
    }


    /**
     * Removes a PagedLeaderboard and all its components with persistence option
     */
    public boolean remove(PagedLeaderboard pagedLeaderboard) {
        if (pagedLeaderboard == null || !pagedLeaderboard.isSpawned()) {
            return false;
        }

        removeEventHandler(pagedLeaderboard);

        boolean success = true;

        for (LeaderboardHologram page : pagedLeaderboard.getPages()) {
            success &= remove(page);
        }

        if (pagedLeaderboard.isShowArrows()) {
            if (!pagedLeaderboard.isSingleDirectionCycling()) {
                success &= remove(pagedLeaderboard.getLeftArrow());
                success &= removeInteractionBox(pagedLeaderboard.getLeftInteraction());
            }
            success &= remove(pagedLeaderboard.getRightArrow());
            success &= removeInteractionBox(pagedLeaderboard.getRightInteraction());
        }

        return success;
    }


    @Deprecated
    public Map<String, Hologram<?>> getHologramsMap() {
        return this.hologramsMap;
    }

    @Deprecated
    public Map<TextHologram, TaskHandle> getHologramAnimations() {
        return this.hologramAnimations;
    }

    public boolean hologramExists(String id) {
        return hologramsMap.containsKey(id);
    }

    public boolean hologramExists(Hologram<?> hologram) {
        return hologramsMap.containsValue(hologram);
    }

    /**
     * Parses the texts of all text holograms again, for when ItemsAdder has loaded its font images.
     */
    @ApiStatus.Internal
    public void fontImagesChanged() {
        PerPlayerTextListener.clearParsedTexts();
        for (Hologram<?> hologram : hologramsMap.values()) {
            if (hologram instanceof TextHologram text) text.fontImagesChanged();
        }
    }

    public List<Hologram<?>> getHolograms() {
        return new ArrayList<>(hologramsMap.values());
    }

    public List<String> getHologramIds() {
        return new ArrayList<>(hologramsMap.keySet());
    }

    public Optional<Hologram<?>> getHologram(String id) {
        return Optional.ofNullable(hologramsMap.get(id));
    }

    public Optional<Hologram<?>> getHologramByEntityId(int entityId) {
        return Optional.ofNullable(entityIdToHologramMap.get(entityId));
    }

    /**
     * {@link #getHologramByEntityId} without the Optional, for the packet listeners that ask for every entity.
     */
    @ApiStatus.Internal
    public @Nullable Hologram<?> findHologramByEntityId(int entityId) {
        return entityIdToHologramMap.get(entityId);
    }

    /**
     * Whether any registered text hologram can show viewers different texts.
     */
    @ApiStatus.Internal
    public boolean hasPerPlayerTexts() {
        return perPlayerTexts.get() > 0;
    }

    public void spawn(LeaderboardHologram leaderboardHologram, Location location) {
        spawn(leaderboardHologram, location, true);
    }

    public void spawn(LeaderboardHologram leaderboardHologram, Location location, boolean ignorePitchYaw) {
        leaderboardHologram.spawn(location, ignorePitchYaw);
        for (TextHologram textHologram : leaderboardHologram.getAllTextHolograms()) {
            register(textHologram);
        }
        if (leaderboardHologram.getFirstPlaceHead() != null) {
            register(leaderboardHologram.getFirstPlaceHead());
        }
    }

    public <H extends Hologram<H>> H spawn(H hologram, Location location) {
        return spawn(hologram, location, true);
    }

    public <H extends Hologram<H>> H spawn(H hologram, Location location,  boolean ignorePitchYaw) {
        this.register(hologram);
        BukkitTasks.runTask(() -> {
            // Removed again before this tick, spawning now would leave an entity nothing can remove.
            if (hologramsMap.get(hologram.getId()) != hologram) return;
            try {
                hologram.getInternalAccess().spawn(location, ignorePitchYaw).updateAfterSpawn();
                spawn(hologram.getInteractionBox(), location, ignorePitchYaw);
            } catch (Exception e) {
                Bukkit.getLogger().log(Level.WARNING, "An error occurred while trying to spawn hologram with id: " + hologram.id, e);
            }

        });
        return hologram;
    }

    /**
     * Spawns the board facing the yaw of {@code location}, which is the bottom middle of its text.
     */
    public TextLeaderboard spawn(TextLeaderboard leaderboard, Location location) {
        return leaderboard.spawn(this, location);
    }

    public boolean remove(TextLeaderboard leaderboard) {
        return leaderboard.remove(this);
    }

    /**
     * Plays {@code transition} out over {@code ticks}, runs {@code change} while the hologram cannot be seen and plays
     * it back in. A motion the hologram was playing stops.
     *
     * @param width  the hologram's width in blocks, how far it slides
     * @param height the hologram's height in blocks, it turns and folds around its middle
     */
    public void transition(Hologram<?> hologram, Transition transition, int ticks, float width, float height,
                           Runnable change) {
        if (transition == Transition.NONE || ticks <= 0) {
            change.run();
            return;
        }
        applyMotion(hologram, transition.out(ticks, width, height));
        // out motion ends on its own, so in starts without snapping back
        BukkitTasks.runTaskLater(() -> {
            if (hologramsMap.get(hologram.getId()) != hologram) return;
            change.run();
            applyMotion(hologram, transition.in(ticks, width, height));
        }, ticks + 2L);
    }

    public void attach(Hologram<?> hologram, int entityID) {
        hologram.attach(entityID);
    }

    public <H extends Hologram<H>> boolean register(H hologram) {
        if (hologram == null) {
            return false;
        }
        if (hologramsMap.containsKey(hologram.getId())) {
            Bukkit.getLogger().severe("Error: Hologram with ID " + hologram.getId() + " is already registered.");
            return false;
        }
        // counted before the listener can find it
        if (hologram instanceof TextHologram textHologram) textHologram.registeredIn(this);
        hologramsMap.put(hologram.getId(), hologram);
        entityIdToHologramMap.put(hologram.getEntityID(), hologram);
        return true;
    }

    public boolean remove(Hologram<?> hologram) {
        return hologram != null && remove(hologram.getId());
    }

    public boolean remove(String id) {
        Hologram<?> hologram = hologramsMap.remove(id);
        if (hologram != null) {
            entityIdToHologramMap.remove(hologram.getEntityID());
            if (hologram instanceof TextHologram textHologram) {
                textHologram.registeredIn(null);
                cancelAnimation(textHologram);
            }
            stopMotion(hologram);
            hologram.getInternalAccess().kill();
            removeInteractionBox(hologram.getInteractionBox());

            return true;
        }
        return false;
    }

    public void removeAll() {
        hologramsMap.values().forEach(hologram -> {
            if (hologram instanceof TextHologram textHologram) cancelAnimation(textHologram);
            stopMotion(hologram);
            hologram.getInternalAccess().kill();
        });

        // only what is taken out stops counting, one registered meanwhile stays
        hologramsMap.values().removeIf(hologram -> {
            entityIdToHologramMap.remove(hologram.getEntityID(), hologram);
            if (hologram instanceof TextHologram textHologram) textHologram.registeredIn(null);
            return true;
        });
    }

    public boolean remove(LeaderboardHologram leaderboardHologram) {
        leaderboardHologram.forget();
        boolean success = true;

        for (TextHologram textHologram : leaderboardHologram.getAllTextHolograms()) {
            success &= remove(textHologram);
        }

        if (leaderboardHologram.getFirstPlaceHead() != null) {
            success &= remove(leaderboardHologram.getFirstPlaceHead());
        }

        return success;
    }


    /**
     * Plays a motion on any hologram, replacing the motion it played before. Text animations keep running.
     */
    public void applyMotion(Hologram<?> hologram, MotionAnimation motion) {
        cancelMotion(hologram);
        RunningMotion running = new RunningMotion(new MotionAnimation.Playback(hologram, motion), new AtomicBoolean());
        hologramMotions.put(hologram, running);
        BukkitTasks.runTaskLaterAsyncShared(() -> stepMotion(hologram, running), 1L);
    }

    // One task per keyframe instead of one per tick, the client does everything in between. A keyframe is only a
    // packet, so it does not need the server thread.
    private void stepMotion(Hologram<?> hologram, RunningMotion running) {
        int ticksToNext;
        synchronized (running) {
            if (running.stopped().get()) return;
            ticksToNext = running.playback().next();
        }
        if (ticksToNext < 0) {
            hologramMotions.remove(hologram, running);
            return;
        }
        BukkitTasks.runTaskLaterAsyncShared(() -> stepMotion(hologram, running), ticksToNext);
    }

    /**
     * Stops the hologram's motion and puts it back the way it was before the motion started.
     */
    public void cancelMotion(Hologram<?> hologram) {
        Optional.ofNullable(stopMotion(hologram)).ifPresent(running -> running.playback().restore());
    }

    public boolean hasMotion(Hologram<?> hologram) {
        return hologramMotions.containsKey(hologram);
    }

    private RunningMotion stopMotion(Hologram<?> hologram) {
        RunningMotion running = hologramMotions.remove(hologram);
        if (running != null) {
            synchronized (running) {
                running.stopped().set(true);
            }
        }
        return running;
    }

    private record RunningMotion(MotionAnimation.Playback playback, AtomicBoolean stopped) {}

    public void applyAnimation(TextHologram hologram, TextAnimation textAnimation) {
        cancelAnimation(hologram);
        hologramAnimations.put(hologram, animateHologram(hologram, textAnimation));
    }

    public void cancelAnimation(TextHologram hologram) {
        Optional.ofNullable(hologramAnimations.remove(hologram)).ifPresent(TaskHandle::cancel);
    }

    private TaskHandle animateHologram(TextHologram hologram, TextAnimation textAnimation) {
        AtomicInteger frame = new AtomicInteger();
        // an animation plays the same frames over and over, so each one is parsed only the first time it comes up
        Map<String, Component> parsed = new HashMap<>();
        return BukkitTasks.runTaskTimerAsyncShared(() -> {
            List<String> frames = textAnimation.getTextFrames();
            if (frames.isEmpty()) return;
            // frames were replaced while playing, the old ones must not pile up
            if (parsed.size() > frames.size()) parsed.clear();
            String text = frames.get(Math.floorMod(frame.getAndIncrement(), frames.size()));
            hologram.setParsedText(text, parsed.computeIfAbsent(text,
                    raw -> MiniMessage.get(hologram.replaceFontImages(raw))));
            hologram.updateText();
        }, Math.max(1, textAnimation.getDelay()), Math.max(1, textAnimation.getSpeed()));
    }

    public void ifHologramExists(String id, Consumer<Hologram<?>> action) {
        Optional.ofNullable(hologramsMap.get(id)).ifPresent(action);
    }

    public boolean updateHologramIfExists(String id, Consumer<Hologram<?>> updateAction) {
        Hologram<?> hologram = hologramsMap.get(id);
        if (hologram != null) {
            updateAction.accept(hologram);
            return true;
        }
        return false;
    }

    public <H extends Hologram<H>> Hologram<H> copyHologram(H source, String id) {
        return this.spawn(source.copy(id), source.getLocation());
    }

    /**
     * @deprecated {@code persistent} does nothing, the copy only keeps the pitch and yaw of the source location. Use
     * {@link #copyHologram(Hologram, String)}, or {@link com.maximde.hologramlib.persistence.PersistentHolograms}
     * for a copy that is saved.
     */
    @Deprecated
    public <H extends Hologram<H>> Hologram<H> copyHologram(H source, String id, boolean persistent) {
        return this.spawn(source.copy(id), source.getLocation(), false);
    }

    public <H extends Hologram<H>> Hologram<H> copyHologram(H source) {
        return this.spawn(source.copy(), source.getLocation());
    }

    /**
     * @deprecated {@code persistent} does nothing, see {@link #copyHologram(Hologram, String, boolean)}.
     */
    @Deprecated
    public <H extends Hologram<H>> Hologram<H> copyHologram(H source, boolean persistent) {
        return this.spawn(source.copy(), source.getLocation(), false);
    }

    /**
     * @deprecated The manager is this one, use {@link #spawn(SwitchableLeaderboard, Location)}.
     */
    @Deprecated
    public SwitchableLeaderboard spawn(HologramManager manager, SwitchableLeaderboard switchableLeaderboard, Location location) {
        return manager.spawn(switchableLeaderboard, location);
    }

    /**
     * Spawns a SwitchableLeaderboard at the specified location
     *
     * @param switchableLeaderboard The switchable leaderboard to spawn
     * @param location The location to spawn at
     * @return The spawned SwitchableLeaderboard
     */
    public SwitchableLeaderboard spawn(SwitchableLeaderboard switchableLeaderboard, Location location) {

        registerEventHandler(switchableLeaderboard);

        for (SwitchableLeaderboard.StatMode statMode : switchableLeaderboard.getStatModes().values()) {
            for (LeaderboardHologram page : statMode.getPages()) {
                page.setFixedRotation();
                spawn(page, location);
            }
        }

        spawn(switchableLeaderboard.getLeftArrow(), location);
        spawn(switchableLeaderboard.getRightArrow(), location);
        spawn(switchableLeaderboard.getLeftInteraction(), location);
        spawn(switchableLeaderboard.getRightInteraction(), location);

        for (SwitchableLeaderboard.StateButton button : switchableLeaderboard.getStateButtons()) {
            button.getStateHolograms().forEach(stateHologram -> spawn(stateHologram, location));
            spawn(button.getInteraction(), location);
        }

        BukkitTasks.runTask(() -> {
            try {
                switchableLeaderboard.init(location);
            } catch (Exception e) {
                removeEventHandler(switchableLeaderboard);
                Bukkit.getLogger().log(Level.WARNING, "Error spawning SwitchableLeaderboard with id: " + switchableLeaderboard.getBaseId(), e);
            }
        });

        return switchableLeaderboard;
    }

    /**
     * @deprecated The manager is this one, use {@link #remove(SwitchableLeaderboard)}.
     */
    @Deprecated
    public boolean remove(HologramManager manager, SwitchableLeaderboard switchableLeaderboard) {
        return manager.remove(switchableLeaderboard);
    }

    /**
     * Removes a SwitchableLeaderboard and all its components
     *
     * @param switchableLeaderboard The switchable leaderboard to remove
     * @return true if successfully removed, false otherwise
     */
    public boolean remove(SwitchableLeaderboard switchableLeaderboard) {
        if (switchableLeaderboard == null || !switchableLeaderboard.isSpawned()) {
            return false;
        }

        removeEventHandler(switchableLeaderboard);

        boolean success = true;

        for (SwitchableLeaderboard.StatMode statMode : switchableLeaderboard.getStatModes().values()) {
            for (LeaderboardHologram page : statMode.getPages()) {
                success &= remove(page);
            }
        }

        success &= remove(switchableLeaderboard.getLeftArrow());
        success &= remove(switchableLeaderboard.getRightArrow());
        success &= removeInteractionBox(switchableLeaderboard.getLeftInteraction());
        success &= removeInteractionBox(switchableLeaderboard.getRightInteraction());


        for (SwitchableLeaderboard.StateButton button : switchableLeaderboard.getStateButtons()) {
            for (TextHologram stateHologram : button.getStateHolograms()) {
                success &= remove(stateHologram);
            }
            success &= removeInteractionBox(button.getInteraction());
        }

        return success;
    }

}
