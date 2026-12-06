package com.gtnewhorizons.emojiful.api;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import javax.imageio.ImageIO;

import net.minecraft.client.Minecraft;
import net.minecraft.util.ResourceLocation;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.tuple.Pair;

import com.gtnewhorizons.emojiful.Constants;
import com.gtnewhorizons.emojiful.EmojifulConfig;
import com.gtnewhorizons.emojiful.util.EmojiUtil;

public class Emoji {

    public static final ResourceLocation loading_texture = new ResourceLocation(
            Constants.MOD_ID,
            "textures/gui/26a0.png");
    public static final ResourceLocation error_texture = new ResourceLocation(
            Constants.MOD_ID,
            "textures/gui/26d4.png");

    private static final AtomicInteger UID = new AtomicInteger(0);
    private static final int MAX_CONCURRENT_LOADS = 6;
    private static final Queue<Emoji> WAITING = new ConcurrentLinkedQueue<>();
    private static final AtomicInteger RUNNING = new AtomicInteger(0);
    public static final Pattern RESOURCE_PATH = Pattern.compile("[a-z0-9_.-]+:[a-z0-9/._-]+");
    private static final ExecutorService LOADERS = Executors.newFixedThreadPool(4, task -> {
        Thread thread = new Thread(task, "Emojiful Emoji Loader");
        thread.setDaemon(true);
        return thread;
    });

    public String name;
    public String group;
    public List<String> keys = new ArrayList<>();
    public String url;
    public String path;
    public File cacheDirectory;
    public boolean deleteOldTexture;
    public List<EmojiTexture> img = new ArrayList<>();
    public List<ResourceLocation> frames = new ArrayList<>();
    public boolean finishedLoading;

    private boolean loading;
    private boolean queued;

    /**
     * Starts loading the texture, but only a handful of emojis at a time so a menu with thousands of emojis streams its
     * textures in instead of downloading all of them at once.
     */
    public void checkLoad() {
        if (loading || finishedLoading) {
            return;
        }
        if (RUNNING.get() >= MAX_CONCURRENT_LOADS) {
            if (!queued) {
                queued = true;
                WAITING.add(this);
            }
            return;
        }
        startLoad();
    }

    private void startLoad() {
        loading = true;
        queued = false;
        RUNNING.incrementAndGet();
        LOADERS.execute(() -> {
            List<Pair<BufferedImage, Integer>> loaded = readFrames();
            Minecraft.getMinecraft().func_152344_a(() -> Emoji.this.register(loaded));
        });
    }

    private static void drain() {
        while (RUNNING.get() < MAX_CONCURRENT_LOADS) {
            Emoji next = WAITING.poll();
            if (next == null) {
                return;
            }
            if (!next.loading && !next.finishedLoading) {
                next.startLoad();
            }
        }
    }

    public ResourceLocation getResourceLocationForBinding() {
        checkLoad();
        if (deleteOldTexture) {
            for (EmojiTexture texture : img) {
                texture.deleteGlTexture();
            }
            deleteOldTexture = false;
        }
        return finishedLoading && !frames.isEmpty()
                ? frames.get((int) (System.currentTimeMillis() / 10D % frames.size()))
                : loading_texture;
    }

    public String getUrl() {
        return url;
    }

    /**
     * @return true when the source is an animated image, so the frames have to be split apart
     */
    public boolean isAnimated() {
        String source = getUrl();
        if (source == null) {
            return false;
        }
        // The cdn urls carry a query (?size=128), so the suffix has to be read from the path alone.
        int end = source.length();
        int query = source.indexOf('?');
        if (query >= 0) {
            end = query;
        }
        int fragment = source.indexOf('#');
        if (fragment >= 0 && fragment < end) {
            end = fragment;
        }
        return source.substring(0, end).toLowerCase(Locale.ROOT).endsWith(".gif");
    }

    public boolean hasSource() {
        return getUrl() != null || path != null;
    }

    public boolean isRemote() {
        String source = getUrl();
        return source != null && (source.startsWith("http://") || source.startsWith("https://"));
    }

