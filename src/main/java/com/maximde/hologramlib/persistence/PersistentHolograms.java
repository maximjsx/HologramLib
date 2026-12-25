package com.maximde.hologramlib.persistence;

import com.maximde.hologramlib.hologram.BlockHologram;
import com.maximde.hologramlib.hologram.Hologram;
import com.maximde.hologramlib.hologram.HologramManager;
import com.maximde.hologramlib.hologram.ItemHologram;
import com.maximde.hologramlib.hologram.MapHologram;
import com.maximde.hologramlib.hologram.TextHologram;
import com.maximde.hologramlib.hologram.custom.ImageHologram;
import com.maximde.hologramlib.utils.BukkitTasks;
import lombok.RequiredArgsConstructor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

@RequiredArgsConstructor
public final class PersistentHolograms implements Listener {

    private final HologramManager manager;
    private final HologramStore store;
    private final Logger logger;
    private final ImageStore images;
    private final Map<String, HologramData> saved = new ConcurrentSkipListMap<>();
    private final Map<String, Hologram<?>> spawned = new ConcurrentHashMap<>();
    // pictures are made of many holograms, so they are kept apart
    private final Map<String, ImageHologram> spawnedImages = new ConcurrentHashMap<>();

    /**
     * Where the pictures of saved holograms are read from.
     */
    public ImageStore images() {
        return images;
    }

    // Until the file was read, saved does not hold what is in it and writing would wipe the holograms it has.
    private volatile boolean loaded;
    private volatile boolean loadFailed;
    private boolean unsaved;

    public void load() {
        store.load()
                .thenAccept(fromFile -> BukkitTasks.runTask(() -> {
                    try {
                        show(fromFile);
                    } catch (RuntimeException error) {
                        loadFailed(error);
                    }
                }))
                .exceptionally(error -> {
                    loadFailed(error);
                    return null;
                });
    }

    private void loadFailed(Throwable error) {
        loadFailed = true;
        logger.log(Level.SEVERE, "Could not load the saved holograms. Nothing is written to holograms.yml "
                + "until the next start, so the file stays as it is. Changes made until then are lost.", error);
    }

    public Collection<HologramData> all() {
        return Collections.unmodifiableCollection(saved.values());
    }

    public Optional<HologramData> get(String id) {
        return Optional.ofNullable(saved.get(id));
    }

    public boolean exists(String id) {
        return saved.containsKey(id);
    }

    /**
     * Empty while its world isn't loaded.
     */
    public Optional<Hologram<?>> getSpawned(String id) {
        return Optional.ofNullable(spawned.get(id));
    }

    /**
     * Saves the hologram and respawns it. Returns false if the item or block doesn't exist nothing is saved then.
     */
    public synchronized boolean put(HologramData data) {
        if (!HologramContent.isValid(data)) return false;
        replace(data);
        save();
        return true;
    }

    /**
     * Like {@link #put} with a single save. returns how many were saved.
     */
    public synchronized int putAll(Collection<HologramData> holograms) {
        List<HologramData> valid = holograms.stream().filter(HologramContent::isValid).toList();
        valid.forEach(this::replace);
        save();
        return valid.size();
    }

    public synchronized boolean delete(String id) {
        if (saved.remove(id) == null) return false;
        despawn(id);
        save();
        return true;
    }

    public synchronized void shutdown() {
        save();
        store.close();
        images.close();
        List.copyOf(spawned.keySet()).forEach(this::despawn);
        List.copyOf(spawnedImages.keySet()).forEach(this::despawn);
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        savedIn(event.getWorld())
                .filter(data -> !spawned.containsKey(data.id()) && !spawnedImages.containsKey(data.id()))
                .forEach(this::spawn);
    }

    @EventHandler
    public void onWorldUnload(WorldUnloadEvent event) {
        savedIn(event.getWorld()).forEach(data -> despawn(data.id()));
    }

    private Stream<HologramData> savedIn(World world) {
        return saved.values().stream().filter(data -> data.world().equals(world.getName()));
    }

    private synchronized void show(List<HologramData> fromFile) {
        // a hologram that was put while the file was read is newer than the one in the file
        List<HologramData> fresh = fromFile.stream().filter(data -> saved.putIfAbsent(data.id(), data) == null).toList();
        fresh.forEach(this::spawn);
        loaded = true;
        if (unsaved) save();
        logger.info("Loaded " + fresh.size() + " saved holograms");
    }

    private void save() {
        if (loadFailed) {
            logger.warning("Not saving the holograms, holograms.yml could not be loaded on this start");
            return;
        }
        if (!loaded) {
            unsaved = true;
            return;
        }
        unsaved = false;
        store.save(saved.values());
    }

