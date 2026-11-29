package com.maximde.hologramlib.command;

import com.maximde.hologramlib.utils.BukkitTasks;
import com.maximde.hologramlib.utils.MiniMessage;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.Configuration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;

@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class Messages {

    private static final String FILE_NAME = "messages.yml";
    private static final String BACKUP_NAME = "messages.yml.old";
    /**
     * Raised in the bundled messages.yml only when old files would show wrong text, like a placeholder syntax change.
     * New keys alone need no bump, missing keys fall back to the bundled text.
     */
    private static final String VERSION_KEY = "version";
    private static final long LOAD_TIMEOUT_SECONDS = 10;

    /**
     * A clickable part of a message which types {@code command} into the chat of the player
     */
    public record Button(String label, String command) {}

    private final Configuration texts;

    public static CompletableFuture<Messages> load(JavaPlugin plugin) {
        return CompletableFuture.supplyAsync(() -> read(plugin), BukkitTasks::runTaskAsync)
                .orTimeout(LOAD_TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    public static Messages defaults(JavaPlugin plugin) {
        return new Messages(bundled(plugin));
    }

    public void send(CommandSender sender, Message message, TagResolver... placeholders) {
        send(sender, message.key(), placeholders);
    }

    /**
     * @deprecated Use {@link #send(CommandSender, Message, TagResolver...)}, a typo in a key fails to compile there.
     */
    @Deprecated
    public void send(CommandSender sender, String key, TagResolver... placeholders) {
        sender.sendMessage(legacy(text(Message.PREFIX.key()) + text(key), placeholders));
    }

    /**
     * Sends {@code intro} followed by the buttons. Only players can click, so the console gets nothing.
     */
    public void sendButtons(CommandSender sender, Message intro, List<Button> buttons, TagResolver... placeholders) {
        if (!(sender instanceof Player player) || buttons.isEmpty()) return;
        List<BaseComponent> line = new ArrayList<>();
        Collections.addAll(line, TextComponent.fromLegacyText(legacy(text(Message.PREFIX.key()) + text(intro.key()), placeholders)));
        for (Button button : buttons) {
            line.add(new TextComponent(" "));
            BaseComponent[] hover = TextComponent.fromLegacyText(legacy(text(Message.BUTTON_HOVER.key()),
                    unparsed("command", button.command())));
            for (BaseComponent part : TextComponent.fromLegacyText(legacy(text(Message.BUTTON.key()), unparsed("label", button.label())))) {
                part.setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, button.command()));
                part.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(hover)));
                line.add(part);
            }
        }
        player.spigot().sendMessage(line.toArray(new BaseComponent[0]));
    }

    private String text(String key) {
        return Objects.requireNonNullElse(texts.getString(key), key);
    }

    private static String legacy(String text, TagResolver... placeholders) {
        return MiniMessage.toLegacy(text, placeholders);
    }

    private static Messages read(JavaPlugin plugin) {
        YamlConfiguration bundled = bundled(plugin);
        File file = new File(plugin.getDataFolder(), FILE_NAME);
        if (file.exists() && isOutdated(file, bundled)) replaceOutdated(plugin, file);
        if (!file.exists()) plugin.saveResource(FILE_NAME, false);
        YamlConfiguration texts = YamlConfiguration.loadConfiguration(file);
        texts.setDefaults(bundled);
        return new Messages(texts);
    }

    private static boolean isOutdated(File file, YamlConfiguration bundled) {
        return YamlConfiguration.loadConfiguration(file).getInt(VERSION_KEY) < bundled.getInt(VERSION_KEY);
    }

    private static void replaceOutdated(JavaPlugin plugin, File file) {
        File backup = new File(plugin.getDataFolder(), BACKUP_NAME);
        try {
            Files.move(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not move the outdated " + FILE_NAME + " aside", e);
        }
        plugin.getLogger().warning(FILE_NAME + " was written for an older HologramLib and would show broken messages. "
                + "It was renamed to " + BACKUP_NAME + " and the new defaults were saved, copy your changes over if you made any.");
    }

    private static YamlConfiguration bundled(JavaPlugin plugin) {
        InputStream resource = Objects.requireNonNull(plugin.getResource(FILE_NAME), FILE_NAME + " is missing from the jar");
        return YamlConfiguration.loadConfiguration(new InputStreamReader(resource, StandardCharsets.UTF_8));
    }
}
