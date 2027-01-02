#!/usr/bin/env python3
"""Starts a throwaway Audiobookshelf with made-up books and a podcast, for checks by hand and by test.

usage: tools/e2e/seed.py <empty folder> [port]
needs: Docker and ffmpeg. Everything is made here; nothing comes from a real library.
sign-in: root / throwaway, and listener / throwaway (may not change the library)
stop:    docker rm -f zaudio-e2e-abs
"""
import json, os, pathlib, subprocess, sys, time, urllib.request

root = pathlib.Path(sys.argv[1]).resolve()
port = int(sys.argv[2]) if len(sys.argv) > 2 else 13399
url = f"http://127.0.0.1:{port}"
root.mkdir(parents=True, exist_ok=True)
if any(root.iterdir()):
    sys.exit(f"{root} is not empty")

AUTHORS = ["Mara Ellison", "Tobias Renn", "Ines Okafor", "Petra Lindqvist", "Jonas Ashby"]
GENRES = ["Fantasy", "Mystery", "Science Fiction", "History", "Romance"]
# title, author, series, sequence, genre, files, seconds per file, cover
books = [
    ("The Lantern Coast", 0, "Tidewalkers", "1", 0, 3, 120, True),
    ("The Salt Crown", 0, "Tidewalkers", "2", 0, 1, 300, True),
    ("The Drowned Bell", 0, "Tidewalkers", "2.5", 0, 1, 60, True),
    ("The Glass Harbour", 0, "Tidewalkers", "10", 0, 1, 90, True),
    ("Murder at Fenwick Hall", 1, "Inspector Quill", "1", 1, 2, 90, True),
    ("The Quiet Witness", 1, "Inspector Quill", "2", 1, 1, 45, False),
    ("Orbit of Ash", 2, None, None, 2, 1, 200, True),
    ("Émile & the Snow: a “quoted” tale", 3, None, None, 3, 1, 30, True),
    ("A Very Long Title That Keeps Going So That Every Row And Card Has To Cut It Somewhere Sensible", 4, None, None, 4, 1, 30, False),
]
books += [(f"Filler Volume {n:02d}", n % 5, None, None, n % 5, 1, 4, n % 3 == 0) for n in range(1, 61)]


def run(*args):
    subprocess.run(args, check=True, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)


def tone(path, seconds, pitch):
    run("ffmpeg", "-y", "-f", "lavfi", "-i", f"sine=frequency={pitch}:duration={seconds + 0.37}", "-b:a", "48k", str(path))


for i, (title, author, series, seq, genre, files, seconds, cover) in enumerate(books):
    folder = root / "audiobooks" / AUTHORS[author]
    if series:
        folder /= series
    folder = folder / title.replace("“", "").replace("”", "").replace(":", "")
    folder.mkdir(parents=True)
    for n in range(files):
        tone(folder / f"part {n + 1:02d}.mp3", seconds, 220 + 40 * (i % 12) + 60 * n)
    total = files * (seconds + 0.37)
    parts = max(3, files * 2)
    meta = {
        "tags": ["seeded"],
        "chapters": [
            {"id": c, "start": total * c / parts, "end": total * (c + 1) / parts, "title": f"Chapter {c + 1}"}
            for c in range(parts)
        ],
        "title": title,
        "subtitle": "A made-up book" if i % 2 == 0 else None,
        "authors": [AUTHORS[author]],
        "narrators": ["Sol Vance", "Ada Brook"][: 1 + i % 2],
        "series": [f"{series} #{seq}"] if series else [],
        "genres": [GENRES[genre]] if i % 7 else [],
        "publishedYear": str(1990 + i % 35),
        "publisher": "Testing Press",
        "description": f"<p>{title} is a <b>made-up</b> book.</p><p>It has {files} file(s) &amp; exists for tests.</p>",
        "language": "English",
        "explicit": False,
        "abridged": False,
    }
    (folder / "metadata.json").write_text(json.dumps(meta))
    if cover:
        color = ["0x0D9488", "0x7C3AED", "0xB45309", "0x1D4ED8", "0xBE123C"][i % 5]
        run("ffmpeg", "-y", "-f", "lavfi", "-i", f"color=c={color}:s=600x600", "-vf",
            "drawbox=x=60:y=60:w=480:h=480:color=white@0.35:t=12", "-frames:v", "1", str(folder / "cover.jpg"))

