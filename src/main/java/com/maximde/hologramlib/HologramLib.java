package com.maximde.hologramlib;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.PacketEventsAPI;
import com.github.retrooper.packetevents.event.PacketListenerCommon;
import com.github.retrooper.packetevents.event.PacketListenerPriority;
import com.github.retrooper.packetevents.manager.player.PlayerManager;
import com.maximde.hologramlib.bstats.Metrics;
import com.maximde.hologramlib.hologram.HologramManager;
import com.maximde.hologramlib.hologram.PassengerManager;
import com.maximde.hologramlib.hook.BedrockPlayerHeadFilter;
import com.maximde.hologramlib.hook.HeadDatabaseHook;
import com.maximde.hologramlib.hook.MiniPlaceholdersHook;
import com.maximde.hologramlib.hook.PlaceholderAPIHook;
import com.maximde.hologramlib.listener.InteractionPacketListener;
import com.maximde.hologramlib.listener.PerPlayerTextListener;
import com.maximde.hologramlib.listener.PlayerJoinListener;
import com.maximde.hologramlib.listener.PlayerQuitListener;
import com.maximde.hologramlib.listener.PlayerSyncListener;
import com.maximde.hologramlib.persistence.HologramStore;
import com.maximde.hologramlib.persistence.ImageStore;
import com.maximde.hologramlib.persistence.PersistentHolograms;
import com.maximde.hologramlib.utils.BukkitTasks;
import com.maximde.hologramlib.utils.ItemsAdderHolder;
import com.maximde.hologramlib.utils.ReplaceText;
import com.tcoded.folialib.FoliaLib;
import io.github.retrooper.packetevents.factory.spigot.SpigotPacketEventsBuilder;
import lombok.Getter;
import me.tofaa.entitylib.APIConfig;
import me.tofaa.entitylib.EntityLib;
import com.maximde.hologramlib.utils.HologramEntityLibPlatform;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.logging.Level;


public abstract class HologramLib {

    @Getter
    private static ReplaceText replaceText;

    @Getter
    private static PlayerManager playerManager;

    private static HologramManager hologramManager;

    private static PersistentHolograms persistentHolograms;

    private static JavaPlugin plugin;

    private static boolean initialized = false;
    private static boolean loading = false;

    // false when the packetevents plugin's API is used, which is not HologramLib's to start or stop
    private static boolean ownsPacketEvents = false;
    private static final List<PacketListenerCommon> packetListeners = new ArrayList<>();
    private static PassengerManager passengerManager;
    private static BedrockPlayerHeadFilter bedrockPlayerHeadFilter;


    public static Optional<HologramManager> getManager() {
        init();
        return Optional.ofNullable(hologramManager)
                .or(() -> {
                    Bukkit.getLogger().log(Level.WARNING,
                            "HologramLib#getManager() couldn't provide a valid instance! " +
                                    "The plugin was not fully initialized yet.");
                    return Optional.empty();
                });
    }

    /**
     * Saves the holograms put into {@link PersistentHolograms} to holograms.yml in your plugins folder and
     * spawns them again on every start. Only call it in onEnable() when you shade HologramLib, the HologramLib plugin
     * already does it for plugins that depend on it.
     */
    public static Optional<PersistentHolograms> enablePersistence() {
        if (persistentHolograms != null) return Optional.of(persistentHolograms);
        return getManager().map(manager -> {
            HologramStore store = new HologramStore(plugin.getDataFolder().toPath().resolve("holograms.yml"), plugin.getLogger());
            ImageStore images = new ImageStore(plugin.getDataFolder().toPath().resolve("images"), plugin.getLogger());
            images.createFolder();
            persistentHolograms = new PersistentHolograms(manager, store, plugin.getLogger(), images);
            plugin.getServer().getPluginManager().registerEvents(persistentHolograms, plugin);
            persistentHolograms.load();
            return persistentHolograms;
        });
    }

    public static Optional<PersistentHolograms> getPersistentHolograms() {
        return Optional.ofNullable(persistentHolograms);
    }

    public static void onLoad(JavaPlugin javaPlugin) {
        if (plugin != null) return;
        plugin = javaPlugin;
        // The packetevents plugin has made one already. Building a second one replaces it for every other plugin and
        // runs each packet through two pipelines.
        if (PacketEvents.getAPI() != null) return;
        ownsPacketEvents = true;
        Optional.ofNullable(SpigotPacketEventsBuilder.build(plugin))
                .ifPresentOrElse(
                        PacketEvents::setAPI,
                        () -> plugin.getLogger().severe("Failed to build PacketEvents API")
                );
        PacketEvents.getAPI().load();
    }

    /**
     * @deprecated HologramLib no longer registers a command, {@code registerCommand} is ignored. Use {@link #init()}.
     */
    @Deprecated
    public static void init(boolean registerCommand) {
        init();
    }