    /**
     * @return true when the image of this emoji is not on disk yet and has to be downloaded
     */
    public boolean needsDownload() {
        if (!isRemote() || name == null) {
            return false;
        }
        // A plain file check, the cache path is resolved again only when the image is really downloaded.
        File directory = cacheDirectory == null ? EmojiCache.globalDirectory() : cacheDirectory;
        return !new File(directory, EmojiCache.safeFileName(name) + ".png").isFile();
    }

    public void downloadToCache() throws IOException {
        File cache = EmojiCache.resolve(cacheDirectory, name);
        if (!cache.isFile()) {
            download(cache);
        }
    }

    public String getShorterString() {
        if (keys.isEmpty()) {
            return name == null ? "" : ":" + name + ":";
        }
        String shortest = keys.get(0);
        for (String key : keys) {
            if (key.length() < shortest.length()) {
                shortest = key;
            }
        }
        return shortest;
    }

    private List<Pair<BufferedImage, Integer>> readFrames() {
        try {
            if (isRemote()) {
                File cache = EmojiCache.resolve(cacheDirectory, name);
                if (!cache.isFile()) {
                    download(cache);
                }
                if (EmojifulConfig.loadGifEmojis() && isAnimated()) {
                    return EmojiUtil.splitGif(cache);
                }
                return single(ImageIO.read(cache));
            }
            try (InputStream stream = openSource()) {
                return single(ImageIO.read(stream));
            }
        } catch (Exception e) {
            Constants.LOG.warn("Could not load the emoji " + name + " from " + describeSource(), e);
            return null;
        }
    }

    private String describeSource() {
        return isRemote() ? getUrl() : String.valueOf(path);
    }

    private void download(File cache) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(getUrl()).openConnection(Minecraft.getMinecraft().getProxy());
            connection.setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Windows NT 6.1; WOW64) AppleWebKit/537.11 (KHTML, like Gecko) Chrome/23.0.1271.95 Safari/537.11");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(10000);
            connection.setDoInput(true);
            connection.setDoOutput(false);
            connection.connect();
            if (connection.getResponseCode() / 100 != 2) {
                throw new IOException("Unexpected response " + connection.getResponseCode() + " for " + getUrl());
            }
            FileUtils.copyInputStreamToFile(connection.getInputStream(), cache);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private InputStream openSource() throws IOException {
        if (path == null) {
            throw new IOException("No texture source");
        }
        if (RESOURCE_PATH.matcher(path).matches()) {
            return Minecraft.getMinecraft().getResourceManager().getResource(new ResourceLocation(path))
                    .getInputStream();
        }
        File file = new File(path);
        return new FileInputStream(file.isAbsolute() ? file : new File(Minecraft.getMinecraft().mcDataDir, path));
    }

    private void register(List<Pair<BufferedImage, Integer>> loaded) {
        try {
            registerFrames(loaded);
        } finally {
            RUNNING.decrementAndGet();
            drain();
        }
    }

    private void registerFrames(List<Pair<BufferedImage, Integer>> loaded) {
        finishedLoading = true;
        if (loaded == null || loaded.isEmpty()) {
            frames = new ArrayList<>(Collections.singletonList(error_texture));
            deleteOldTexture = true;
            return;
        }
        int frame = 0;
        for (Pair<BufferedImage, Integer> entry : loaded) {
            EmojiTexture texture = new EmojiTexture(entry.getKey());
            ResourceLocation location = new ResourceLocation(
                    Constants.MOD_ID,
                    "textures/emoji/" + safeName() + "_" + UID.incrementAndGet() + "_" + frame + ".png");
            Minecraft.getMinecraft().getTextureManager().loadTexture(location, texture);
            img.add(texture);
            for (int i = 0; i < Math.max(1, entry.getValue()); ++i) {
                frames.add(location);
            }
            ++frame;
        }
    }

    private static List<Pair<BufferedImage, Integer>> single(BufferedImage image) {
        return image == null ? null : Collections.singletonList(Pair.of(image, 1));
    }

    private String safeName() {
        String source = name == null ? "emoji" : name.toLowerCase(Locale.ROOT);
        return source.replaceAll("[^a-z0-9/._-]", "");
    }
}
