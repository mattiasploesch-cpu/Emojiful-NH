package com.gtnewhorizons.emojiful.util;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;

import org.apache.commons.lang3.tuple.Pair;
import org.w3c.dom.Node;

import com.gtnewhorizons.emojiful.Constants;
import com.kitfox.svg.SVGDiagram;
import com.kitfox.svg.SVGUniverse;

public class EmojiUtil {

    /**
     * Largest edge a frame keeps. An emoji is drawn between 9 and 18 pixels, so a gif does not have to keep its full
     * 128 pixel frames in video memory.
     */
    private static final int MAX_EDGE = 32;
    /**
     * Frames that are kept per gif, the rest is dropped. Discord gifs are short, this only guards against a file with
     * hundreds of frames.
     */
    private static final int MAX_FRAMES = 48;
    /**
     * A gif frame delay is counted in hundredths of a second, the animation runs one step every 10 ms. Browsers treat a
     * delay of 0 as 100 ms, which is what the default does here as well.
     */
    private static final int DEFAULT_DELAY = 10;
    /**
     * Discord and twemoji serve their artwork as svg. An emoji is drawn at 9 to 18 pixels, the bitmap is rasterized at
     * the 72 pixel canvas every other style uses so one size fits all of them.
     */
    public static final int SVG_SIZE = 72;
    /** An emoji svg is a few kilobytes, this only stops a broken answer from filling the memory. */
    private static final int MAX_SVG_BYTES = 512 * 1024;

    /**
     * @param suffix the file ending to look for, for example ".svg"
     * @return true when the url path ends with that suffix, a query or fragment is ignored
     */
    public static boolean hasSuffix(String source, String suffix) {
        if (source == null) {
            return false;
        }
        int end = source.length();
        int query = source.indexOf('?');
        if (query >= 0) {
            end = query;
        }
        int fragment = source.indexOf('#');
        if (fragment >= 0 && fragment < end) {
            end = fragment;
        }
        return source.substring(0, end).toLowerCase(Locale.ROOT).endsWith(suffix);
    }

    public static boolean isSvg(String source) {
        return hasSuffix(source, ".svg");
    }

    /**
     * Reads at most {@link #MAX_SVG_BYTES} of an svg, a broken host must not be able to stream an endless file.
     */
    public static byte[] readSvg(InputStream stream) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        byte[] chunk = new byte[8192];
        int read;
        while ((read = stream.read(chunk)) != -1) {
            if (buffer.size() + read > MAX_SVG_BYTES) {
                throw new IOException("The svg is larger than " + MAX_SVG_BYTES + " bytes");
            }
            buffer.write(chunk, 0, read);
        }
        return buffer.toByteArray();
    }

    /**
     * Turns svg artwork into the bitmap the chat draws. The result has an alpha channel and is scaled to the canvas
     * size of the vector file.
     */
    public static BufferedImage rasterizeSvg(byte[] svg) throws IOException {
        try {
            SVGUniverse universe = new SVGUniverse();
            URI uri = universe.loadSVG(new ByteArrayInputStream(svg), "emoji");
            SVGDiagram diagram = universe.getDiagram(uri);
            if (diagram == null) {
                throw new IOException("The svg has no drawing");
            }
            double width = diagram.getWidth();
            double height = diagram.getHeight();
            if (width <= 0 || height <= 0) {
                throw new IOException("The svg has no size");
            }
            double scale = SVG_SIZE / Math.max(width, height);
            int targetWidth = Math.max(1, (int) Math.round(width * scale));
            int targetHeight = Math.max(1, (int) Math.round(height * scale));
            BufferedImage image = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_4BYTE_ABGR);
            Graphics2D graphics = image.createGraphics();
            try {
                graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                graphics.scale(targetWidth / width, targetHeight / height);
                diagram.render(graphics);
            } finally {
                graphics.dispose();
            }
            return image;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Could not render the svg: " + e.getMessage(), e);
        }
    }

    public static String cleanStringForRegex(String string) {
        return string.replaceAll("\\)", "\\\\)").replaceAll("\\(", "\\\\(").replaceAll("\\|", "\\\\|")
                .replaceAll("\\*", "\\\\*");
    }

    /**
     * Reads every frame of an animated image together with its delay, so the emoji can be animated in the chat.
     */
    public static List<Pair<BufferedImage, Integer>> splitGif(File file) throws IOException {
        List<Pair<BufferedImage, Integer>> images = new ArrayList<>();
        ImageReader reader = ImageIO.getImageReadersBySuffix("gif").next();
        ImageInputStream stream = ImageIO.createImageInputStream(file);
        try {
            reader.setInput(stream, false);
            String metaFormatName = reader.getImageMetadata(0).getNativeMetadataFormatName();
            int frames = Math.min(reader.getNumImages(true), MAX_FRAMES);
            for (int i = 0; i < frames; i++) {
                images.add(Pair.of(copy(reader.read(i)), delay(reader, i, metaFormatName)));
            }
        } finally {
            reader.dispose();
            if (stream != null) {
                stream.close();
            }
        }
        return images;
    }

    private static int delay(ImageReader reader, int frame, String metaFormatName) {
        try {
            IIOMetadataNode root = (IIOMetadataNode) reader.getImageMetadata(frame).getAsTree(metaFormatName);
            for (int i = 0; i < root.getLength(); i++) {
                Node node = root.item(i);
                if ("GraphicControlExtension".equalsIgnoreCase(node.getNodeName())) {
                    int delay = Integer.parseInt(((IIOMetadataNode) node).getAttribute("delayTime"));
                    return delay > 0 ? delay : DEFAULT_DELAY;
                }
            }
        } catch (Exception e) {
            Constants.LOG.warn("Could not read the frame delay of " + frame, e);
        }
        return DEFAULT_DELAY;
    }

    /**
     * Copies a frame with an alpha channel and shrinks it to the size an emoji is drawn at.
     */
    private static BufferedImage copy(BufferedImage image) {
        int width = image.getWidth();
        int height = image.getHeight();
        double scale = Math.min(1D, MAX_EDGE / (double) Math.max(width, height));
        int targetWidth = Math.max(1, (int) Math.round(width * scale));
        int targetHeight = Math.max(1, (int) Math.round(height * scale));
        BufferedImage copy = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_4BYTE_ABGR);
        Graphics2D graphics = copy.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(image, 0, 0, targetWidth, targetHeight, null);
        } finally {
            graphics.dispose();
        }
        return copy;
    }
}
