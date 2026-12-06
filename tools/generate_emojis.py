#!/usr/bin/env python3
"""Generate the emoji definitions that ship with the mod.

Two things are written:

* ``assets/emojiful/emoji/default.pack.json`` holds the 100 emojis every player gets.
* ``assets/emojiful/packs/<style>/<category>.pack.json`` holds the rest, split by style and
  category. They are not loaded from the jar, the pack browser copies the one that gets
  clicked into ``config/emojiful/packs`` and reloads the emojis.

A pack is a single json file that maps an emoji name to its definition:

    {"thumbsup": {"group": "People & Body", "keys": [":thumbsup:"], "api": "apple"}}

The names and categories come from the emoji-datasource list, the images from the per
style asset folders on jsDelivr. A definition only stores the file name of the image, the
mod builds the full url from it, so the packs stay small.

Skin tones of an emoji become their own entries (``thumbsup_tone2`` ... ``thumbsup_tone6``)
so a style pack covers everything that style really ships.

Usage:
    python3 tools/generate_emojis.py               # default pack and every style pack
    python3 tools/generate_emojis.py --clean       # drop old generated packs first
"""

import argparse
import json
import pathlib
import re
import urllib.request

DATASOURCE_URL = "https://cdn.jsdelivr.net/npm/emoji-datasource@15.1.2/emoji.json"
JSDELIVR_LIST_URL = "https://data.jsdelivr.com/v1/packages/%s?structure=flat"
GITHUB_TREE_URL = "https://api.github.com/repos/%s/git/trees/%s?recursive=1"
STYLES = [
    {
        "slug": "twemoji",
        "api": "jsdelivr",
        "listing": JSDELIVR_LIST_URL % "gh/twitter/twemoji@14.0.2",
        "prefixes": ["/assets/72x72/"],
    },
    {
        "slug": "apple",
        "api": "apple",
        "listing": JSDELIVR_LIST_URL % "npm/emoji-datasource-apple@15.1.2",
        "prefixes": ["/img/apple/64/"],
    },
    {
        "slug": "google",
        "api": "google",
        "listing": JSDELIVR_LIST_URL % "npm/emoji-datasource-google@15.1.2",
        "prefixes": ["/img/google/64/"],
    },
    {
        "slug": "twitter",
        "api": "twitter",
        "listing": JSDELIVR_LIST_URL % "npm/emoji-datasource-twitter@15.1.2",
        "prefixes": ["/img/twitter/64/"],
    },
    {
        "slug": "facebook",
        "api": "facebook",
        "listing": JSDELIVR_LIST_URL % "npm/emoji-datasource-facebook@15.1.2",
        "prefixes": ["/img/facebook/64/"],
    },
    {
        "slug": "messenger",
        "api": "messenger",
        "listing": JSDELIVR_LIST_URL % "npm/emoji-datasource-messenger@4.1.0",
        "prefixes": ["/img/messenger/64/"],
    },
    {
        "slug": "openmoji",
        "api": "openmoji",
        "listing": GITHUB_TREE_URL % ("hfg-gmuend/openmoji", "master"),
        "prefixes": ["color/72x72/"],
    },
    {
        "slug": "noto",
        "api": "noto",
        "listing": GITHUB_TREE_URL % ("googlefonts/noto-emoji", "main"),
        "prefixes": ["2D/png/128/emoji_u"],
    },
]
# Packs that are not generated from the emoji-datasource list and have to survive a regeneration:
# the GTNH discord set comes from tools/fetch_discord_emojis.py, the standard discord set from
# tools/generate_discord_pack.py. The value is the name the pack browser shows.
HAND_WRITTEN = {"gtnh": "GTNH Emojis", "discord": "Discord Emojis"}
DEFAULT_OUTPUT = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/emojiful"
DEFAULT_LIMIT = 100
MAX_EXTRA_KEYS = 2
SKIPPED_CATEGORIES = {"Component", "Skin Tone"}
TONE_ORDER = ["1F3FB", "1F3FC", "1F3FD", "1F3FE", "1F3FF"]
CURATED = [
    "grinning", "smiley", "smile", "grin", "laughing", "sweat_smile", "joy", "rofl",
    "slightly_smiling_face", "upside_down_face", "wink", "blush", "innocent", "heart_eyes",
    "star_struck", "kissing_heart", "kissing", "relaxed", "stuck_out_tongue", "yum",
    "money_mouth_face", "hugs", "shushing_face", "thinking", "zipper_mouth_face", "neutral_face",
    "expressionless", "no_mouth", "smirk", "unamused", "roll_eyes", "grimacing", "relieved",
    "pensive", "sleepy", "sleeping", "mask", "nauseated_face", "sneezing_face", "hot_face",
    "cold_face", "woozy_face", "dizzy_face", "exploding_head", "partying_face", "sunglasses",
    "nerd_face", "confused", "worried", "frowning_face", "open_mouth", "hushed", "astonished",
    "flushed", "pleading_face", "frowning", "anguished", "fearful", "cold_sweat",
    "disappointed_relieved", "cry", "sob", "scream", "confounded", "persevere", "disappointed",
    "sweat", "weary", "tired_face", "yawning_face", "triumph", "rage", "angry", "heart",
    "orange_heart", "yellow_heart", "green_heart", "blue_heart", "purple_heart", "black_heart",
    "broken_heart", "thumbsup", "thumbsdown", "ok_hand", "clap", "wave", "pray", "muscle",
    "eyes", "fire", "sparkles", "tada", "100", "rocket", "star", "sunny", "rainbow",
    "warning", "x", "white_check_mark", "zap", "boom", "skull", "ghost", "alien",
]


