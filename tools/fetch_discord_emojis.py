#!/usr/bin/env python3
"""Write the GTNH discord emoji pack from a discord server.

Discord does not hand out the emoji list of a server to anonymous clients
(``GET /guilds/{id}/emojis`` answers 401 without a token), so this helper takes a bot token
that is a member of the server and writes the pack the mod ships:

* ``assets/emojiful/packs/gtnh/discord.pack.json`` holds one entry per server emoji, the
  ``discord`` api provider builds the cdn url from it (animated emojis use the gif).
* ``assets/emojiful/packs/index.json`` gets the emoji count of that pack refreshed.

The server name of an emoji is the key people type (``:name:``), the definition name gets a
``gtnh_`` prefix so it cannot collide with the standard emoji packs.

Usage:
    DISCORD_TOKEN=... python3 tools/fetch_discord_emojis.py
    python3 tools/fetch_discord_emojis.py --token ... --guild 181078474394566657
"""

import argparse
import json
import os
import pathlib
import re
import urllib.request

GTNH_GUILD = "181078474394566657"
API = "https://discord.com/api/v10"
CDN = "https://cdn.discordapp.com/emojis/"
DEFAULT_OUTPUT = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/emojiful"
PACK_PATH = pathlib.Path("packs/gtnh/discord.pack.json")
PACK_RESOURCE = "assets/emojiful/packs/gtnh/discord.pack.json"
PACK_LABEL = "GTNH | Discord"


def fetch_emojis(guild, token):
    request = urllib.request.Request(
        "%s/guilds/%s/emojis" % (API, guild),
        headers={"Authorization": "Bot " + token, "User-Agent": "emojiful-generator"},
    )
    with urllib.request.urlopen(request, timeout=60) as response:
        return json.load(response)


def safe_key(name):
    cleaned = re.sub(r"[^a-z0-9]+", "_", (name or "").lower()).strip("_")
    return cleaned or "emoji"


def build_pack(emojis, prefix):
    pack = {}
    for emoji in emojis:
        emoji_id = emoji.get("id")
        if not emoji_id:
            continue
        key = safe_key(emoji.get("name"))
        name = prefix + key
        while name in pack:
            name += "_"
        pack[name] = {
            "group": "GTNH",
            "keys": [":" + key + ":", ":" + name + ":"],
            "api": "discord",
            "url": CDN + emoji_id + (".gif" if emoji.get("animated") else ".png") + "?size=128",
            "animated": bool(emoji.get("animated")),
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


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--token", default=os.environ.get("DISCORD_TOKEN"), help="bot token of a member bot")
    parser.add_argument("--guild", default=GTNH_GUILD, help="discord server id, defaults to GT New Horizons")
    parser.add_argument("--prefix", default="gtnh_", help="prefix of the definition names")
    parser.add_argument("--output", type=pathlib.Path, default=DEFAULT_OUTPUT, help="the assets/emojiful folder")
    args = parser.parse_args()
    if not args.token:
        parser.error("a discord bot token is needed, set DISCORD_TOKEN or pass --token")

    emojis = fetch_emojis(args.guild, args.token)
    pack = build_pack(emojis, args.prefix)
    if not pack:
        parser.error("the server returned no emojis, is the bot a member of it?")

    path = write_pack(args.output, pack)
    update_index(args.output, len(pack), "gtnh-" + path.name)
    print("wrote %d emojis to %s" % (len(pack), path))


if __name__ == "__main__":
    main()
