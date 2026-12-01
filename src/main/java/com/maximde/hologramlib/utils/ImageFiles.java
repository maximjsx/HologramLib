package com.maximde.hologramlib.utils;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import javax.net.ssl.SSLException;
import org.w3c.dom.Node;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.MalformedURLException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URL;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Reads pictures from files and links, nothing of it belongs on the main thread. The message of an
 * {@link IOException} from here is written for an admin and shown in the chat as it is.
 */
public final class ImageFiles {

    private static final int CONNECT_TIMEOUT_MILLIS = 5_000;
    private static final int READ_TIMEOUT_MILLIS = 10_000;
    // for a host that keeps sending a few bytes just in time
    private static final long TOTAL_TIMEOUT_MILLIS = 20_000;
    private static final int MAX_REDIRECTS = 5;

    private ImageFiles() {

    }

    public static BufferedImage read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) throw new IOException("there is no file " + file.getFileName());
        try (InputStream stream = Files.newInputStream(file)) {
            return decode(stream, file.getFileName().toString());
        }
    }

    public static BufferedImage decode(byte[] bytes, String name) throws IOException {
        return decode(new ByteArrayInputStream(bytes), name);
    }

    public static ImageFrames readFrames(Path file, int maxSide) throws IOException {
        if (!Files.isRegularFile(file)) throw new IOException("there is no file " + file.getFileName());
        if (Files.size(file) > ImageLimits.get().maxDownloadBytes()) throw tooBig(ImageLimits.get());
        return readFrames(Files.readAllBytes(file), file.getFileName().toString(), maxSide);
    }

    /**
     * Every frame of an animated GIF, and the one picture of anything else. Frames are scaled down to
     * {@code maxSide} while they are read, and an animation with more than
     * {@link ImageLimits.Animation#maxFrames()} keeps every second, third... frame.
     */
    public static ImageFrames readFrames(byte[] bytes, String name, int maxSide) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(bytes))) {
            Iterator<ImageReader> readers = input == null ? null : ImageIO.getImageReaders(input);
            if (readers == null || !readers.hasNext()) {
                throw new IOException(name + " is no picture this server can read, PNG, JPG, GIF and BMP work");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                if ("gif".equalsIgnoreCase(reader.getFormatName()) && reader.getNumImages(true) > 1) {
                    return gifFrames(reader, name, maxSide);
                }
            } catch (IOException known) {
                throw known;
            } catch (RuntimeException broken) {
                throw new IOException(name + " is damaged or no picture", broken);
            } finally {
                reader.dispose();
            }
        }
        return ImageFrames.still(decode(bytes, name));
    }

    // a frame of a GIF is often only the part that changed, so all of them are drawn onto one canvas in turn
    private static ImageFrames gifFrames(ImageReader reader, String name, int maxSide) throws IOException {
        ImageLimits limits = ImageLimits.get();
        int count = reader.getNumImages(true);
        int width = reader.getWidth(0);
        int height = reader.getHeight(0);
        Node screen = child(reader.getStreamMetadata() == null ? null
                : reader.getStreamMetadata().getAsTree("javax_imageio_gif_stream_1.0"), "LogicalScreenDescriptor");
        if (screen != null) {
            width = Math.max(width, number(screen, "logicalScreenWidth", width));
            height = Math.max(height, number(screen, "logicalScreenHeight", height));
        }
        if ((long) width * height > limits.maxSourcePixels()) {
            throw new IOException(name + " has " + width + " x " + height + " pixels, image-settings.yml only lets pictures of up to "
                    + limits.maxSourcePixels() + " pixels be read");
        }
        int step = (int) Math.ceil((double) count / limits.animation().maxFrames());
        int scaledWidth = width;
        int scaledHeight = height;
        if (Math.max(width, height) > maxSide) {
            double factor = (double) Math.max(1, maxSide) / Math.max(width, height);
            scaledWidth = Math.max(1, (int) Math.round(width * factor));
            scaledHeight = Math.max(1, (int) Math.round(height * factor));
        }

        int[] canvas = new int[width * height];
        List<BufferedImage> frames = new ArrayList<>();
        List<Integer> ticks = new ArrayList<>();
        int hundredths = 0;
        for (int index = 0; index < count; index++) {
            BufferedImage part = reader.read(index);
            Node tree = reader.getImageMetadata(index).getAsTree("javax_imageio_gif_image_1.0");
            Node descriptor = child(tree, "ImageDescriptor");
            Node control = child(tree, "GraphicControlExtension");
            int left = descriptor == null ? 0 : number(descriptor, "imageLeftPosition", 0);
            int top = descriptor == null ? 0 : number(descriptor, "imageTopPosition", 0);
            String disposal = control == null ? "none" : text(control, "disposalMethod", "none");
            int delay = control == null ? 0 : number(control, "delayTime", 0);
            // what browsers do with a time no screen can keep
            hundredths += delay <= 1 ? 10 : delay;

            int[] before = disposal.equals("restoreToPrevious") ? canvas.clone() : null;
            int partWidth = part.getWidth();
            int partHeight = part.getHeight();
            int[] pixels = part.getRGB(0, 0, partWidth, partHeight, null, 0, partWidth);
            for (int y = 0; y < partHeight; y++) {
                int canvasY = top + y;
                if (canvasY < 0 || canvasY >= height) continue;
                for (int x = 0; x < partWidth; x++) {
                    int canvasX = left + x;
                    int argb = pixels[y * partWidth + x];
                    if (canvasX < 0 || canvasX >= width || (argb >>> 24) == 0) continue;
                    canvas[canvasY * width + canvasX] = argb;
                }
            }

            if ((index + 1) % step == 0 || index == count - 1) {
                BufferedImage frame = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                frame.setRGB(0, 0, width, height, canvas, 0, width);
                frames.add(resize(frame, scaledWidth, scaledHeight));
                ticks.add(Math.max(limits.animation().minFrameTicks(), Math.round(hundredths / 5f)));
                hundredths = 0;
            }

            if (before != null) {
                canvas = before;
            } else if (disposal.equals("restoreToBackgroundColor")) {
                for (int y = Math.max(0, top); y < Math.min(height, top + partHeight); y++) {
                    for (int x = Math.max(0, left); x < Math.min(width, left + partWidth); x++) {
                        canvas[y * width + x] = 0;
                    }
                }
            }
        }
        return new ImageFrames(frames, ticks.stream().mapToInt(Integer::intValue).toArray());
    }

    private static Node child(Node parent, String name) {
        if (parent == null) return null;
        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child.getNodeName().equals(name)) return child;
        }
        return null;
    }

    private static String text(Node node, String attribute, String fallback) {
        Node value = node.getAttributes() == null ? null : node.getAttributes().getNamedItem(attribute);
        return value == null ? fallback : value.getNodeValue();
    }

    private static int number(Node node, String attribute, int fallback) {
        try {
            return Integer.parseInt(text(node, attribute, String.valueOf(fallback)));
        } catch (NumberFormatException notANumber) {
            return fallback;
        }
    }

    /**
     * Averages the pixels that fall into each new one. By hand, the scaling of java.awt wants a graphics
     * environment that a server does not always have.
     */
    public static BufferedImage resize(BufferedImage source, int width, int height) {
        if (width == source.getWidth() && height == source.getHeight()) return source;
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int sourceWidth = source.getWidth();
        int sourceHeight = source.getHeight();
        for (int y = 0; y < height; y++) {
            int fromY = (int) ((long) y * sourceHeight / height);
            int toY = Math.max(fromY + 1, (int) ((long) (y + 1) * sourceHeight / height));
            for (int x = 0; x < width; x++) {
                int fromX = (int) ((long) x * sourceWidth / width);
                int toX = Math.max(fromX + 1, (int) ((long) (x + 1) * sourceWidth / width));
                long alpha = 0, red = 0, green = 0, blue = 0;
                for (int sourceY = fromY; sourceY < toY; sourceY++) {
                    for (int sourceX = fromX; sourceX < toX; sourceX++) {
                        int argb = source.getRGB(sourceX, sourceY);
                        int a = argb >>> 24;
                        alpha += a;
                        red += (long) ((argb >> 16) & 0xFF) * a;
                        green += (long) ((argb >> 8) & 0xFF) * a;
                        blue += (long) (argb & 0xFF) * a;
                    }
                }
                if (alpha == 0) continue;
                int count = (toY - fromY) * (toX - fromX);
                scaled.setRGB(x, y, (int) (alpha / count) << 24
                        | (int) (red / alpha) << 16 | (int) (green / alpha) << 8 | (int) (blue / alpha));
            }
        }
        return scaled;
    }

    // the size is checked before the pixels are read, a small file can claim to be gigabytes of picture
    private static BufferedImage decode(InputStream stream, String name) throws IOException {
        try (ImageInputStream input = ImageIO.createImageInputStream(stream)) {
            Iterator<ImageReader> readers = input == null ? null : ImageIO.getImageReaders(input);
            if (readers == null || !readers.hasNext()) {
                throw new IOException(name + " is no picture this server can read, PNG, JPG, GIF and BMP work");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(input);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                long allowed = ImageLimits.get().maxSourcePixels();
                if (pixels > allowed) {
                    throw new IOException(name + " has " + reader.getWidth(0) + " x " + reader.getHeight(0)
                            + " pixels, image-settings.yml only lets pictures of up to " + allowed + " pixels be read");
                }
                return reader.read(0);
            } catch (IOException | RuntimeException broken) {
                if (broken instanceof IOException known && known.getMessage() != null && known.getMessage().startsWith(name)) throw known;
                throw new IOException(name + " is damaged or no picture", broken);
            } finally {
                reader.dispose();
            }
        }
    }

    /**
     * Follows redirects, gives up on a slow host and refuses web pages and what is bigger than the settings allow.
     */
    public static byte[] download(String link) throws IOException {
        ImageLimits limits = ImageLimits.get();
        if (!limits.allowLinks()) throw new IOException("pictures from links are turned off in image-settings.yml");
        long deadline = System.currentTimeMillis() + TOTAL_TIMEOUT_MILLIS;
        URL url = url(link);
        for (int redirects = 0; ; redirects++) {
            // redirects must not add up to more than one link may take
            if (System.currentTimeMillis() > deadline) throw new IOException(url.getHost() + " did not answer in time");
            HttpURLConnection connection = open(url);
            try {
                int status = connection.getResponseCode();
                if (isRedirect(status)) {
                    if (redirects == MAX_REDIRECTS) throw new IOException("the link redirects too many times");
                    String target = connection.getHeaderField("Location");
                    if (target == null) throw new IOException("the link redirects to nowhere");
                    url = url(url.toURI().resolve(target).toString());
                    continue;
                }
                if (status != HttpURLConnection.HTTP_OK) throw new IOException(describe(status, url));
                String type = connection.getContentType();
                if (type != null && (type.toLowerCase(Locale.ROOT).startsWith("text/") || type.contains("html"))) {
                    throw new IOException("the link leads to a web page and not to a picture, use the link of the picture itself");
                }
                long announced = connection.getContentLengthLong();
                if (announced > limits.maxDownloadBytes()) throw tooBig(limits);
                return read(connection, limits, deadline, url);
            } catch (UnknownHostException unknown) {
                throw new IOException("the host " + url.getHost() + " does not exist or the server cannot look it up", unknown);
            } catch (SocketTimeoutException slow) {
                throw new IOException(url.getHost() + " did not answer in time", slow);
            } catch (ConnectException refused) {
                throw new IOException(url.getHost() + " refused the connection", refused);
            } catch (SSLException insecure) {
                throw new IOException(url.getHost() + " has no certificate this server trusts", insecure);
            } catch (java.net.URISyntaxException | IllegalArgumentException invalid) {
                throw new IOException("the link redirects to something that is no link", invalid);
            } finally {
                connection.disconnect();
            }
        }
    }

    private static byte[] read(HttpURLConnection connection, ImageLimits limits, long deadline, URL url) throws IOException {
        try (InputStream stream = connection.getInputStream()) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(64 * 1024);
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = stream.read(buffer)) != -1) {
                bytes.write(buffer, 0, read);
                if (bytes.size() > limits.maxDownloadBytes()) throw tooBig(limits);
                if (System.currentTimeMillis() > deadline) {
                    throw new IOException(url.getHost() + " sends the picture too slowly, gave up after "
                            + TOTAL_TIMEOUT_MILLIS / 1000 + " seconds");
                }
            }
            if (bytes.size() == 0) throw new IOException("the link answered with nothing");
            return bytes.toByteArray();
        }
    }

    private static HttpURLConnection open(URL url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(CONNECT_TIMEOUT_MILLIS);
        connection.setReadTimeout(READ_TIMEOUT_MILLIS);
        // followed by hand, the built-in way stops at a change from http to https
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
        // some hosts answer a client without a name with an error page
        connection.setRequestProperty("User-Agent", "HologramLib");
        connection.setRequestProperty("Accept", "image/*");
        return connection;
    }

    private static URL url(String link) throws IOException {
        try {
            URL url = URI.create(link.trim()).toURL();
            String protocol = url.getProtocol();
            if (!protocol.equals("http") && !protocol.equals("https")) throw new IOException("only http and https links work");
            if (url.getHost() == null || url.getHost().isEmpty()) throw new IOException(link + " is no link");
            return url;
        } catch (IllegalArgumentException | MalformedURLException invalid) {
            throw new IOException(link + " is no link", invalid);
        }
    }

    private static boolean isRedirect(int status) {
        return status == 301 || status == 302 || status == 303 || status == 307 || status == 308;
    }

    private static String describe(int status, URL url) {
        String host = url.getHost();
        return switch (status) {
            case 401, 403 -> host + " does not let the server have the picture (status " + status + ")";
            case 404, 410 -> "there is no picture at that link (status " + status + ")";
            case 429 -> host + " says the server asks too often, try again later (status 429)";
            default -> status >= 500
                    ? host + " has a problem of its own right now (status " + status + ")"
                    : "the link answered with status " + status;
        };
    }

    private static IOException tooBig(ImageLimits limits) {
        return new IOException("the picture is bigger than the " + limits.maxDownloadBytes() / (1024 * 1024)
                + " MB image-settings.yml allows");
    }
}
