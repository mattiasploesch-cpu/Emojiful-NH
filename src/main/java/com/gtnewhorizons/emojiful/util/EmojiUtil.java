package com.gtnewhorizons.emojiful.util;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;

import org.apache.commons.lang3.tuple.Pair;
import org.w3c.dom.Node;

import com.gtnewhorizons.emojiful.Constants;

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
