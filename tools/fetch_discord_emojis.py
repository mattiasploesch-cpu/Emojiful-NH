#!/usr/bin/env python3
"""Write the GTNH discord emoji pack from a discord server.

Discord does not hand out the emoji list of a server to anonymous clients
(``GET /guilds/{id}/emojis`` answers 401 without a token), so this helper takes a token
that is allowed to read the server and writes the pack the mod ships:

* ``assets/emojiful/packs/gtnh/discord.pack.json`` holds one entry per server emoji. Static
  emojis get the png of the cdn, animated ones the gif, and the pack marks them with
  ``"animated": true`` so the mod splits the frames and plays them in the chat.
* ``assets/emojiful/packs/index.json`` gets the emoji count of that pack refreshed.

The server name of an emoji is the key people type (``:name:``), the definition name gets a
``gtnh_`` prefix so it cannot collide with the standard emoji packs.

Tokens
------
Discord accepts three different ``Authorization`` headers and only one of them works per
token, so ``--auth auto`` (the default) tries all three once and keeps the first that
answers:

* ``bot``    - ``Authorization: Bot <token>`` for a bot token from the developer portal.
* ``bearer`` - ``Authorization: Bearer <token>`` for an oauth2 access token.
* ``user``   - ``Authorization: <token>`` for the token of a normal account, taken from the
  browser devtools. Using an account token this way violates the discord terms of service
  and can get the account banned, so the script warns before it sends anything.

A token can only read a server it is a member of. If the guild answers 403 the script lists
the servers the token can reach and prints the invite url that adds a bot to the guild.

Usage:
    DISCORD_TOKEN=... python3 tools/fetch_discord_emojis.py
    DISCORD_TOKEN=... python3 tools/fetch_discord_emojis.py --check
    DISCORD_TOKEN=... python3 tools/fetch_discord_emojis.py --list-guilds
    DISCORD_TOKEN=... python3 tools/fetch_discord_emojis.py --auth user --guild 181078474394566657
    python3 tools/fetch_discord_emojis.py --token ... --guild 181078474394566657
"""

import argparse
import json
import os
import pathlib
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

GTNH_GUILD = "181078474394566657"
API = "https://discord.com/api/v10"
CDN = "https://cdn.discordapp.com/emojis/"
# The cloudflare layer in front of discord answers a browser looking user agent with
# 403 {"code": 40333, "message": "internal network error"}, and python's default
# "Python-urllib/3.x" is refused as well, so the client names itself plainly.
USER_AGENT = "Emojiful-DiscordFetcher/1.0"
DEFAULT_OUTPUT = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources/assets/emojiful"
PACK_PATH = pathlib.Path("packs/gtnh/discord.pack.json")
PACK_RESOURCE = "assets/emojiful/packs/gtnh/discord.pack.json"
PACK_LABEL = "GTNH | Discord"
RETRIES = 3
AUTH_MODES = ("bot", "bearer", "user")
# Discord answers 403 for two very different things: missing access to a guild (50001) and a
# transient hiccup on their side (40333). Only the first one is the users problem.
MISSING_ACCESS = 50001
UNKNOWN_GUILD = 10004
INTERNAL_ERROR = 40333


class DiscordError(Exception):
    """An error the user can act on, main prints it without a traceback."""


def error_code(error):
    """Discord puts a machine readable code next to the human message, read it if it is there.

    The body can only be read once, so the answer is cached on the error object: the retry
    check and the report both ask for it.
    """
    if getattr(error, "_discord_code", None) is not None or hasattr(error, "_discord_code"):
        return error._discord_code
    try:
        code = json.loads(error.read() or b"{}").get("code")
    except Exception:  # noqa: BLE001 - a non json body is no reason to fail the report
        code = None
    error._discord_code = code
    return code


def transient(error):
    """True for the discord side errors that a retry can fix."""
    return error.code == 429 or error_code(error) == INTERNAL_ERROR


def request(url, token=None, auth="bot"):
    headers = {"User-Agent": USER_AGENT}
    if token:
        if auth == "bot":
            headers["Authorization"] = "Bot " + token
        elif auth == "bearer":
            headers["Authorization"] = "Bearer " + token
        elif auth == "user":
            headers["Authorization"] = token
        else:
            raise DiscordError("unknown auth mode " + auth)
    return urllib.request.Request(url, headers=headers)


def api_json(url, token=None, auth="bot"):
    """Reads one json answer, waiting out the rate limit discord reports with a 429."""
    for attempt in range(RETRIES):
        try:
            with urllib.request.urlopen(request(url, token, auth), timeout=60) as response:
                return json.load(response)
        except urllib.error.HTTPError as error:
            if not transient(error) or attempt == RETRIES - 1:
                raise
            sleep = float(error.headers.get("Retry-After") or 2 * (attempt + 1))
            print("discord answered %d, retrying in %.1fs" % (error.code, sleep), flush=True)
            time.sleep(sleep)
    return []


