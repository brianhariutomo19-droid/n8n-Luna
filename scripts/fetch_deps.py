#!/usr/bin/env python3
"""Ambil proot dari Termux dan catat sumber unduhan Ubuntu serta Node.js."""
import hashlib
import os
import re
import shutil
import subprocess
import tempfile
import urllib.request

TERMUX = "https://packages.termux.dev/apt/termux-main"
UBUNTU = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release"
NODE = "https://nodejs.org/dist/latest-v22.x"
LIBS = "app/src/main/jniLibs/arm64-v8a"
ASSETS = "app/src/main/assets"


def get(url, headers=None):
    request = urllib.request.Request(url, headers={"User-Agent": "n8n-luna-build", **(headers or {})})
    with urllib.request.urlopen(request, timeout=120) as response:
        return response.read()


def termux_packages():
    index = get(f"{TERMUX}/dists/stable/main/binary-aarch64/Packages").decode()
    packages = {}
    for block in index.split("\n\n"):
        fields = dict(line.split(": ", 1) for line in block.splitlines()
                      if ": " in line and not line.startswith(" "))
        if "Package" in fields:
            packages[fields["Package"]] = fields
    return packages


def fetch_proot():
    os.makedirs(LIBS, exist_ok=True)
    packages = termux_packages()
    with tempfile.TemporaryDirectory() as tmp:
        root = os.path.join(tmp, "root")
        for name in ("proot", "libtalloc", "libandroid-shmem"):
            info = packages[name]
            data = get(f"{TERMUX}/{info['Filename']}")
            if hashlib.sha256(data).hexdigest() != info["SHA256"]:
                raise SystemExit(f"checksum salah: {name}")
            deb = os.path.join(tmp, f"{name}.deb")
            with open(deb, "wb") as f:
                f.write(data)
            subprocess.run(["dpkg-deb", "-x", deb, root], check=True)
        usr = os.path.join(root, "data/data/com.termux/files/usr")
        for source, target in (
            ("bin/proot", "libproot.so"),
            ("libexec/proot/loader", "libproot_loader.so"),
            ("lib/libtalloc.so.2", "libtalloc.so"),
            ("lib/libandroid-shmem.so", "libandroid-shmem.so"),
        ):
            shutil.copyfile(os.path.realpath(os.path.join(usr, source)),
                            os.path.join(LIBS, target))


def ubuntu_source():
    found = []
    for line in get(f"{UBUNTU}/SHA256SUMS").decode().splitlines():
        match = re.match(r"(\w{64}) \*?(ubuntu-base-24\.04(?:\.(\d+))?-base-arm64\.tar\.gz)$", line)
        if match:
            found.append((int(match[3] or 0), match[2], match[1]))
    _, name, sha = max(found)
    return f"{UBUNTU}/{name}", sha


def node_source():
    for line in get(f"{NODE}/SHASUMS256.txt").decode().splitlines():
        match = re.match(r"(\w{64})\s+(node-v[\d.]+-linux-arm64\.tar\.gz)$", line)
        if match:
            # Simpan URL versi tetap, supaya checksum tidak berubah saat Node merilis versi baru.
            version = match[2].split("-")[1]
            return f"https://nodejs.org/dist/{version}/{match[2]}", match[1]
    raise SystemExit("Node.js arm64 tidak ditemukan")


def main():
    fetch_proot()
    os.makedirs(ASSETS, exist_ok=True)
    ubuntu_url, ubuntu_sha = ubuntu_source()
    node_url, node_sha = node_source()
    with open(f"{ASSETS}/sources.properties", "w") as f:
        f.write(f"ubuntu.url={ubuntu_url}\nubuntu.sha256={ubuntu_sha}\n"
                f"node.url={node_url}\nnode.sha256={node_sha}\n")
    print(ubuntu_url, node_url, sep="\n")


if __name__ == "__main__":
    main()