    private void spawn(HologramData data) {
        World world = Bukkit.getWorld(data.world());
        if (world == null) return;
        if (manager.getHologram(data.id()).isPresent()) {
            logger.warning("The saved hologram " + data.id() + " was not spawned, a plugin already uses that id");
            return;
        }
        Location location = new Location(world, data.x(), data.y(), data.z(), data.yaw(), 0);
        if (data.type() == HologramData.Type.IMAGE) {
            spawnImage(data, location);
            return;
        }
        spawnAt(data, location).ifPresentOrElse(hologram -> spawned.put(data.id(), hologram), () ->
                logger.warning("The saved hologram " + data.id() + " shows no known item or block: " + data.content()));
    }

    private void replace(HologramData data) {
        despawn(data.id());
        saved.put(data.id(), data);
        spawn(data);
    }

    private void despawn(String id) {
        Hologram<?> hologram = spawned.remove(id);
        if (hologram != null) manager.remove(hologram);
        ImageHologram picture = spawnedImages.remove(id);
        if (picture != null) picture.remove(manager);
    }

    // Reading the file or the link and turning the picture into text or maps takes long, so another thread does it
    // and the picture shows up a moment after everything else.
    private void spawnImage(HologramData data, Location location) {
        ImageContent content = ImageContent.parse(data.content()).orElse(null);
        if (content == null) {
            logger.warning("The saved picture " + data.id() + " is not shown, its content is not <mode>:<pixels>:<source>: " + data.content());
            return;
        }
        images.submit(() -> {
            ImageHologram picture;
            try {
                // as many pixels as the picture can show at most, an animation keeps all its frames in memory
                int maxSide = content.mode() == ImageHologram.Mode.MAP
                        ? Math.max(1, Math.round(data.scale().x())) * MapHologram.MAP_SIZE
                        : content.pixels();
                picture = new ImageHologram(data.id())
                        .setFrames(images.loadFrames(content.source(), false, maxSide))
                        .setMode(content.mode())
                        .setWidth(data.scale().x())
                        .setResolution(content.pixels())
                        .setBillboard(data.billboard())
                        .configure(part -> part.setViewPermission(data.viewPermission()))
                        .prepare()
                        // a saved picture never changes, a change of its data makes a new one
                        .discardSource();
            } catch (Throwable failed) {
                // also an Error like running out of memory, a picture is never worth more than a warning
                logger.warning("The saved picture " + data.id() + " is not shown, " + ImageStore.reason(failed)
                        + ". It is tried again on the next start.");
                return;
            }
            try {
                BukkitTasks.runTask(() -> showImage(data, picture, location), location);
            } catch (RuntimeException ignored) { }
        });
    }

    private synchronized void showImage(HologramData data, ImageHologram picture, Location location) {
        // deleted or changed while it was loaded, or its world is gone
        if (saved.get(data.id()) != data || Bukkit.getWorld(data.world()) == null) return;
        ImageHologram old = spawnedImages.put(data.id(), picture);
        if (old != null) old.remove(manager);
        try {
            picture.spawn(manager, location);
        } catch (RuntimeException failed) {
            spawnedImages.remove(data.id(), picture);
            logger.log(Level.WARNING, "The saved picture " + data.id() + " could not be spawned", failed);
        }
    }

    private Optional<Hologram<?>> spawnAt(HologramData data, Location location) {
        return switch (data.type()) {
            case TEXT -> Optional.of(spawnConfigured(textHologram(data), data, location));
            case ITEM -> HologramContent.item(data.content())
                    .map(item -> spawnConfigured(new ItemHologram(data.id()).setItem(item), data, location));
            case BLOCK -> HologramContent.block(data.content())
                    .map(block -> spawnConfigured(new BlockHologram(data.id()).setBlock(block), data, location));
            case IMAGE -> Optional.empty();
        };
    }

    private <H extends Hologram<H>> H spawnConfigured(H hologram, HologramData data, Location location) {
        hologram.setScale(data.scale().x(), data.scale().y(), data.scale().z())
                .setBillboard(data.billboard())
                .setViewPermission(data.viewPermission());
        if (!data.actions().isEmpty()) hologram.onInteract(player -> ClickAction.runAll(data.actions(), player));
        Bukkit.getPluginManager().callEvent(new PersistentHologramSpawnEvent(data, hologram));
        return manager.spawn(hologram, location, false);
    }

    private static TextHologram textHologram(HologramData data) {
        return new TextHologram(data.id())
                .setMiniMessageText(data.content())
                .setPlaceholderApiEnabled(data.placeholders())
                .setMiniPlaceholdersEnabled(data.placeholders())
                .setShadow(data.shadow())
                .setBackgroundColor(data.backgroundColor() == null ? 0 : data.backgroundColor());
    }
}
