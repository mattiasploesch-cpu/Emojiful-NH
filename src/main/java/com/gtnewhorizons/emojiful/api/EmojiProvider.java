package com.gtnewhorizons.emojiful.api;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class EmojiProvider {

    public static final String GITHUB = "github";
    public static final String DISCORD = "discord";
    public static final String GTNH = "gtnh";
    public static final String TWEMOJI = "twemoji";
    public static final String EMOJIPEDIA = "emojipedia";
    public static final String EMOJIDB = "emojidb";
    public static final String JSDELIVR = "jsdelivr";
    public static final String OPENMOJI = "openmoji";
    public static final String JOYPIXELS = "joypixels";
    public static final String APPLE = "apple";
    public static final String GOOGLE = "google";
    public static final String TWITTER = "twitter";
    public static final String FACEBOOK = "facebook";
    public static final String MESSENGER = "messenger";
    public static final String NOTO = "noto";
    public static final String EMOJICDN = "emojicdn";
    /** Vector artwork, the mod rasterizes it before it is drawn. */
    public static final String SVG = "svg";

    private static final List<String> NAMES = Arrays.asList(
            GITHUB,
            DISCORD,
            GTNH,
            TWEMOJI,
            SVG,
            EMOJIPEDIA,
            EMOJIDB,
            JSDELIVR,
            OPENMOJI,
            JOYPIXELS,
            APPLE,
            GOOGLE,
            TWITTER,
            FACEBOOK,
            MESSENGER,
            NOTO,
            EMOJICDN);

    private EmojiProvider() {}

    public static Emoji create(EmojiDefinition definition) {
        Emoji emoji;
        if (definition.api == null || definition.api.trim().isEmpty()) {
            emoji = new Emoji();
        } else {
            switch (definition.api.trim().toLowerCase(Locale.ROOT)) {
                case GITHUB:
                    emoji = new EmojiFromGithub();
                    break;
                case DISCORD:
                    emoji = new EmojiFromDiscord();
                    break;
                case GTNH:
                    emoji = new EmojiFromGtnh();
                    break;
                case TWEMOJI:
                    emoji = new EmojiFromTwitmoji();
                    break;
                case SVG:
                    emoji = new EmojiFromCdn(EmojiFromCdn.TWEMOJI_SVG, false, false);
                    break;
                case EMOJIPEDIA:
                    emoji = new EmojiFromEmojipedia();
                    break;
                case EMOJIDB:
                    emoji = new EmojiFromEmojidb();
                    break;
                case JSDELIVR:
                    emoji = new EmojiFromCdn(EmojiFromCdn.JSDELIVR, false, false);
                    break;
                case OPENMOJI:
                    emoji = new EmojiFromCdn(EmojiFromCdn.OPENMOJI, true, false);
                    break;
                case JOYPIXELS:
                    emoji = new EmojiFromCdn(EmojiFromCdn.JOYPIXELS, false, false);
                    break;
                case APPLE:
                    emoji = new EmojiFromCdn(EmojiFromCdn.APPLE, false, false);
                    break;
                case GOOGLE:
                    emoji = new EmojiFromCdn(EmojiFromCdn.GOOGLE, false, false);
                    break;
                case TWITTER:
                    emoji = new EmojiFromCdn(EmojiFromCdn.TWITTER, false, false);
                    break;
                case FACEBOOK:
                    emoji = new EmojiFromCdn(EmojiFromCdn.FACEBOOK, false, false);
                    break;
                case MESSENGER:
                    emoji = new EmojiFromCdn(EmojiFromCdn.MESSENGER, false, false);
                    break;
                case NOTO:
                    emoji = new EmojiFromCdn(EmojiFromCdn.NOTO, false, false, '_');
                    break;
                case EMOJICDN:
                    emoji = new EmojiFromCdn(EmojiFromCdn.EMOJICDN, false, true);
                    break;
                default:
                    return null;
            }
        }
        if (emoji instanceof EmojiFromGithub) {
            ((EmojiFromGithub) emoji).location = definition.location;
        } else if (emoji instanceof EmojiFromDiscord) {
            ((EmojiFromDiscord) emoji).animated = definition.animated;
        } else if (emoji instanceof EmojiFromCdn) {
            ((EmojiFromCdn) emoji).location = definition.location;
        }
        return emoji;
    }

    public static List<String> names() {
        return new ArrayList<>(NAMES);
    }
}
