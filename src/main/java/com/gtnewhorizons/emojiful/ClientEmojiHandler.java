package com.gtnewhorizons.emojiful;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.JarURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import net.minecraft.client.Minecraft;

import org.apache.commons.io.IOUtils;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.gtnewhorizons.emojiful.api.Emoji;
import com.gtnewhorizons.emojiful.api.EmojiCache;
import com.gtnewhorizons.emojiful.api.EmojiCategory;
import com.gtnewhorizons.emojiful.api.EmojiDefinition;
import com.gtnewhorizons.emojiful.api.EmojiProvider;
import com.gtnewhorizons.emojiful.client.EmojiFavorites;
import com.gtnewhorizons.emojiful.render.EmojiRenderer;
import com.gtnewhorizons.emojiful.util.ProfanityFilter;

public class ClientEmojiHandler {

    public static final String DEFAULT_GROUP = "General";
    public static final String DEFINITIONS_DIR = "assets/" + Constants.MOD_ID + "/emoji";
    public static final List<EmojiCategory> CATEGORIES = new ArrayList<>();
    public static final List<Emoji> SERVER_EMOJIS = new ArrayList<>();

    private static final String DEFINITIONS_SUFFIX = ".json";
    private static final String PACK_SUFFIX = ".pack.json";
    private static final String PACKS_DIR = "config/emojiful/packs";
    private static final TypeToken<Map<String, EmojiDefinition>> PACK_TYPE = new TypeToken<Map<String, EmojiDefinition>>() {};
    private static final Set<String> NAMES = new HashSet<>();
    private static final Map<String, Integer> SKIP_REASONS = new LinkedHashMap<>();
    private static final int PRELOAD_LIMIT = 64;
    private static final List<EmojiCategory> SERVER_CATEGORIES = new ArrayList<>();
    private static List<EmojiDefinition> SERVER_DEFINITIONS = new ArrayList<>();
    private static int RESOURCEPACK_COUNT;
    private static int SKIPPED_COUNT;

    public static void setup() {
        if (EmojifulConfig.getProfanityFilter()) {
            ProfanityFilter.loadConfigs();
        }
        EmojiFavorites.load();
        loadFromResourcePacks();
        indexEmojis();
        logSummary();
        preload(Constants.EMOJI_LIST, PRELOAD_LIMIT);
    }

    /**
     * Only the first few emojis are loaded up front, everything else is streamed in when it is drawn for the first
     * time. With thousands of emojis in the packs this keeps the start of the game responsive.
     */
    private static void preload(List<Emoji> emojis, int limit) {
        int count = Math.min(limit, emojis.size());
        for (int i = 0; i < count; ++i) {
            emojis.get(i).checkLoad();
        }
    }

    public static void indexEmojis() {
        sortEmojis();
        EmojiRenderer.rebuildIndex();
    }

    private static void sortEmojis() {
        Comparator<Emoji> byName = Comparator.comparing(emoji -> lower(emoji.name));
        Constants.EMOJI_LIST.sort(Comparator.comparing((Emoji emoji) -> lower(emoji.group)).thenComparing(byName));
        for (List<Emoji> emojis : Constants.EMOJI_MAP.values()) {
            emojis.sort(byName);
        }
        CATEGORIES.sort(Comparator.comparing(category -> lower(category.name())));
    }

    private static String lower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    public static void loadFromResourcePacks() {
        if (!EmojifulConfig.loadResourcepack()) {
            return;
        }
        int loaded = Constants.EMOJI_LIST.size();
        Map<String, String> files = readDefinitionFiles();
        Gson gson = new Gson();
        int packs = 0;
        for (Map.Entry<String, String> file : files.entrySet()) {
            String name = file.getKey();
            try {
                if (name.toLowerCase(Locale.ROOT).endsWith(PACK_SUFFIX)) {
                    ++packs;
                    int before = Constants.EMOJI_LIST.size();
                    SKIP_REASONS.clear();
                    addPack(gson, file.getValue());
                    // One line per pack, so a pack that was added in the browser but shows nothing tells why.
                    logPack(name, Constants.EMOJI_LIST.size() - before);
                } else {
                    addDefinitions(
                            new EmojiDefinition[] { gson.fromJson(file.getValue(), EmojiDefinition.class) },
                            false);
                }
            } catch (Exception e) {
                Constants.LOG.error("Could not read the emoji definition " + name, e);
            }
        }
        RESOURCEPACK_COUNT = Constants.EMOJI_LIST.size() - loaded;
        if (files.isEmpty()) {
            Constants.LOG.info(
                    "No emoji definitions found, add a pack or a json file per emoji to " + DEFINITIONS_DIR
                            + " to create emojis");
        } else {
            Constants.LOG.info(
                    "Loaded " + RESOURCEPACK_COUNT
                            + " emojis from "
                            + files.size()
                            + " definition files and "
                            + packs
                            + " packs");
        }
    }

