#!/usr/bin/env python3
"""Build the "Discord Emojis" pack from the twemoji definitions.

Discord draws the standard emoji with the twemoji artwork and ships it as svg, not as a bitmap.
The names, keys and code points live in the twemoji packs the mod already generates, so this only
rewrites them with ``api: "svg"``: the entry then points at the vector file instead of the png.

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
USER_AGENT = "Emojiful-DiscordFetcher/1.0"


class EmojiError(Exception):
    """An error the user can act on, main prints it without a traceback."""


def read_twemoji(output):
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
            definitions[name] = {
                "group": definition.get("group"),
                "keys": definition.get("keys"),
                "api": "svg",
                "location": location,
            }
    return definitions


def write_pack(output, definitions):
    path = output / "packs" / TARGET_FOLDER / PACK_FILE
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(definitions, separators=(",", ":"), ensure_ascii=False) + "\n", encoding="utf-8")
    return path


def update_index(output, count):
    """Puts the pack right after the GTNH one, the browser shows the two discord sets together."""
    path = output / "packs/index.json"
    index = json.loads(path.read_text(encoding="utf-8")) if path.is_file() else {"packs": []}
    entry = {"name": PACK_LABEL, "file": TARGET_FOLDER + "-" + PACK_FILE, "resource": PACK_RESOURCE, "count": count}
    packs = [pack for pack in index.get("packs", []) if pack.get("resource") != PACK_RESOURCE]
    position = len(packs)
    for place, pack in enumerate(packs):
        if (pack.get("resource") or "").startswith("assets/emojiful/packs/gtnh/"):
            position = place + 1
    packs.insert(position, entry)
    index["packs"] = packs
    path.write_text(json.dumps(index, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return path


def check(definitions, workers=16):
    """Asks the cdn for every svg, so a code point that has no vector file is found before shipping."""

    def probe(item):
        name, definition = item
        url = SVG_URL % definition["location"]
        request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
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
        definitions = read_twemoji(args.output)
    except EmojiError as error:
        print("error: " + str(error))
        raise SystemExit(2)

    path = write_pack(args.output, definitions)
    index_path = update_index(args.output, len(definitions))
    print("wrote %d discord emojis to %s" % (len(definitions), path))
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
