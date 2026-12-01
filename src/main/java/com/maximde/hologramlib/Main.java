package com.maximde.hologramlib;

import com.maximde.hologramlib.command.HologramCommand;
import com.maximde.hologramlib.command.HologramDemo;
import com.maximde.hologramlib.command.Messages;
import com.maximde.hologramlib.hologram.HologramManager;
import com.maximde.hologramlib.persistence.PersistentHolograms;
import com.maximde.hologramlib.persistence.importer.DecentHologramsImporter;
import com.maximde.hologramlib.persistence.importer.FancyHologramsImporter;
import com.maximde.hologramlib.persistence.importer.HologramImporter;
import com.maximde.hologramlib.persistence.importer.HolographicDisplaysImporter;
import com.maximde.hologramlib.utils.BukkitTasks;
import com.maximde.hologramlib.utils.ImageLimits;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Level;

public class Main extends JavaPlugin {

    private static final String IMAGE_SETTINGS = "image-settings.yml";

    @Override
    public void onLoad() {
        HologramLib.onLoad(this);
    }

    @Override
    public void onEnable() {
        loadImageSettings();
        HologramLib.init();
        HologramLib.getManager().ifPresent(manager -> HologramLib.enablePersistence()
                .ifPresent(persistentHolograms -> enableCommand(manager, persistentHolograms)));
    }

    @Override
    public void onDisable() {
        HologramLib.onDisable();
    }

    // Settings a file does not have come from the one in the jar, so an old file keeps working after an update.
    private void loadImageSettings() {
        File file = new File(getDataFolder(), IMAGE_SETTINGS);
        if (!file.exists()) saveResource(IMAGE_SETTINGS, false);
        YamlConfiguration settings = YamlConfiguration.loadConfiguration(file);
        InputStream bundled = getResource(IMAGE_SETTINGS);
        if (bundled != null) {
            settings.setDefaults(YamlConfiguration.loadConfiguration(new InputStreamReader(bundled, StandardCharsets.UTF_8)));
        }
        ImageLimits defaults = ImageLimits.DEFAULTS;
        ImageLimits.set(new ImageLimits(
                settings.getInt("text.max-visible-pixels", defaults.maxVisiblePixels()),
                settings.getInt("text.max-layers", defaults.maxLayers()),
                settings.getInt("map.max-maps", defaults.maxMaps()),
                settings.getLong("sources.files.max-pixels", defaults.maxSourcePixels()),
                (int) Math.min(Integer.MAX_VALUE, settings.getLong("sources.links.max-size-mb", 16) * 1024 * 1024),
                settings.getBoolean("sources.links.enabled", defaults.allowLinks()),
                new ImageLimits.Animation(
                        settings.getInt("animation.max-frames", defaults.animation().maxFrames()),
                        settings.getInt("animation.max-frames-per-second", defaults.animation().maxFramesPerSecond()),
                        settings.getInt("animation.text-max-visible-pixels", defaults.animation().textMaxVisiblePixels()),
                        settings.getInt("animation.map-max-maps", defaults.animation().mapMaxMaps()))));
    }

    private void enableCommand(HologramManager manager, PersistentHolograms persistentHolograms) {
        Path plugins = getDataFolder().toPath().getParent();
        List<HologramImporter> importers = List.of(
                new DecentHologramsImporter(plugins, getLogger()),
                new FancyHologramsImporter(plugins, getLogger()),
                new HolographicDisplaysImporter(plugins, getLogger()));
        Messages.load(this)
                .exceptionally(error -> {
                    getLogger().log(Level.WARNING, "Could not read messages.yml, using the default messages", error);
                    return Messages.defaults(this);
                })
                .thenAccept(messages -> BukkitTasks.runTask(() ->
                        registerCommand(new HologramCommand(persistentHolograms, messages, importers,
                                new HologramDemo(manager, this)))));
    }

    private void registerCommand(HologramCommand command) {
        PluginCommand pluginCommand = getCommand("hologramlib");
        if (pluginCommand == null) return;
        pluginCommand.setExecutor(command);
        pluginCommand.setTabCompleter(command);
    }
}