    /**
     * A pack maps every emoji name to its definition, so one file can hold thousands of emojis.
     */
    private static void addPack(Gson gson, String json) {
        Map<String, EmojiDefinition> pack = gson.fromJson(json, PACK_TYPE.getType());
        if (pack == null || pack.isEmpty()) {
            return;
        }
        List<EmojiDefinition> definitions = new ArrayList<>(pack.size());
        for (Map.Entry<String, EmojiDefinition> entry : pack.entrySet()) {
            EmojiDefinition definition = entry.getValue();
            if (definition == null) {
                continue;
            }
            if (definition.name == null || definition.name.trim().isEmpty()) {
                definition.name = entry.getKey();
            }
            definitions.add(definition);
        }
        addDefinitions(definitions.toArray(new EmojiDefinition[0]), false);
    }

    private static Map<String, String> readDefinitionFiles() {
        Map<String, String> files = new LinkedHashMap<>();
        try {
            Enumeration<URL> roots = ClientEmojiHandler.class.getClassLoader().getResources(DEFINITIONS_DIR);
            while (roots.hasMoreElements()) {
                URL root = roots.nextElement();
                try {
                    if ("jar".equals(root.getProtocol())) {
                        readFromJar(root, files);
                    } else if ("file".equals(root.getProtocol())) {
                        readFromDirectory(new File(root.toURI()), files);
                    }
                } catch (Exception e) {
                    Constants.LOG.warn("Could not read the emoji definitions at " + root, e);
                }
            }
        } catch (IOException e) {
            Constants.LOG.warn("Could not look up the emoji definitions", e);
        }
        readConfigPacks(files);
        return files;
    }

    private static void readConfigPacks(Map<String, String> files) {
        File directory = new File(Minecraft.getMinecraft().mcDataDir, PACKS_DIR);
        File[] children = directory.listFiles();
        if (children == null) {
            return;
        }
        Arrays.sort(children);
        for (File child : children) {
            String name = child.getName();
            if (!child.isFile() || !name.toLowerCase(Locale.ROOT).endsWith(PACK_SUFFIX)) {
                continue;
            }
            try (InputStream stream = new FileInputStream(child)) {
                files.put(PACKS_DIR + "/" + name, IOUtils.toString(stream, "UTF-8"));
            } catch (IOException e) {
                Constants.LOG.warn("Could not read the emoji pack " + child, e);
            }
        }
    }

