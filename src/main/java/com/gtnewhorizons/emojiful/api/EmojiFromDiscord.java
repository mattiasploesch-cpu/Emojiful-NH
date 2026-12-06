package com.gtnewhorizons.emojiful.api;

public class EmojiFromDiscord extends Emoji {

    public static final String ASSETS_URL = "https://cdn.discordapp.com/emojis/";

    public boolean animated;

    @Override
    public String getUrl() {
        if (url != null && !url.trim().isEmpty()) {
            return url.trim();
        }
        return ASSETS_URL + name + (animated ? ".gif" : ".png");
    }

    /**
     * Discord keeps the animation flag in the pack, the url alone is not enough when it points at the cdn with a size
     * query.
     */
    @Override
    public boolean isAnimated() {
        return animated || super.isAnimated();
    }
}
