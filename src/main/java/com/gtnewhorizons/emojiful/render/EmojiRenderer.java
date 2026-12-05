package com.gtnewhorizons.emojiful.render;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.util.ResourceLocation;

import org.lwjgl.opengl.GL11;

import com.gtnewhorizons.emojiful.Constants;
import com.gtnewhorizons.emojiful.api.Emoji;

public class EmojiRenderer {

    public static final int EMOJI_SIZE = 9;

    /**
     * The ink of a text line sits at y .. y + 6, centring the 9px emoji on it means lifting it by 1.5px.
     */
    public static final float EMOJI_Y_OFFSET = -1.5F;

    private static final Map<String, Emoji> EMOJIS = new HashMap<>();
    private static boolean colonKeys = true;
    private static int longestKey;
    private static Pattern keys;

    public static void rebuildIndex() {
        EMOJIS.clear();
        for (Emoji emoji : Constants.EMOJI_LIST) {
            for (String key : emoji.keys) {
                EMOJIS.put(key.toLowerCase(Locale.ROOT), emoji);
            }
        }
        keys = null;
        longestKey = 0;
        if (EMOJIS.isEmpty()) {
            return;
        }
        colonKeys = true;
        for (String key : EMOJIS.keySet()) {
            longestKey = Math.max(longestKey, key.length());
            if (key.indexOf(':') < 0) {
                colonKeys = false;
            }
        }
        // Every key is delimited by colons, so the text can be walked with indexOf instead of a pattern that holds
        // thousands of alternatives.
        if (colonKeys) {
            return;
        }
        List<String> sorted = new ArrayList<>(EMOJIS.keySet());
        sorted.sort((first, second) -> Integer.compare(second.length(), first.length()));
        keys = Pattern.compile(
                sorted.stream().map(Pattern::quote).collect(Collectors.joining("|")),
                Pattern.CASE_INSENSITIVE);
    }

    public static boolean hasEmoji(String text) {
        return nextMatch(text, 0) != null;
    }

    /**
     * Cheap pre-check before the key regex: every key contains a colon, so text without one cannot hold an emoji. Keeps
     * the regex away from the thousands of strings the font renderer sees every frame.
     */
    private static boolean mayContainEmoji(String text) {
        return !colonKeys || text.indexOf(':') >= 0;
    }

    public static int[] nextMatch(String text, int from) {
        if (EMOJIS.isEmpty() || text == null || !mayContainEmoji(text)) {
            return null;
        }
        if (!colonKeys) {
            Matcher matcher = keys.matcher(text);
            return matcher.find(from) ? new int[] { matcher.start(), matcher.end() } : null;
        }
        int start = text.indexOf(':', from);
        while (start >= 0) {
            int end = text.indexOf(':', start + 1);
            while (end >= 0 && end - start <= longestKey) {
                String token = text.substring(start, end + 1);
                if (EMOJIS.containsKey(token.toLowerCase(Locale.ROOT))) {
                    return new int[] { start, end + 1 };
                }
                end = text.indexOf(':', end + 1);
            }
            start = text.indexOf(':', start + 1);
        }
        return null;
    }

    public static Emoji getEmoji(String token) {
        return EMOJIS.get(token.toLowerCase(Locale.ROOT));
    }

    public static List<String> findSuggestions(String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> suggestions = new ArrayList<>();
        for (String token : EMOJIS.keySet()) {
            if (token.length() >= lower.length() && token.startsWith(lower)) {
                suggestions.add(token);
            }
        }
        Collections.sort(suggestions);
        if (suggestions.size() > 8) {
            return new ArrayList<>(suggestions.subList(0, 8));
        }
        return suggestions;
    }

    /**
     * Queues the textures of every emoji in the text, so a string that is measured first (tooltips of Waila and NEI do
     * that) has its images ready when it is drawn a moment later.
     */
    public static void request(String text) {
        if (EMOJIS.isEmpty() || text == null) {
            return;
        }
        int from = 0;
        while (true) {
            int[] match = nextMatch(text, from);
            if (match == null) {
                return;
            }
            Emoji emoji = getEmoji(text.substring(match[0], match[1]));
            if (emoji != null) {
                emoji.checkLoad();
            }
            from = match[1];
        }
    }