def who_am_i(token, auth):
    """Returns the account of the token or None when this auth header is not the right one."""
    try:
        return api_json(API + "/users/@me", token, auth)
    except urllib.error.HTTPError as error:
        if error.code in (400, 401):
            return None
        raise


def who_am_i_or_empty(token, auth):
    """The same, for the report after a failure: a second broken answer must not hide the report."""
    try:
        return who_am_i(token, auth) or {}
    except Exception:  # noqa: BLE001 - the report is more useful than this error
        return {}


def detect_auth(token, wanted):
    """Finds the header the token understands, the modes are tried in order."""
    modes = AUTH_MODES if wanted == "auto" else (wanted,)
    rejected = []
    for auth in modes:
        me = who_am_i(token, auth)
        if me:
            return auth, me
        rejected.append(auth)
    raise DiscordError(
        "discord rejected the token for every auth header (%s). A discord token is three\n"
        "parts separated by dots; check for a copy error, or create a new token in the\n"
        "developer portal -> Bot -> Reset Token." % ", ".join(rejected)
    )


def invite_url(application_id):
    query = urllib.parse.urlencode({"client_id": application_id, "scope": "bot", "permissions": 0})
    return "https://discord.com/oauth2/authorize?" + query


def reachable_guilds(token, auth):
    try:
        return api_json(API + "/users/@me/guilds", token, auth)
    except urllib.error.HTTPError:
        return []


def describe_guilds(guilds):
    if not guilds:
        return ["the token is not a member of any server"]
    return ["servers this token can read:"] + ["  %s  %s" % (g["id"], g["name"]) for g in guilds]


def fetch_emojis(guild, token, auth):
    url = "%s/guilds/%s/emojis" % (API, guild)
    try:
        return api_json(url, token, auth)
    except urllib.error.HTTPError as error:
        code = error_code(error)
        if code == INTERNAL_ERROR:
            raise DiscordError(
                "discord answered with its own internal error (40333) on every attempt. That is\n"
                "discord throttling the network, not a problem with the token or the server.\n"
                "wait a minute and run it again."
            )
        if error.code not in (403, 404) or code not in (MISSING_ACCESS, UNKNOWN_GUILD, None):
            raise DiscordError("discord answered HTTP %d for server %s" % (error.code, guild))
    # Discord hides a guild the token is not in behind 404 (unknown guild) or 403 (missing
    # access), so the useful part of the message is what the token *can* reach.
    me = who_am_i_or_empty(token, auth)
    lines = [
        "the token works, but it cannot read the emojis of server %s." % guild,
    ]
    lines += describe_guilds(reachable_guilds(token, auth))
    if me.get("bot"):
        lines.append("this is a bot token, so the bot has to be a member of that server first:")
        lines.append("  " + invite_url(me.get("id", "<application id>")))
        lines.append("that needs the \"Manage Server\" permission on the server.")
    else:
        lines.append("this is a user token, so the account has to be a member of that server.")
    lines.append(
        "as a fallback --auth user with the token of your own account works without an invite,\n"
        "but discord forbids account automation, so that can get the account banned."
    )
    raise DiscordError("\n".join(lines))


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
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--token", default=os.environ.get("DISCORD_TOKEN"), help="bot, oauth2 or user token")
    parser.add_argument(
        "--auth",
        default="auto",
        choices=("auto",) + AUTH_MODES,
        help="which Authorization header to send, auto tries all of them",
    )
    parser.add_argument("--guild", default=GTNH_GUILD, help="discord server id, defaults to GT New Horizons")
    parser.add_argument("--prefix", default="gtnh_", help="prefix of the definition names")
    parser.add_argument("--output", type=pathlib.Path, default=DEFAULT_OUTPUT, help="the assets/emojiful folder")
    parser.add_argument("--check", action="store_true", help="fetch every emoji once and report broken ones")
    parser.add_argument("--list-guilds", action="store_true", help="print the servers the token can read and stop")
    args = parser.parse_args()
    if not args.token:
        parser.error("a discord token is needed, set DISCORD_TOKEN or pass --token")

    try:
        auth, me = detect_auth(args.token, args.auth)
        print("token ok: %s (id %s, auth %s)" % (me.get("username"), me.get("id"), auth), flush=True)
        if auth == "user":
            print("warning: discord forbids account automation, an account token can get the account banned", flush=True)
        if args.list_guilds:
            for line in describe_guilds(reachable_guilds(args.token, auth)):
                print(line)
            return

        emojis = fetch_emojis(args.guild, args.token, auth)
        pack = build_pack(emojis, args.prefix)
        if not pack:
            raise DiscordError(
                "server %s has no custom emojis, so there is nothing to write.\n"
                "use --list-guilds to see the servers the token can read, and --guild to pick another one."
                % args.guild
            )
    except DiscordError as error:
        print("error: " + str(error), file=sys.stderr)
        raise SystemExit(2)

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
