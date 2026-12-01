package com.maximde.hologramlib.utils;

import com.maximde.hologramlib.HologramLib;
import com.maximde.hologramlib.hologram.HologramManager;
import dev.lone.itemsadder.api.Events.ItemsAdderLoadDataEvent;
import dev.lone.itemsadder.api.FontImages.FontImageWrapper;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;

import java.util.regex.Matcher;
import java.util.regex.Pattern;


public class ItemsAdderHolder implements ReplaceText, Listener {

    private static final String IMG_PREFIX = "%img_";
    private static final Pattern IMG_PLACEHOLDER = Pattern.compile("%img_([^%\\s]+)%");

    public ItemsAdderHolder() throws ClassNotFoundException {
        if (Bukkit.getPluginManager().getPlugin("ItemsAdder") == null) {
            throw new ClassNotFoundException();
        }
    }

    @Override
    public String replace(String s) {
        return FontImageWrapper.replaceFontImages(replaceImgPlaceholders(s));
    }

    // %img_name% is ItemsAdder's PlaceholderAPI placeholder for :name:. Filling it in here makes it work in every
    // text, not only in those of holograms that have PlaceholderAPI turned on.
    private static String replaceImgPlaceholders(String s) {
        if (s == null || !s.contains(IMG_PREFIX)) return s;
        Matcher matcher = IMG_PLACEHOLDER.matcher(s);
        StringBuilder replaced = new StringBuilder();
        while (matcher.find()) {
            String name = ":" + matcher.group(1) + ":";
            String image = FontImageWrapper.replaceFontImages(name);
            // an unknown image stays as it was written
            matcher.appendReplacement(replaced, Matcher.quoteReplacement(image.equals(name) ? matcher.group() : image));
        }
        matcher.appendTail(replaced);
        return replaced.toString();
    }

    // ItemsAdder knows its font images only after it loaded its data, which is after the first holograms spawned on
    // a server start, and again after /iazip.
    @EventHandler
    public void onItemsAdderLoadData(ItemsAdderLoadDataEvent event) {
        BukkitTasks.runTask(() -> HologramLib.getManager().ifPresent(HologramManager::fontImagesChanged));
    }
}
