#!/usr/bin/env python3
"""Write the GTNH discord emoji pack from a discord server.

Discord does not hand out the emoji list of a server to anonymous clients
(``GET /guilds/{id}/emojis`` answers 401 without a token), so this helper takes a bot token
that is a member of the server and writes the pack the mod ships:

* ``assets/emojiful/packs/gtnh/discord.pack.json`` holds one entry per server emoji. Static
  emojis get the png of the cdn, animated ones the gif, and the pack marks them with
  ``"animated": true`` so the mod splits the frames and plays them in the chat.
* ``assets/emojiful/packs/index.json`` gets the emoji count of that pack refreshed.

The server name of an emoji is the key people type (``:name:``), the definition name gets a
``gtnh_`` prefix so it cannot collide with the standard emoji packs.

Usage:
    DISCORD_TOKEN=... python3 tools/fetch_discord_emojis.py
    DISCORD_TOKEN=... python3 tools/fetch_discord_emojis.py --check
    python3 tools/fetch_discord_emojis.py --token ... --guild 181078474394566657
"""

import argparse
import json
import os
import pathlib
import re
import time
import urllib.error
import urllib.request

GTNH_GUILD = "181078474394566657"
API = "https://discord.com/api/v10"
CDN = "https://cdn.discordapp.com/emojis/"
USER_AGENT = "Mozilla/5.0 emojiful-generator"
DEFAULT_OUTPUT = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/emojiful"
PACK_PATH = pathlib.Path("packs/gtnh/discord.pack.json")
PACK_RESOURCE = "assets/emojiful/packs/gtnh/discord.pack.json"
PACK_LABEL = "GTNH | Discord"
RETRIES = 3


def request(url, token=None):
    headers = {"User-Agent": USER_AGENT}
    if token:
        headers["Authorization"] = "Bot " + token
    return urllib.request.Request(url, headers=headers)


def fetch_emojis(guild, token):
    url = "%s/guilds/%s/emojis" % (API, guild)
    for attempt in range(RETRIES):
        try:
            with urllib.request.urlopen(request(url, token), timeout=60) as response:
                return json.load(response)
        except urllib.error.HTTPError as error:
            if error.code != 429 or attempt == RETRIES - 1:
                raise
            sleep = float(error.headers.get("Retry-After") or 2)
            print("rate limited, waiting %.1fs" % sleep)
            time.sleep(sleep)
    return []


def emoji_url(emoji_id, animated):
    # A gif is served in its native size, a png is asked for the size the chat draws anyway.
    return CDN + emoji_id + (".gif" if animated else ".png?size=128")


def safe_key(name):
    cleaned = re.sub(r"[^a-z0-9]+", "_", (name or "").lower()).strip("_")
    return cleaned or "emoji"


def build_pack(emojis, prefix):
    pack = {}
    for emoji in emojis:
        emoji_id = emoji.get("id")
        if not emoji_id:
            continue
        animated = bool(emoji.get("animated"))
        key = safe_key(emoji.get("name"))
        name = prefix + key
        # Discord keeps the names of a server unique, this only guards against a stale api answer.
        suffix = 2
        while name in pack:
            name = prefix + key + "_" + str(suffix)
            suffix += 1
        pack[name] = {
            "group": "GTNH",
            "keys": [":" + key + ":", ":" + name + ":"],
            "api": "discord",
            "url": emoji_url(emoji_id, animated),
            "animated": animated,
        }
    return dict(sorted(pack.items()))


def write_pack(output, pack):
    path = output / PACK_PATH
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(pack, separators=(",", ":"), ensure_ascii=False) + "\n", encoding="utf-8")
    return path


def update_index(output, count, file_name):
    path = output / "packs/index.json"
    index = json.loads(path.read_text(encoding="utf-8")) if path.is_file() else {"packs": []}
    entry = {"name": PACK_LABEL, "file": file_name, "resource": PACK_RESOURCE, "count": count}
    packs = [pack for pack in index.get("packs", []) if pack.get("resource") != PACK_RESOURCE]
    index["packs"] = [entry] + packs
    path.write_text(json.dumps(index, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")


def check_pack(pack):
    """Fetches every emoji once, so a broken or deleted emoji is found before it reaches the mod."""
    failures = []
    animated = 0
    for name, definition in pack.items():
        try:
            with urllib.request.urlopen(request(definition["url"]), timeout=30) as response:
                content_type = response.headers.get("Content-Type", "")
                response.read(64)
        except Exception as error:  # noqa: BLE001 - a single broken emoji must not stop the report
            failures.append((name, str(error)))
            continue
        if definition.get("animated"):
            animated += 1
            if "gif" not in content_type:
                failures.append((name, "animated but served as " + content_type))
        elif not content_type.startswith("image/"):
            failures.append((name, "not an image: " + content_type))
    return animated, failures


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--token", default=os.environ.get("DISCORD_TOKEN"), help="bot token of a member bot")
    parser.add_argument("--guild", default=GTNH_GUILD, help="discord server id, defaults to GT New Horizons")
    parser.add_argument("--prefix", default="gtnh_", help="prefix of the definition names")
    parser.add_argument("--output", type=pathlib.Path, default=DEFAULT_OUTPUT, help="the assets/emojiful folder")
    parser.add_argument("--check", action="store_true", help="fetch every emoji once and report broken ones")
    args = parser.parse_args()
    if not args.token:
        parser.error("a discord bot token is needed, set DISCORD_TOKEN or pass --token")

    emojis = fetch_emojis(args.guild, args.token)
    pack = build_pack(emojis, args.prefix)
    if not pack:
        parser.error("the server returned no emojis, is the bot a member of it?")

    path = write_pack(args.output, pack)
    update_index(args.output, len(pack), "gtnh-" + path.name)
    animated = sum(1 for definition in pack.values() if definition["animated"])
    print("wrote %d emojis (%d animated) to %s" % (len(pack), animated, path))

    if args.check:
        animated, failures = check_pack(pack)
        print("checked %d urls, %d animated, %d failures" % (len(pack), animated, len(failures)))
        for name, reason in failures:
            print("  %-40s %s" % (name, reason))
        if failures:
            raise SystemExit(1)


if __name__ == "__main__":
    main()
