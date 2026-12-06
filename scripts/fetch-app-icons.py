#!/usr/bin/env python3
"""Downloads icons for TV apps into app/src/main/assets/appicons/.

The TV hands out no icons. This fetches them from Apple's public app lookup.
The logos belong to their owners and are used only to identify their apps; they
are not covered by this repository's licence. Add a line below for another app, as
"<Tizen app id>": <number in the app's App Store address>.
"""
import json
import pathlib
import urllib.request

APPS = {
    "3201807016597": 1174078549,        # Apple TV
    "3201901017640": 1446075923,        # Disney+
    "3201907018807": 363590051,         # Netflix
    "11101200001": 363590051,           # Netflix, older TVs
    "3201910019365": 545519333,         # Prime Video
    "3201512006785": 545519333,         # Prime Video, older TVs
    "3201511006428": 532577301,         # Rakuten TV
    "3201908018988": 1057991212,        # RTL+
    "3201606009684": 324684580,         # Spotify
    "3202203026799": 736179781,         # Xbox
    "111199000949": 452214869,          # ORF ON
    "3201711015200": 517249438,         # ServusTV On
    "3202106024013": 1239405046,        # Joyn
    "3202009021699": 1250009902,        # simpli
    "3202110025387": 1441399011,        # Xplore TV
    "3201411000562": 929190059,         # WOW
    "3202203026693": 1588364251,        # CANAL+
    "3202008021439": 1096918571,        # Google Meet
    "111299001912": 544007664,          # YouTube
    "AprZAARz4r.Jellyfin": 1480192618,  # Jellyfin
    "3201512006963": 383457673,         # Plex
}

target = pathlib.Path(__file__).resolve().parent.parent / "app/src/main/assets/appicons"
target.mkdir(parents=True, exist_ok=True)
ids = ",".join(str(n) for n in sorted(set(APPS.values())))
with urllib.request.urlopen(f"https://itunes.apple.com/lookup?id={ids}&country=at", timeout=30) as reply:
    found = {r["trackId"]: r for r in json.load(reply)["results"]}
for app_id, track in APPS.items():
    if track not in found:
        print(f"no icon for {app_id}")
        continue
    url = found[track]["artworkUrl512"].replace("512x512bb.jpg", "192x192bb.png")
    with urllib.request.urlopen(url, timeout=30) as reply:
        (target / f"{app_id}.png").write_bytes(reply.read())
    print(f"{app_id}: {found[track]['trackName']}")
