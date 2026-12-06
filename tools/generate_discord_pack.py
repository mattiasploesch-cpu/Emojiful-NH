#!/usr/bin/env python3
"""Build the "Discord Emojis" pack from the twemoji definitions.

Discord draws the standard emoji with the twemoji artwork and ships it as svg, not as a bitmap.
The names, keys and code points live in the twemoji packs the mod already generates, so this only
rewrites them with ``api: "svg"``: the entry then points at the vector file instead of the png.

The generated packs are not the whole artwork: twemoji spells some of its files differently than
the emoji-datasource list (``23-20e3.svg`` for the keycap one, ``a9.svg`` for the copyright sign)
and draws a few combining forms the list does not know at all (regional indicators, tone swatches,
the gendered suit, the beard variants). Those are picked up here, so the pack really covers every
file the artwork ships. A form without a name in the list gets a name built from its code points.

The pack is written to ``assets/emojiful/packs/discord/standard.pack.json`` and gets an entry in the
pack browser index right after the GTNH pack. ``tools/generate_emojis.py`` keeps it, the folder is
listed in its ``HAND_WRITTEN`` map.

Usage:
    python3 tools/generate_discord_pack.py
    python3 tools/generate_discord_pack.py --check      # requests every svg url once
"""

import argparse
import json
import pathlib
import re
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor

DEFAULT_OUTPUT = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/emojiful"
SOURCE_FOLDER = "twemoji"
TARGET_FOLDER = "discord"
PACK_FILE = "standard.pack.json"
PACK_RESOURCE = "assets/emojiful/packs/" + TARGET_FOLDER + "/" + PACK_FILE
PACK_LABEL = "Discord Emojis"
SVG_URL = "https://cdn.jsdelivr.net/gh/twitter/twemoji@14.0.2/assets/svg/%s.svg"
ASSET_LIST_URL = "https://data.jsdelivr.com/v1/packages/gh/twitter/twemoji@14.0.2?structure=flat"
DATASOURCE_URL = "https://cdn.jsdelivr.net/npm/emoji-datasource@15.1.2/emoji.json"
USER_AGENT = "Emojiful-DiscordFetcher/1.0"
TONES = {"1f3fb": "tone2", "1f3fc": "tone3", "1f3fd": "tone4", "1f3fe": "tone5", "1f3ff": "tone6"}
GENDERS = {"2640": "woman", "2642": "man"}
REGIONAL_INDICATORS = {"%x" % (0x1F1E6 + i): chr(ord("a") + i) for i in range(26)}
# The artwork has a few combining parts the emoji list does not carry as emoji of their own.
COMPONENT_NAMES = {
    "1f3fb": "skin_tone_2",
    "1f3fc": "skin_tone_3",
    "1f3fd": "skin_tone_4",
    "1f3fe": "skin_tone_5",
    "1f3ff": "skin_tone_6",
    "1f9b0": "red_hair",
    "1f9b1": "curly_hair",
    "1f9b2": "bald",
    "1f9b3": "white_hair",
}
FALLBACK_GROUP = "Symbols"


class EmojiError(Exception):
    """An error the user can act on, main prints it without a traceback."""


def fetch_json(url):
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=180) as response:
        return json.load(response)


def normalize(location):
    """Both sides spell a code point with or without leading zeros and an optional fe0f."""
    parts = []
    for part in location.lower().split("-"):
        if part == "fe0f":
            continue
        parts.append(part.lstrip("0") or "0")
    return "-".join(parts)


def read_packs(output):
    """Every twemoji definition, in the order the packs list them.

    The style packs leave the emoji out that are already in the default pack (smile, heart, thumbsup
    and so on), so the default pack is the first source: without it the discord pack would miss the
    100 emojis people write the most.
    """
    default = output / "emoji/default.pack.json"
    source = output / "packs" / SOURCE_FOLDER
    files = sorted(source.glob("*.pack.json"))
    if not files:
        raise EmojiError("no twemoji packs found in %s, run tools/generate_emojis.py first" % source)
    definitions = {}
    for path in ([default] if default.is_file() else []) + files:
        for name, definition in json.loads(path.read_text(encoding="utf-8")).items():
            location = (definition.get("location") or "").strip()
            if not location:
                raise EmojiError("%s in %s has no code points" % (name, path.name))
            definitions[name] = entry(definition.get("group"), definition.get("keys"), location)
    return definitions


def entry(group, keys, location):
    return {"group": group, "keys": keys, "api": "svg", "location": location}


def asset_locations():
    """Every svg the artwork ships, so a file the pack generation skipped can be found."""
    locations = set()
    for item in fetch_json(ASSET_LIST_URL)["files"]:
        name = item["name"]
        if name.startswith("/assets/svg/") and name.endswith(".svg"):
            locations.add(name[len("/assets/svg/") : -len(".svg")].lower())
    return locations


def datasource_names():
    """Code points the emoji-datasource list knows, keyed by normalized code points."""
    names = {}
    for emoji in fetch_json(DATASOURCE_URL):
        location = normalize((emoji.get("unified") or "").replace("_", "-"))
        if location:
            names.setdefault(location, (emoji.get("short_name"), emoji.get("category")))
    return names