    private static void readFromJar(URL root, Map<String, String> files) throws IOException {
        JarURLConnection connection = (JarURLConnection) root.openConnection();
        connection.setUseCaches(false);
        String prefix = connection.getEntryName();
        try (JarFile jar = connection.getJarFile()) {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!name.startsWith(prefix + "/") || !name.toLowerCase(Locale.ROOT).endsWith(DEFINITIONS_SUFFIX)) {
                    continue;
                }
                String key = name.substring(prefix.length() + 1);
                if (files.containsKey(key)) {
                    continue;
                }
                try (InputStream stream = jar.getInputStream(entry)) {
                    files.put(key, IOUtils.toString(stream, "UTF-8"));
                }
            }
        }
    }

    private static void readFromDirectory(File directory, Map<String, String> files) throws IOException {
        readFromDirectory(directory, directory, files);
    }

    private static void readFromDirectory(File root, File directory, Map<String, String> files) throws IOException {
        File[] children = directory.listFiles();
        if (children == null) {
            return;
        }
        Arrays.sort(children);
        String rootPath = root.getAbsolutePath();
        for (File child : children) {
            if (child.isDirectory()) {
                readFromDirectory(root, child, files);
                continue;
            }
            if (!child.getName().toLowerCase(Locale.ROOT).endsWith(DEFINITIONS_SUFFIX)) {
                continue;
            }
            // The style folders hold files with the same name, so the key keeps the relative path.
            String key = child.getAbsolutePath().substring(rootPath.length() + 1).replace('\\', '/');
            if (files.containsKey(key)) {
                continue;
            }
            try (InputStream stream = new FileInputStream(child)) {
                files.put(key, IOUtils.toString(stream, "UTF-8"));
            }
        }
    }

    public static void addServerEmojis(List<EmojiDefinition> definitions) {
        removeServerEmojis();
        SERVER_DEFINITIONS = new ArrayList<>(definitions);
        addDefinitions(definitions.toArray(new EmojiDefinition[0]), true);
        indexEmojis();
        preload(SERVER_EMOJIS, Integer.MAX_VALUE);
        Constants.LOG.info("Loaded " + SERVER_EMOJIS.size() + " emojis from the server");
    }

    public static void clearServerEmojis() {
        removeServerEmojis();
        SERVER_DEFINITIONS = new ArrayList<>();
        indexEmojis();
    }

    public static void reload() {
        reload(null);
    }

    public static void reload(List<EmojiDefinition> serverDefinitions) {
        resetEmojis();
        if (EmojifulConfig.getProfanityFilter()) {
            ProfanityFilter.loadConfigs(true);
        }
        List<EmojiDefinition> definitions = serverDefinitions == null ? SERVER_DEFINITIONS : serverDefinitions;
        loadFromResourcePacks();
        if (definitions.isEmpty()) {
            indexEmojis();
        } else {
            addServerEmojis(definitions);
        }
        logSummary();
    }

    private static void resetEmojis() {
        Constants.EMOJI_LIST.clear();
        Constants.EMOJI_MAP.clear();
        NAMES.clear();
        CATEGORIES.clear();
        SERVER_EMOJIS.clear();
        SERVER_CATEGORIES.clear();
        RESOURCEPACK_COUNT = 0;
        SKIPPED_COUNT = 0;
        SKIP_REASONS.clear();
    }

    private static void skip(String reason, String message) {
        ++SKIPPED_COUNT;
        SKIP_REASONS.merge(reason, 1, Integer::sum);
        if (EmojifulConfig.logSkippedEmojis()) {
            Constants.LOG.warn(message);
        }
    }

    private static void logPack(String file, int added) {
        if (SKIP_REASONS.isEmpty()) {
            Constants.LOG.info("Emoji pack " + file + " added " + added + " emojis");
            return;
        }
        StringBuilder reasons = new StringBuilder();
        for (Map.Entry<String, Integer> entry : SKIP_REASONS.entrySet()) {
            if (reasons.length() > 0) {
                reasons.append(", ");
            }
            reasons.append(entry.getValue()).append(' ').append(entry.getKey());
        }
        Constants.LOG.info("Emoji pack " + file + " added " + added + " emojis, skipped " + reasons.toString());
        SKIP_REASONS.clear();
    }

    public static void logSummary() {
        Constants.LOG.info(
                "Emojiful loaded {} emojis in {} categories; resource packs: {}, server: {}, profanity filter: {}, skipped: {}",
                Constants.EMOJI_LIST.size(),
                CATEGORIES.size(),
                EmojifulConfig.loadResourcepack() ? RESOURCEPACK_COUNT + " emojis" : "disabled",
                EmojifulConfig.loadDatapack() ? SERVER_EMOJIS.size() + " emojis" : "disabled",
                ProfanityFilter.describe(),
                SKIPPED_COUNT);
    }

    private static void addDefinitions(EmojiDefinition[] definitions, boolean worldBased) {
        if (definitions == null) {
            return;
        }
        for (EmojiDefinition definition : definitions) {
            if (definition == null) {
                skip("empty", "Skipping an empty emoji definition");
                continue;
            }
            if (definition.name == null) {
                skip("without a name", "Skipping an emoji definition without a name");
                continue;
            }
            definition.normalize();
            List<String> keys = definition.resolveKeys();
            if (keys.isEmpty()) {
                skip("without a key", "Skipping the emoji " + definition.name + ", it needs at least one key");
                continue;
            }
            if (!NAMES.add(definition.name)) {
                skip("duplicate", "Skipping the emoji " + definition.name + ", it is defined more than once");
                continue;
            }
            Emoji emoji = EmojiProvider.create(definition);
            if (emoji == null) {
                skip(
                        "unknown api " + definition.api,
                        "Skipping the emoji " + definition.name
                                + ", unknown api "
                                + definition.api
                                + ", available are "
                                + String.join(", ", EmojiProvider.names()));
                continue;
            }
            emoji.name = definition.name;
            emoji.group = definition.group == null || definition.group.trim().isEmpty() ? DEFAULT_GROUP
                    : definition.group.trim();
            emoji.keys.addAll(keys);
            emoji.url = definition.url;
            emoji.path = worldBased && definition.path != null
                    && !Emoji.RESOURCE_PATH.matcher(definition.path).matches() ? null : definition.path;
            emoji.cacheDirectory = worldBased ? EmojiCache.worldDirectory() : EmojiCache.globalDirectory();
            if (!emoji.hasSource()) {
                skip(
                        "without a source",
                        "Skipping the emoji " + definition.name + ", it needs a url, a path or an api");
                continue;
            }
            Constants.EMOJI_LIST.add(emoji);
            Constants.EMOJI_MAP.computeIfAbsent(emoji.group, name -> new ArrayList<>()).add(emoji);
            addCategory(emoji.group, worldBased);
            if (worldBased) {
                SERVER_EMOJIS.add(emoji);
            }
        }
    }

    private static void addCategory(String name, boolean worldBased) {
        for (EmojiCategory category : CATEGORIES) {
            if (category.name().equals(name)) {
                return;
            }
        }
        EmojiCategory category = new EmojiCategory(name);
        if (worldBased) {
            // Categories coming from the server are shown first, like the original Emojiful does.
            CATEGORIES.add(0, category);
            SERVER_CATEGORIES.add(category);
        } else {
            CATEGORIES.add(category);
        }
    }

    private static void removeServerEmojis() {
        if (SERVER_EMOJIS.isEmpty()) {
            return;
        }
        for (Emoji emoji : SERVER_EMOJIS) {
            NAMES.remove(emoji.name);
            Constants.EMOJI_LIST.remove(emoji);
            for (List<Emoji> emojis : Constants.EMOJI_MAP.values()) {
                emojis.remove(emoji);
            }
        }
        SERVER_EMOJIS.clear();
        Constants.EMOJI_MAP.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        CATEGORIES.removeIf(
                category -> SERVER_CATEGORIES.contains(category) && !Constants.EMOJI_MAP.containsKey(category.name()));
        SERVER_CATEGORIES.clear();
    }
}