    public static void init() {
        if(loading || initialized) return;

        if(plugin == null) {
            Bukkit.getLogger().log(Level.SEVERE,
                    "Failed to init HologramLib! HologramLib#onLoad(JavaPlugin) was not called in onLoad() main class.");
            Bukkit.getLogger().log(Level.SEVERE,
                    "If you are not shading HologramLib, add depends: HologramLib to your plugin.yml");
            return;
        }

        if(!plugin.isEnabled()) {
            Bukkit.getLogger().log(Level.SEVERE,
                    "Failed to init HologramLib! The plugin instance which is used by HologramLib has not been initialized (" + plugin.getName() + ") yet!");

            Bukkit.getLogger().log(Level.SEVERE,
                    "If you are not shading HologramLib, add depends: HologramLib to your plugin.yml");
            return;
        }

        loading = true;

        try {
            initializePacketEvents();
            initializeEntityLib();
            initializeManagers();
            initializeMetrics();
            initializeReplaceText();

            FoliaLib foliaLib = new FoliaLib(plugin);
            BukkitTasks.setPlugin(plugin);
            BukkitTasks.setFoliaLib(foliaLib);

            hologramManager = new HologramManager();
            packetListeners.add(PacketEvents.getAPI().getEventManager().registerListener(
                    new InteractionPacketListener(hologramManager), PacketListenerPriority.LOW));
            packetListeners.add(PacketEvents.getAPI().getEventManager().registerListener(
                    new PerPlayerTextListener(hologramManager), PacketListenerPriority.NORMAL));

            plugin.getServer().getPluginManager().registerEvents(new PlayerJoinListener(hologramManager), plugin);
            plugin.getServer().getPluginManager().registerEvents(new PlayerQuitListener(hologramManager), plugin);
            plugin.getServer().getPluginManager().registerEvents(new PlayerSyncListener(hologramManager), plugin);
            if (replaceText instanceof ItemsAdderHolder itemsAdder) {
                plugin.getServer().getPluginManager().registerEvents(itemsAdder, plugin);
            }


            if (isPluginEnabled("PlaceholderAPI")) {
                new PlaceholderAPIHook(PacketEvents.getAPI());
            }

            if (isPluginEnabled("MiniPlaceholders")) {
                MiniPlaceholdersHook.init();
            }

            bedrockPlayerHeadFilter = new BedrockPlayerHeadFilter(PacketEvents.getAPI());

            if (isPluginEnabled("HeadDatabase")) {
                HeadDatabaseHook.init();
            }

            initialized = true;
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Failed to enable HologramLib", e);
        } finally {
            loading = false;
        }
    }

    public static void onDisable() {
        if (persistentHolograms != null) persistentHolograms.shutdown();
        if (hologramManager != null) {
            try {
                hologramManager.removeAll();
                hologramManager.removeAllInteractionBoxes();
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Failed to remove holograms on disable", e);
            }
        }
        stopPacketEvents();
    }

    private static void stopPacketEvents() {
        PacketEventsAPI<?> packetEventsAPI = PacketEvents.getAPI();
        if (packetEventsAPI == null) return;
        if (ownsPacketEvents) {
            packetEventsAPI.terminate();
            return;
        }
        // the packetevents plugin keeps running, so only HologramLib's own listeners go
        packetListeners.forEach(packetEventsAPI.getEventManager()::unregisterListener);
        packetListeners.clear();
        if (passengerManager != null) passengerManager.unregister();
        if (bedrockPlayerHeadFilter != null) bedrockPlayerHeadFilter.unregister();
    }

    private static boolean isPluginEnabled(String name) {
        Plugin found = Bukkit.getPluginManager().getPlugin(name);
        return found != null && found.isEnabled();
    }

    private static void initializePacketEvents() {
        PacketEvents.getAPI().init();
    }

    private static void initializeEntityLib() {
        HologramEntityLibPlatform platform = new HologramEntityLibPlatform(plugin);
        APIConfig config = new APIConfig(PacketEvents.getAPI())
                .usePlatformLogger();
        EntityLib.init(platform, config);
    }

    private static void initializeManagers() {
        PacketEventsAPI<?> packetEventsAPI = PacketEvents.getAPI();
        playerManager = packetEventsAPI.getPlayerManager();
        passengerManager = new PassengerManager(packetEventsAPI);
    }

    private static void initializeMetrics() {
        new Metrics(plugin, 19375);
    }

    private static void initializeReplaceText() {
        replaceText = createReplaceTextInstance()
                .orElse(text -> text);
    }

    private static Optional<ReplaceText> createReplaceTextInstance() {
        try {
            return Optional.of(new ItemsAdderHolder());
        } catch (ClassNotFoundException itemsAdderMissing) {
            return Optional.empty();
        }
    }

    public static JavaPlugin getPlugin() {
        if (plugin == null) {
            throw new IllegalStateException("Tried to access the plugin instance but HologramLib has not been initialized");
        }
        return plugin;
    }
}