def fetch(url):
    request = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 emojiful-generator"})
    with urllib.request.urlopen(request, timeout=180) as response:
        return json.load(response)


def normalize_code_points(name):
    """Every style spells the same emoji a bit differently, this key ignores that."""
    parts = [part for part in name.lower().replace("_", "-").split("-") if part and part != "fe0f"]
    return "-".join(parts)


def load_assets(style):
    """File names of one style, mapped by normalized code points."""
    payload = fetch(style["listing"])
    paths = [file["name"] for file in payload["files"]] if "files" in payload else [
        entry["path"] for entry in payload["tree"]
    ]
    assets = {}
    for path in paths:
        if not path.endswith(".png"):
            continue
        base = None
        for prefix in style["prefixes"]:
            if path.startswith(prefix):
                base = path[len(prefix) : -len(".png")]
                break
        if not base or "/" in base:
            continue
        assets.setdefault(normalize_code_points(base), base.lower())
    return assets


def sort_key(item):
    return item["category"], item["order"], item["aliases"][0], item["tone"] or ""


def collect_style(entries, assets):
    """Every (category, aliases, asset) of one style, skin tones included."""
    picked = []
    for entry in entries:
        category = entry.get("category") or "General"
        if category in SKIPPED_CATEGORIES:
            continue
        aliases = [alias for alias in (entry.get("short_names") or []) if alias]
        if not aliases:
            continue
        order = entry.get("sort_order") or 0
        unified = entry.get("unified") or ""
        if unified:
            asset = assets.get(normalize_code_points(unified))
            if asset is not None:
                picked.append(
                    {"category": category, "order": order, "aliases": aliases, "location": asset, "tone": None}
                )
        for tone, variation in (entry.get("skin_variations") or {}).items():
            unified = (variation or {}).get("unified") or ""
            if not unified:
                continue
            asset = assets.get(normalize_code_points(unified))
            if asset is None:
                continue
            picked.append(
                {
                    "category": category,
                    "order": order,
                    "aliases": aliases,
                    "location": asset,
                    "tone": tone.upper(),
                }
            )
    picked.sort(key=sort_key)
    return picked


def tone_name(tone):
    index = TONE_ORDER.index(tone) + 2 if tone in TONE_ORDER else 0
    return "tone" + str(index) if index else tone.lower()


def safe_file_name(name):
    cleaned = re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_")
    return cleaned or "misc"


def pretty(name):
    return " ".join(word.capitalize() for word in safe_file_name(name).split("_"))


def build_default(style_entries, api):
    """The 100 emojis that are always there, taken from the first style."""
    by_alias = {}
    for item in style_entries:
        if item["tone"] is not None:
            continue
        for alias in item["aliases"]:
            by_alias.setdefault(alias, item)
    pack = {}
    assets = set()
    for name in CURATED:
        if len(pack) >= DEFAULT_LIMIT:
            break
        item = by_alias.get(name)
        if item is None or item["location"] in assets:
            continue
        keys = [":" + name + ":"]
        for alias in item["aliases"]:
            if alias != name and len(keys) <= MAX_EXTRA_KEYS:
                keys.append(":" + alias + ":")
        pack[name] = {"group": item["category"], "keys": keys, "api": api, "location": item["location"]}
        assets.add(item["location"])
    for item in style_entries:
        if len(pack) >= DEFAULT_LIMIT:
            break
        if item["tone"] is not None or item["location"] in assets or item["aliases"][0] in pack:
            continue
        alias = item["aliases"][0]
        pack[alias] = {"group": item["category"], "keys": [":" + alias + ":"], "api": api, "location": item["location"]}
        assets.add(item["location"])
    return pack, assets


