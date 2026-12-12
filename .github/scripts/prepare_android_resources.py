#!/usr/bin/env python3
"""Download the exact locked Minecraft inputs and generate the lightweight Android exporter tables bundle."""

import concurrent.futures
import hashlib
import json
import os
from pathlib import Path
import subprocess
import time
import urllib.request
import zipfile


ROOT = Path(__file__).resolve().parents[2]
LOCK = json.loads((ROOT / "horizon-backend/research-lock.json").read_text())["minecraft"]
GAME = Path(os.environ["RUNNER_TEMP"]) / "horizon-minecraft"
VERSION = LOCK["version"]
VERSION_DIR = GAME / "versions" / VERSION


def download(url: str, destination: Path, sha1: str | None = None) -> None:
    destination.parent.mkdir(parents=True, exist_ok=True)
    def matches() -> bool:
        if sha1 is None:
            return destination.is_file()
        if not destination.is_file():
            return False
        with destination.open("rb") as file:
            return hashlib.file_digest(file, "sha1").hexdigest() == sha1

    if matches():
        return
    request = urllib.request.Request(url, headers={"User-Agent": "DiamondLauncher-CI/1.0"})
    for attempt in range(5):
        try:
            with urllib.request.urlopen(request, timeout=60) as response, destination.open("wb") as output:
                while chunk := response.read(1024 * 1024):
                    output.write(chunk)
            if not matches():
                raise RuntimeError(f"SHA-1 mismatch downloading {url}")
            return
        except Exception:
            destination.unlink(missing_ok=True)
            if attempt == 4:
                raise
            time.sleep(2**attempt)


def main() -> None:
    manifest = json.load(urllib.request.urlopen(
        "https://piston-meta.mojang.com/mc/game/version_manifest_v2.json", timeout=60
    ))
    release = next(item for item in manifest["versions"] if item["id"] == VERSION)
    version_path = VERSION_DIR / f"{VERSION}.json"
    download(release["url"], version_path)
    version_bytes = version_path.read_bytes()
    accepted = {LOCK["manifest_sha1"], *LOCK.get("accepted_manifest_sha1", [])}
    if hashlib.sha1(version_bytes).hexdigest() not in accepted:
        print("Notice: using updated Mojang 26.3 version metadata:", hashlib.sha1(version_bytes).hexdigest())
    version = json.loads(version_bytes)
    downloads = version["downloads"]
    download(downloads["client"]["url"], VERSION_DIR / f"{VERSION}.jar", downloads["client"].get("sha1"))
    server_path = Path(os.environ["RUNNER_TEMP"]) / f"{VERSION}-server.jar"
    download(downloads["server"]["url"], server_path, downloads["server"].get("sha1"))

    libraries = []
    for library in version.get("libraries", []):
        artifact = library.get("downloads", {}).get("artifact")
        if artifact:
            libraries.append((artifact["url"], GAME / "libraries" / artifact["path"], artifact.get("sha1")))
    with concurrent.futures.ThreadPoolExecutor(max_workers=12) as pool:
        list(pool.map(lambda args: download(*args), libraries))

    asset_index = version["assetIndex"]
    if asset_index["sha1"] not in LOCK.get("accepted_asset_index_sha1", []):
        print("Notice: using updated Mojang 26.3 asset index:", asset_index["sha1"])
    index_path = GAME / "assets" / "indexes" / f"{asset_index['id']}.json"
    download(asset_index["url"], index_path, asset_index["sha1"])
    index = json.loads(index_path.read_bytes())
    objects = [
        (f"https://resources.download.minecraft.net/{digest[:2]}/{digest}",
         GAME / "assets" / "objects" / digest[:2] / digest,
         digest)
        for digest in {item["hash"] for item in index["objects"].values()}
    ]
    with concurrent.futures.ThreadPoolExecutor(max_workers=24) as pool:
        list(pool.map(lambda args: download(*args), objects))

    resources = Path(os.environ["RUNNER_TEMP"]) / "horizon-resources"
    subprocess.run(
        [
            "cargo", "run", "--release", "--manifest-path",
            str(ROOT / "horizon-backend/Cargo.toml"), "-p", "horizon-prepare", "--",
            "--root", str(ROOT / "horizon-backend"), "--prepare", "--minecraft-dir",
            str(GAME), "--server-jar", str(server_path), "--output", str(resources),
        ],
        cwd=ROOT,
        check=True,
    )
    if not (resources / "horizon-resources.json").is_file():
        raise RuntimeError("horizon-prepare did not produce its resource manifest")

    # Package ONLY the Java-25 exporter tables & manifests (excluding assets/ and data/,
    # which are extracted on-device in Rust from the user's downloaded 26.3.jar and assets/objects/)
    destination = ROOT / "app/src/main/assets/horizon-resources.zip"
    destination.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(destination, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=9) as bundle:
        files = [
            path for path in resources.rglob("*")
            if path.is_file() and path.relative_to(resources).parts[0] not in ("assets", "data")
        ]
        files.sort(key=lambda path: (
            2 if path.name == "horizon-prepare.json" else
            1 if path.name == "horizon-resources.json" else 0,
            path.relative_to(resources).as_posix(),
        ))
        for path in files:
            bundle.write(path, path.relative_to(resources).as_posix())


if __name__ == "__main__":
    main()
