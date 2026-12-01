package com.maximde.hologramlib.persistence;

import com.maximde.hologramlib.utils.ImageFiles;
import com.maximde.hologramlib.utils.ImageFrames;
import lombok.RequiredArgsConstructor;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * Where the pictures of saved holograms come from: the files of the images folder and links. A picture from a
 * link is kept in a cache, so a start does not wait for the network. Off the main thread with all of it.
 */
@RequiredArgsConstructor
public final class ImageStore {

    private static final String CACHE = ".cache";
    private static final long FILE_NAMES_MILLIS = 2_000;

    private volatile List<String> fileNames = List.of();
    private volatile long fileNamesReadAt;

    private final Path folder;
    private final Logger logger;

    // one picture at a time, fifty saved ones would otherwise take their memory all at once on a start
    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "HologramLib pictures");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });

    /**
     * Runs work on a picture off the main thread. Whatever goes wrong in it, also running out of memory, ends
     * with that picture and a line in the console.
     */
    public void submit(Runnable work) {
        try {
            worker.execute(() -> {
                try {
                    work.run();
                } catch (Throwable failed) {
                    logger.log(Level.WARNING, "A picture hologram could not be handled", failed);
                }
            });
        } catch (RejectedExecutionException closed) {
            // the plugin is shutting down
        }
    }

    /**
     * What went wrong with a picture, for the console and the chat.
     */
    public static String reason(Throwable failed) {
        if (failed instanceof OutOfMemoryError) return "the server has not enough memory for this picture";
        if (failed instanceof IOException && failed.getMessage() != null) return failed.getMessage();
        return failed.getClass().getSimpleName() + (failed.getMessage() == null ? "" : ": " + failed.getMessage());
    }

    public void close() {
        worker.shutdownNow();
    }

    public static boolean isNotLink(String source) {
        return !source.startsWith("http://") && !source.startsWith("https://");
    }

    public void createFolder() {
        try {
            Files.createDirectories(folder);
        } catch (IOException e) {
            logger.log(Level.WARNING, "Could not create " + folder, e);
        }
    }

    /**
     * @param refresh downloads a link again instead of taking what the cache has of it
     */
    public BufferedImage load(String source, boolean refresh) throws IOException {
        if (isNotLink(source)) return ImageFiles.read(file(source));
        Path cached = folder.resolve(CACHE).resolve(hash(source));
        if (!refresh && Files.isRegularFile(cached)) {
            try {
                return ImageFiles.read(cached);
            } catch (IOException damaged) {
                // downloaded again below
            }
        }
        byte[] bytes = ImageFiles.download(source);
        // read first, a download that is no picture must not get into the cache
        BufferedImage image = ImageFiles.decode(bytes, "what the link leads to");
        cache(cached, bytes);
        return image;
    }

    /**
     * Like {@link #load} with every frame of an animated GIF.
     */
    public ImageFrames loadFrames(String source, boolean refresh, int maxSide) throws IOException {
        if (isNotLink(source)) return ImageFiles.readFrames(file(source), maxSide);
        Path cached = folder.resolve(CACHE).resolve(hash(source));
        if (!refresh && Files.isRegularFile(cached)) {
            try {
                return ImageFiles.readFrames(cached, maxSide);
            } catch (IOException damaged) {
                // downloaded again below
            }
        }
        byte[] bytes = ImageFiles.download(source);
        ImageFrames frames = ImageFiles.readFrames(bytes, "what the link leads to", maxSide);
        cache(cached, bytes);
        return frames;
    }

    public List<String> fileNames() {
        // asked on every key press of a tab completion, on the main thread
        long now = System.currentTimeMillis();
        if (now - fileNamesReadAt < FILE_NAMES_MILLIS) return fileNames;
        try (Stream<Path> files = Files.list(folder)) {
            fileNames = files.filter(Files::isRegularFile).map(file -> file.getFileName().toString()).sorted().toList();
        } catch (IOException noFolder) {
            fileNames = List.of();
        }
        fileNamesReadAt = now;
        return fileNames;
    }

    // only files of the folder, a name must not lead out of it
    private Path file(String name) throws IOException {
        Path root = folder.toAbsolutePath().normalize();
        Path file = root.resolve(name).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            throw new IOException("there is no file " + name + " in " + folder);
        }
        return file;
    }

    private void cache(Path file, byte[] bytes) {
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(temporary, bytes);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            logger.log(Level.WARNING, "Could not keep a downloaded picture in " + file.getParent()
                    + ", it is downloaded again on the next start", e);
        }
    }

    private static String hash(String link) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(link.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