def pick_name(item, slug, used):
    base = item["aliases"][0]
    if item["tone"] is not None:
        base += "_" + tone_name(item["tone"])
    name = base
    if name in used:
        name = base + "_" + slug
    counter = 2
    while name in used:
        name = base + "_" + slug + str(counter)
        counter += 1
    return name


def pick_keys(item, name, used):
    keys = [":" + name + ":"]
    if item["tone"] is None and name in item["aliases"]:
        for alias in item["aliases"]:
            if alias != name and alias not in used and len(keys) <= MAX_EXTRA_KEYS:
                keys.append(":" + alias + ":")
    return keys


def hand_written_packs(packs_dir):
    """Index entries of the packs that are written by hand instead of generated."""
    packs = []
    for folder, label in sorted(HAND_WRITTEN.items()):
        files = sorted((packs_dir / folder).glob("*.pack.json"))
        for path in files:
            category = path.name[: -len(".pack.json")]
            # A folder that holds one pack is named after its label, a split one keeps the category.
            name = label if len(files) == 1 else label + " | " + pretty(category)
            packs.append(
                {
                    "name": name,
                    "file": folder + "-" + path.name,
                    "resource": "assets/emojiful/packs/" + folder + "/" + path.name,
                    "count": len(json.loads(path.read_text(encoding="utf-8"))),
                }
            )
    return packs


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=pathlib.Path, default=DEFAULT_OUTPUT, help="the assets/emojiful folder")
    parser.add_argument("--source", default=DATASOURCE_URL, help="emoji list to read")
    parser.add_argument("--clean", action="store_true", help="delete previously generated packs first")
    args = parser.parse_args()

    entries = fetch(args.source)
    emoji_dir = args.output / "emoji"
    packs_dir = args.output / "packs"
    emoji_dir.mkdir(parents=True, exist_ok=True)
    packs_dir.mkdir(parents=True, exist_ok=True)
    if args.clean:
        stale = list(emoji_dir.glob("*.pack.json")) + list(emoji_dir.glob("*/*.pack.json"))
        stale += list(packs_dir.glob("*.pack.json")) + list(packs_dir.glob("*/*.pack.json"))
        for path in [path for path in stale if path.parent.name not in HAND_WRITTEN]:
            path.unlink()
        for empty in list(emoji_dir.glob("*/")) + list(packs_dir.glob("*/")):
            if not any(empty.iterdir()) and empty.name not in HAND_WRITTEN:
                empty.rmdir()

    style_entries = []
    for style in STYLES:
        assets = load_assets(style)
        style_entries.append((style, collect_style(entries, assets)))
        print("%-10s %5d images" % (style["slug"], len(assets)))

    default_pack, default_assets = build_default(style_entries[0][1], STYLES[0]["api"])
    (emoji_dir / "default.pack.json").write_text(
        json.dumps(default_pack, indent=2, ensure_ascii=False) + "\n", encoding="utf-8"
    )
    used = set(default_pack)
    for definition in default_pack.values():
        used.update(key[1:-1] for key in definition["keys"])
    print("default    %5d definitions" % len(default_pack))

    index = hand_written_packs(packs_dir)
    total = len(default_pack) + sum(pack["count"] for pack in index)
    for position, (style, items) in enumerate(style_entries):
        by_category = {}
        for item in items:
            if position == 0 and item["location"] in default_assets:
                continue
            name = pick_name(item, style["slug"], used)
            keys = pick_keys(item, name, used)
            used.add(name)
            used.update(key[1:-1] for key in keys)
            by_category.setdefault(item["category"], {})[name] = {
                "group": item["category"],
                "keys": keys,
                "api": style["api"],
                "location": item["location"],
            }
        style_dir = packs_dir / style["slug"]
        style_dir.mkdir(parents=True, exist_ok=True)
        count = 0
        for category, pack in sorted(by_category.items()):
            file_name = safe_file_name(category) + ".pack.json"
            (style_dir / file_name).write_text(
                json.dumps(pack, separators=(",", ":"), ensure_ascii=False) + "\n", encoding="utf-8"
            )
            index.append(
                {
                    "name": pretty(style["slug"]) + " | " + category,
                    "file": style["slug"] + "-" + file_name,
                    "resource": "assets/emojiful/packs/" + style["slug"] + "/" + file_name,
                    "count": len(pack),
                }
            )
            count += len(pack)
        print("%-10s %5d definitions in %d packs" % (style["slug"], count, len(by_category)))
        total += count

    (packs_dir / "index.json").write_text(
        json.dumps({"packs": index}, indent=2, ensure_ascii=False) + "\n", encoding="utf-8"
    )
    print("wrote %d emoji definitions, %d packs in the browser index" % (total, len(index)))


if __name__ == "__main__":
    main()
