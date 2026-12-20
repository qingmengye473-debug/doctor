#!/usr/bin/env python3
"""Live end-to-end smoke test for Rhythm Cafe chart search and .rdzip downloads."""
import io
import json
import sys
import urllib.error
import urllib.parse
import urllib.request
import zipfile

BASE = "https://rhythm.cafe"
MAX_BYTES = 100 * 1024 * 1024
USER_AGENT = "RhythmDoctorMobile-CI/0.2"


def get_bytes(url: str) -> tuple[bytes, str]:
    request = urllib.request.Request(
        url,
        headers={"User-Agent": USER_AGENT, "Accept": "application/json, application/zip, application/octet-stream, */*"},
    )
    with urllib.request.urlopen(request, timeout=35) as response:
        if not 200 <= response.status < 300:
            raise RuntimeError(f"HTTP {response.status} from {url}")
        length = response.headers.get("Content-Length")
        if length and int(length) > MAX_BYTES:
            raise RuntimeError(f"response exceeds {MAX_BYTES} bytes")
        chunks = []
        total = 0
        while True:
            chunk = response.read(64 * 1024)
            if not chunk:
                break
            total += len(chunk)
            if total > MAX_BYTES:
                raise RuntimeError(f"response exceeds {MAX_BYTES} bytes")
            chunks.append(chunk)
        return b"".join(chunks), response.geturl()


def search_level():
    errors = []
    for query in ("beans", "music", "rhythm"):
        url = f"{BASE}/api/levels/?{urllib.parse.urlencode({'q': query, 'page': 1, 'per_page': 10, 'peer_review': 'approved'})}"
        try:
            raw, _ = get_bytes(url)
            payload = json.loads(raw.decode("utf-8-sig"))
            hits = payload.get("results", {}).get("hits", [])
            for hit in hits:
                if hit.get("id") and hit.get("rdzip_url"):
                    return hit
            errors.append(f"query={query}: no downloadable results")
        except Exception as exc:
            errors.append(f"query={query}: {exc}")
    raise RuntimeError("Rhythm Cafe search failed: " + " | ".join(errors))


def download_level(level):
    level_id = urllib.parse.quote(str(level["id"]), safe="")
    urls = [f"{BASE}/levels/{level_id}/download/", level["rdzip_url"]]
    errors = []
    for url in dict.fromkeys(urls):
        try:
            data, final_url = get_bytes(url)
            if len(data) < 22 or data[:2] != b"PK":
                raise RuntimeError("response is not a ZIP archive")
            with zipfile.ZipFile(io.BytesIO(data)) as archive:
                names = archive.namelist()
                normalized = [name.replace(chr(92), "/") for name in names]
                if any(name.startswith("/") or ".." in name.split("/") for name in normalized):
                    raise RuntimeError("archive contains an unsafe path")
                main_name = next((name for name in names if name.lower() == "main.rdlevel"), None)
                if not main_name:
                    raise RuntimeError("archive has no root main.rdlevel")
                corrupt = archive.testzip()
                if corrupt:
                    raise RuntimeError(f"CRC check failed for {corrupt}")
                level_json = json.loads(archive.read(main_name).decode("utf-8-sig"))
                if not isinstance(level_json.get("events"), list):
                    raise RuntimeError("main.rdlevel has no events array")
                audio = [name for name in names if name.lower().endswith((".ogg", ".mp3", ".wav", ".flac", ".m4a"))]
                print(f"PASS: {level.get('song', 'unknown')} / {level_id}")
                print(f"Download: {len(data)} bytes, {len(names)} files, {len(audio)} audio assets")
                print(f"Resolved URL: {final_url}")
                return
        except Exception as exc:
            errors.append(f"{url}: {exc}")
    raise RuntimeError("all download routes failed: " + " | ".join(errors))


if __name__ == "__main__":
    try:
        selected = search_level()
        print(f"Search PASS: {selected.get('song')} by {selected.get('artist')}")
        download_level(selected)
    except Exception as exc:
        print(f"FAIL: {exc}", file=sys.stderr)
        raise
