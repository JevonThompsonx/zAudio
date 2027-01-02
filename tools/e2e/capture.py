#!/usr/bin/env python3
"""Saves real answers of the seeded throwaway server as test data. usage: capture.py <folder> [url]

Tokens, ids of the sign-in and paths of this computer are replaced. Never point it at a real server.
"""
import json, pathlib, re, sys, urllib.request

out, url = pathlib.Path(sys.argv[1]), (sys.argv[2] if len(sys.argv) > 2 else "http://127.0.0.1:13399")
token = None


def call(method, path, body=None):
    head = {"Content-Type": "application/json", "x-return-tokens": "true"}
    if token:
        head["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(url + path, method=method, headers=head, data=json.dumps(body).encode() if body is not None else None)
    with urllib.request.urlopen(req, timeout=30) as answer:
        text = answer.read().decode()
    try:
        return json.loads(text)
    except ValueError:
        return text


def scrub(x):
    if isinstance(x, dict):
        return {k: ("scrubbed" if k in ("token", "accessToken", "refreshToken", "tokenSecret") and v else scrub(v)) for k, v in x.items()}
    if isinstance(x, list):
        return [scrub(v) for v in x]
    return re.sub(r"eyJ[\w.-]+", "scrubbed", x) if isinstance(x, str) else x


def save(name, method, path, body=None):
    answer = call(method, path, body)
    (out / f"{name}.json").write_text(json.dumps(scrub(answer), indent=1, ensure_ascii=False) + "\n")
    return answer


save("status", "GET", "/status")
token = save("login", "POST", "/login", {"username": "root", "password": "throwaway"})["user"]["accessToken"]
libs = {l["mediaType"]: l["id"] for l in save("libraries", "GET", "/api/libraries")["libraries"]}
B, P = libs["book"], libs["podcast"]
save("library", "GET", f"/api/libraries/{B}?include=filterdata")
save("personalized", "GET", f"/api/libraries/{B}/personalized?include=rssfeed,numEpisodesIncomplete&limit=3")
save("personalized-podcast", "GET", f"/api/libraries/{P}/personalized?limit=3")
items = call("GET", f"/api/libraries/{B}/items?limit=0")["results"]
by = {i["media"]["metadata"]["title"]: i["id"] for i in items}
save("items", "GET", f"/api/libraries/{B}/items?limit=4&page=1&minified=1&sort=media.metadata.title&include=progress")
save("items-collapsed", "GET", f"/api/libraries/{B}/items?limit=4&page=0&minified=1&sort=media.metadata.title&collapseseries=1")
pod = save("items-podcast", "GET", f"/api/libraries/{P}/items?limit=4&page=0&minified=1")["results"][0]["id"]
book = by["The Lantern Coast"]
save("item", "GET", f"/api/items/{book}?expanded=1&include=progress,rssfeed,authors,downloads")
save("item-plain", "GET", f"/api/items/{book}")
ep = save("item-podcast", "GET", f"/api/items/{pod}?expanded=1&include=progress")["media"]["episodes"][0]["id"]
for n, q in (("search", "lantern"), ("search-series", "tide"), ("search-author", "mara")):
    save(n, "GET", f"/api/libraries/{B}/search?q={q}&limit=3")
save("search-podcast", "GET", f"/api/libraries/{P}/search?q=tidal&limit=3")
ser = save("series", "GET", f"/api/libraries/{B}/series?limit=10&page=0&sort=name&minified=1")["results"]
save("series-detail", "GET", f"/api/libraries/{B}/series/{ser[0]['id']}?include=progress,rssfeed")
import base64, urllib.parse
f = urllib.parse.quote("series." + base64.b64encode(next(s["id"] for s in ser if s["name"] == "Tidewalkers").encode()).decode())
save("series-items", "GET", f"/api/libraries/{B}/items?limit=0&minified=1&sort=sequence&filter={f}")
aut = save("authors", "GET", f"/api/libraries/{B}/authors")["authors"]
save("author", "GET", f"/api/authors/{next(a['id'] for a in aut if a['name'] == 'Mara Ellison')}?include=items,series&library={B}")
col = save("collections", "GET", f"/api/libraries/{B}/collections")["results"][0]["id"]
save("collection", "GET", f"/api/collections/{col}")
pl = save("playlists", "GET", f"/api/libraries/{B}/playlists")["results"][0]["id"]
save("playlist", "GET", f"/api/playlists/{pl}")
save("recent-episodes", "GET", f"/api/libraries/{P}/recent-episodes?limit=3&page=0")
play = {"deviceInfo": {"deviceId": "capture", "clientName": "zAudio"}, "supportedMimeTypes": ["audio/mpeg"], "mediaPlayer": "exo", "forceDirectPlay": True, "forceTranscode": False}
for n, path in (("play", f"/api/items/{by['The Salt Crown']}/play"), ("play-episode", f"/api/items/{pod}/play/{ep}")):
    s = save(n, "POST", path, play)
    call("POST", f"/api/session/{s['id']}/sync", {"currentTime": 12.5, "timeListened": 12, "duration": s["duration"]})
    call("POST", f"/api/session/{s['id']}/close", {"currentTime": 13.5, "timeListened": 1, "duration": s["duration"]})
save("me", "GET", "/api/me")
save("stats", "GET", "/api/me/listening-stats")
save("sessions", "GET", "/api/me/listening-sessions?itemsPerPage=5&page=0")