def generated_name(location, known_by_location):
    """A name for a form the emoji list does not carry.

    A combining form is named after its base, so ``1f574-1f3fb-200d-2640`` becomes
    ``man_in_suit_levitating_woman_tone2`` instead of hex soup, and a regional indicator becomes
    ``regional_indicator_a`` which is the name discord itself uses for it.
    """
    # The joiner carries no meaning of its own, and staying in it would end up in the name.
    parts = [part for part in location.split("-") if part not in ("fe0f", "200d")]
    if len(parts) == 1 and parts[0] in REGIONAL_INDICATORS:
        return "regional_indicator_" + REGIONAL_INDICATORS[parts[0]]
    if len(parts) == 1 and parts[0] in COMPONENT_NAMES:
        return COMPONENT_NAMES[parts[0]]
    tones = [TONES[part] for part in parts if part in TONES]
    genders = [GENDERS[part] for part in parts if part in GENDERS]
    body = [part for part in parts if part not in TONES and part not in GENDERS]
    # Every part keeps its own name, so a combination stays readable and cannot collide with the base.
    name = "_".join(known_by_location.get(part) or COMPONENT_NAMES.get(part) or part for part in body)
    if genders:
        name += "_" + genders[0]
    if tones:
        name += "_" + tones[0]
    return name


def fill_gaps(definitions, locations, names, known_by_location):
    """Adds every artwork file the generated packs do not cover yet."""
    used_names = set(definitions)
    used_locations = {definition["location"] for definition in definitions.values()}
    added = 0
    for location in sorted(locations - used_locations):
        listed = names.get(normalize(location), (None, None))
        name = listed[0] or generated_name(location, known_by_location)
        name = re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_") or "emoji_" + location
        original = name
        suffix = 2
        while name in used_names:
            name = original + "_" + str(suffix)
            suffix += 1
        definitions[name] = entry(listed[1] or FALLBACK_GROUP, [":" + name + ":"], location)
        used_names.add(name)
        added += 1
    return added


def write_pack(output, definitions):
    path = output / "packs" / TARGET_FOLDER / PACK_FILE
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(definitions, separators=(",", ":"), ensure_ascii=False) + "\n", encoding="utf-8")
    return path


def update_index(output, count):
    """Puts the pack right after the GTNH one, the browser shows the two discord sets together."""
    path = output / "packs/index.json"
    index = json.loads(path.read_text(encoding="utf-8")) if path.is_file() else {"packs": []}
    entry_point = {"name": PACK_LABEL, "file": TARGET_FOLDER + "-" + PACK_FILE, "resource": PACK_RESOURCE, "count": count}
    packs = [pack for pack in index.get("packs", []) if pack.get("resource") != PACK_RESOURCE]
    position = len(packs)
    for place, pack in enumerate(packs):
        if (pack.get("resource") or "").startswith("assets/emojiful/packs/gtnh/"):
            position = place + 1
    packs.insert(position, entry_point)
    index["packs"] = packs
    path.write_text(json.dumps(index, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return path


def check(definitions, workers=16):
    """Asks the cdn for every svg, so a code point that has no vector file is found before shipping."""

    def probe(item):
        name, definition = item
        request = urllib.request.Request(SVG_URL % definition["location"], headers={"User-Agent": USER_AGENT})
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                content_type = response.headers.get("Content-Type", "")
                response.read(64)
        except urllib.error.HTTPError as error:
            return name, "HTTP %d" % error.code
        except Exception as error:  # noqa: BLE001 - a single broken emoji must not stop the report
            return name, str(error)
        if "svg" not in content_type:
            return name, "served as " + content_type
        return None

    failures = []
    with ThreadPoolExecutor(max_workers=workers) as pool:
        for result in pool.map(probe, definitions.items()):
            if result:
                failures.append(result)
    return failures


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--output", type=pathlib.Path, default=DEFAULT_OUTPUT, help="the assets/emojiful folder")
    parser.add_argument("--check", action="store_true", help="request every svg url once and report broken ones")
    args = parser.parse_args()

    try:
        definitions = read_packs(args.output)
        names = datasource_names()
        # Single code points are what a combining form is built from. Only those may be used as a base
        # name: a variant like 1f574-1f3ff carries the tone in its name and would poison every form
        # that is built from the plain code point.
        known_by_location = {location: name for location, (name, _) in names.items() if "-" not in location}
        known_by_location.update(
            {
                definition["location"]: name
                for name, definition in definitions.items()
                if "-" not in definition["location"]
            }
        )
        added = fill_gaps(definitions, asset_locations(), names, known_by_location)
    except EmojiError as error:
        print("error: " + str(error))
        raise SystemExit(2)

    path = write_pack(args.output, definitions)
    index_path = update_index(args.output, len(definitions))
    print("wrote %d discord emojis to %s (%d added beyond the generated packs)" % (len(definitions), path, added))
    print("updated %s" % index_path)

    if args.check:
        failures = check(definitions)
        print("checked %d svg urls, %d failures" % (len(definitions), len(failures)))
        for name, reason in failures[:40]:
            print("  %-40s %s" % (name, reason))
        if failures:
            raise SystemExit(1)


if __name__ == "__main__":
    main()