show = root / "podcasts" / "The Tidal Hour"
show.mkdir(parents=True)
for n in range(1, 6):
    path = show / f"{n:02d} - Episode {n}.mp3"
    run("ffmpeg", "-y", "-f", "lavfi", "-i", f"sine=frequency={300 + n * 30}:duration=40", "-b:a", "48k",
        "-metadata", f"title=Episode {n}: tides", "-metadata", "album=The Tidal Hour", "-metadata", "artist=Radio Made Up", str(path))
run("ffmpeg", "-y", "-f", "lavfi", "-i", "color=c=0x334155:s=600x600", "-frames:v", "1", str(show / "cover.jpg"))

for name in ("config", "metadata"):
    (root / name).mkdir()
run("docker", "run", "-d", "--name", "zaudio-e2e-abs", "--user", f"{os.getuid()}:{os.getgid()}", "-p", f"127.0.0.1:{port}:13378",
    "-e", "PORT=13378", "-v", f"{root}/config:/config", "-v", f"{root}/metadata:/metadata",
    "-v", f"{root}/audiobooks:/audiobooks", "-v", f"{root}/podcasts:/podcasts", "ghcr.io/advplyr/audiobookshelf:latest")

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


for _ in range(60):
    try:
        call("GET", "/status")
        break
    except OSError:
        time.sleep(1)
call("POST", "/init", {"newRoot": {"username": "root", "password": "throwaway"}})
token = call("POST", "/login", {"username": "root", "password": "throwaway"})["user"]["accessToken"]
libraries = {
    kind: call("POST", "/api/libraries", {"name": name, "mediaType": kind, "provider": "audible" if kind == "book" else "itunes",
                                          "folders": [{"fullPath": f"/{folder}"}]})["id"]
    for kind, name, folder in (("book", "Audiobooks", "audiobooks"), ("podcast", "Podcasts", "podcasts"))
}
call("POST", "/api/users", {"username": "listener", "password": "throwaway", "type": "user", "isActive": True})
for library in libraries.values():
    call("POST", f"/api/libraries/{library}/scan")
for _ in range(120):
    items = call("GET", f"/api/libraries/{libraries['book']}/items?limit=0&minified=1")["results"]
    shows = call("GET", f"/api/libraries/{libraries['podcast']}/items?limit=0")["results"]
    if len(items) == len(books) and shows:
        break
    time.sleep(1)
by_title = {i["media"]["metadata"]["title"]: i["id"] for i in items}
call("PATCH", f"/api/me/progress/{by_title['The Lantern Coast']}", {"currentTime": 150.514, "duration": 361.11, "progress": 0.4168})
call("PATCH", f"/api/me/progress/{by_title['Orbit of Ash']}", {"currentTime": 20.9, "duration": 200.37, "progress": 0.1043})
call("PATCH", f"/api/me/progress/{by_title['Murder at Fenwick Hall']}", {"isFinished": True})
call("POST", f"/api/me/item/{by_title['The Lantern Coast']}/bookmark", {"time": 42, "title": "A good line"})
call("POST", "/api/collections", {"libraryId": libraries["book"], "name": "Rainy days", "description": "Slow ones",
                                  "books": [by_title["The Salt Crown"], by_title["Orbit of Ash"]]})
call("POST", "/api/playlists", {"libraryId": libraries["book"], "name": "Commute",
                                "items": [{"libraryItemId": by_title["Orbit of Ash"]}, {"libraryItemId": by_title["The Quiet Witness"]}]})
print(f"ready: {url}, {len(items)} books, {len(shows)} podcast")
