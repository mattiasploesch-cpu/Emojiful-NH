package com.gtnewhorizons.emojiful.api;

import java.util.Locale;

public class EmojiFromCdn extends Emoji {

    public static final String JSDELIVR = "https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/72x72/%s.png";
    /**
     * The same artwork as JSDELIVR, but as the vector file discord itself draws.
     */
    public static final String TWEMOJI_SVG = "https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/%s.svg";
    public static final String OPENMOJI = "https://cdn.jsdelivr.net/gh/hfg-gmuend/openmoji@15.1.0/color/72x72/%s.png";
    public static final String JOYPIXELS = "https://cdn.jsdelivr.net/joypixels/assets/8.0/png/unicode/64/%s.png";
    public static final String APPLE = "https://cdn.jsdelivr.net/npm/emoji-datasource-apple@15.1.2/img/apple/64/%s.png";
    public static final String GOOGLE = "https://cdn.jsdelivr.net/npm/emoji-datasource-google@15.1.2/img/google/64/%s.png";
    public static final String TWITTER = "https://cdn.jsdelivr.net/npm/emoji-datasource-twitter@15.1.2/img/twitter/64/%s.png";
    public static final String FACEBOOK = "https://cdn.jsdelivr.net/npm/emoji-datasource-facebook@15.1.2/img/facebook/64/%s.png";
    public static final String MESSENGER = "https://cdn.jsdelivr.net/npm/emoji-datasource-messenger@4.1.0/img/messenger/64/%s.png";
    public static final String NOTO = "https://cdn.jsdelivr.net/gh/googlefonts/noto-emoji@main/2D/png/128/emoji_u%s.png";
    public static final String EMOJICDN = "https://emojicdn.elk.sh/%s?style=apple";

    public String location;

    private final String template;
    private final boolean uppercase;
    private final boolean codepoints;
    private final char separator;

    public EmojiFromCdn(String template, boolean uppercase, boolean codepoints) {
        this(template, uppercase, codepoints, '-');
    }

    /**
     * @param separator the character between the code points of the file name, Noto uses an underscore
     */
    public EmojiFromCdn(String template, boolean uppercase, boolean codepoints, char separator) {
        this.template = template;
        this.uppercase = uppercase;
        this.codepoints = codepoints;
        this.separator = separator;
    }

    @Override
    public String getUrl() {
        if (url != null && !url.trim().isEmpty()) {
            return url.trim();
        }
        String source = location == null || location.trim().isEmpty() ? name : location.trim();
        if (codepoints) {
            source = toCharacters(source);
        } else if (uppercase) {
            source = source.toUpperCase(Locale.ROOT);
        } else if (separator != '-') {
            source = source.toLowerCase(Locale.ROOT).replace('-', separator);
        }
        return String.format(template, source);
    }

    private static String toCharacters(String codepoints) {
        StringBuilder characters = new StringBuilder();
        for (String codepoint : codepoints.split("-")) {
            try {
                characters.appendCodePoint(Integer.parseInt(codepoint.trim(), 16));
            } catch (NumberFormatException e) {
                return codepoints;
            }
        }
        return characters.toString();
    }
}