    /**
     * Draws a string that may contain emoji keys with the given font renderer. Every GUI that renders its text through
     * {@link FontRenderer} (chat, the emoji menu, tooltips of Waila and NEI, item names, ...) ends up here.
     */
    public static int drawString(FontRenderer font, String text, int x, int y, int color, boolean dropShadow) {
        int cursor = x;
        int from = 0;
        while (true) {
            int[] match = nextMatch(text, from);
            if (match == null) {
                break;
            }
            if (match[0] > from) {
                cursor = font.drawString(text.substring(from, match[0]), cursor, y, color, dropShadow);
            }
            Emoji emoji = getEmoji(text.substring(match[0], match[1]));
            if (emoji == null) {
                cursor = font.drawString(text.substring(match[0], match[1]), cursor, y, color, dropShadow);
            } else {
                if (dropShadow) {
                    drawEmoji(emoji, cursor + 1, y + EMOJI_Y_OFFSET + 1, EMOJI_SIZE, 0xFF3F3F3F);
                }
                drawEmoji(emoji, cursor, y + EMOJI_Y_OFFSET, EMOJI_SIZE, color);
                cursor += EMOJI_SIZE;
            }
            from = match[1];
        }
        if (from < text.length()) {
            cursor = font.drawString(text.substring(from), cursor, y, color, dropShadow);
        }
        return cursor;
    }

    public static int getStringWidth(FontRenderer font, String text) {
        int width = 0;
        int from = 0;
        while (true) {
            int[] match = nextMatch(text, from);
            if (match == null) {
                break;
            }
            if (match[0] > from) {
                width += font.getStringWidth(text.substring(from, match[0]));
            }
            width += EMOJI_SIZE;
            from = match[1];
        }
        if (from < text.length()) {
            width += font.getStringWidth(text.substring(from));
        }
        return width;
    }

    public static void drawEmoji(Emoji emoji, float x, float y, boolean shadow) {
        drawEmoji(emoji, x, y, shadow ? 0xFF404040 : 0xFFFFFFFF);
    }

    public static void drawEmoji(Emoji emoji, float x, float y, int color) {
        drawEmoji(emoji, x, y, EMOJI_SIZE, color);
    }

    public static void drawEmoji(Emoji emoji, float x, float y, float size, int color) {
        ResourceLocation texture = emoji.getResourceLocationForBinding();
        Minecraft.getMinecraft().getTextureManager().bindTexture(texture);
        // Overlays like the Waila hud or the NEI tooltips draw with their own GL state, so set up the parts a textured
        // quad needs instead of relying on the caller (chat leaves everything enabled, others do not).
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT | GL11.GL_CURRENT_BIT | GL11.GL_TEXTURE_BIT);
        GL11.glEnable(GL11.GL_TEXTURE_2D);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        GL11.glEnable(GL11.GL_BLEND);
        GL11.glBlendFunc(GL11.GL_SRC_ALPHA, GL11.GL_ONE_MINUS_SRC_ALPHA);
        float alpha = (color >> 24 & 255) / 255F;
        if (alpha <= 0F) {
            alpha = 1F;
        }
        GL11.glColor4f((color >> 16 & 255) / 255F, (color >> 8 & 255) / 255F, (color & 255) / 255F, alpha);
        Tessellator tessellator = Tessellator.instance;
        tessellator.startDrawingQuads();
        tessellator.addVertexWithUV(x, y + size, 0.0D, 0.0D, 1.0D);
        tessellator.addVertexWithUV(x + size, y + size, 0.0D, 1.0D, 1.0D);
        tessellator.addVertexWithUV(x + size, y, 0.0D, 1.0D, 0.0D);
        tessellator.addVertexWithUV(x, y, 0.0D, 0.0D, 0.0D);
        tessellator.draw();
        GL11.glPopAttrib();
    }
}
