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
    /**
     * Frames that are uploaded per client tick. A gif has up to 48 frames, uploading them all at once would stall the
     * frame the emoji is drawn for the first time.
     */
    private static final int FRAME_UPLOADS_PER_TICK = 8;
    private static final Queue<Emoji> WAITING = new ConcurrentLinkedQueue<>();
    private static final Queue<FrameUpload> FRAME_UPLOADS = new ConcurrentLinkedQueue<>();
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
    /**
     * One entry per 10 ms step of the animation. Null while the frame is still waiting for its texture, the first frame
     * is drawn instead so an emoji that is drawn right after it was loaded never shows a placeholder in between.
     */
    public List<ResourceLocation> frames = new ArrayList<>();
    public boolean finishedLoading;

    private ResourceLocation firstFrame;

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
        if (!finishedLoading || frames.isEmpty()) {
            return loading_texture;
        }
        ResourceLocation frame = frames.get((int) (System.currentTimeMillis() / 10D % frames.size()));
        return frame == null ? firstFrame : frame;
    }

    public String getUrl() {
        return url;
    }

    /**
     * @return true when the source is an animated image, so the frames have to be split apart
     */
    public boolean isAnimated() {
        // The cdn urls carry a query (?size=128), so the suffix has to be read from the path alone.
        return EmojiUtil.hasSuffix(getUrl(), ".gif");
    }

    /**
     * @return true when the artwork is a vector file that has to be turned into a bitmap before it can be drawn
     */
    public boolean isSvg() {
        return EmojiUtil.isSvg(getUrl());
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
                if (EmojiUtil.isSvg(path)) {
                    return single(EmojiUtil.rasterizeSvg(EmojiUtil.readSvg(stream)));
                }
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
            // An svg is rendered once here and the cache then holds a png like every other emoji, so the conversion
            // never happens twice for the same emoji.
            String contentType = connection.getContentType();
            if (isSvg() || (contentType != null && contentType.contains("svg"))) {
                store(EmojiUtil.rasterizeSvg(EmojiUtil.readSvg(connection.getInputStream())), cache);
            } else {
                FileUtils.copyInputStreamToFile(connection.getInputStream(), cache);
            }
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /**
     * Writes a rendered emoji next to its cache entry first, an interrupted write must not leave a broken image behind.
     */
    private static void store(BufferedImage image, File cache) throws IOException {
        File temporary = new File(cache.getParentFile(), cache.getName() + ".tmp");
        if (!ImageIO.write(image, "png", temporary)) {
            throw new IOException("Could not write " + temporary);
        }
        if (cache.isFile() && !cache.delete()) {
            throw new IOException("Could not replace " + cache);
        }
        if (!temporary.renameTo(cache)) {
            throw new IOException("Could not store " + cache);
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
        int slot = 0;
        frames.clear();
        List<FrameUpload> pending = new ArrayList<>(loaded.size());
        for (Pair<BufferedImage, Integer> entry : loaded) {
            int delay = Math.max(1, entry.getValue());
            ResourceLocation location = new ResourceLocation(
                    Constants.MOD_ID,
                    "textures/emoji/" + safeName() + "_" + UID.incrementAndGet() + "_" + frame + ".png");
            pending.add(new FrameUpload(this, location, new EmojiTexture(entry.getKey()), slot, slot + delay));
            // Every delay step is one slot, so the playback keeps its gif timing while the frames arrive.
            for (int i = 0; i < delay; ++i) {
                frames.add(null);
            }
            slot += delay;
            ++frame;
        }
        // The first frame is there right away, the rest follows over the next ticks.
        upload(pending.remove(0));
        FRAME_UPLOADS.addAll(pending);
    }

    /**
     * Uploads the next frames of the animated emojis, called once per client tick so the work is spread out.
     */
    public static void pumpFrameUploads() {
        for (int i = 0; i < FRAME_UPLOADS_PER_TICK; ++i) {
            FrameUpload upload = FRAME_UPLOADS.poll();
            if (upload == null) {
                return;
            }
            try {
                upload(upload);
            } catch (Exception e) {
                Constants.LOG.warn("Could not upload a frame of " + upload.emoji.name, e);
            }
        }
    }

    private static void upload(FrameUpload upload) {
        Minecraft.getMinecraft().getTextureManager().loadTexture(upload.location, upload.texture);
        upload.emoji.img.add(upload.texture);
        if (upload.emoji.firstFrame == null) {
            upload.emoji.firstFrame = upload.location;
        }
        for (int slot = upload.from; slot < upload.to; ++slot) {
            upload.emoji.frames.set(slot, upload.location);
        }
    }

    private static final class FrameUpload {

        private final Emoji emoji;
        private final ResourceLocation location;
        private final EmojiTexture texture;
        private final int from;
        private final int to;

        private FrameUpload(Emoji emoji, ResourceLocation location, EmojiTexture texture, int from, int to) {
            this.emoji = emoji;
            this.location = location;
            this.texture = texture;
            this.from = from;
            this.to = to;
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
