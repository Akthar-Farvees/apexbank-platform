#!/usr/bin/env python3
"""Prints the config digest (sha256:<hex>) of the image in a `docker save` tarball.

The config digest is the SHA-256 of the image's config JSON: it covers the labels, the environment, the entrypoint and
the digests of all layers, so two images with the same config digest are the same image. A registry keeps the config
blob unchanged when the image is pushed, so the digest read here from the scanned tarball can be compared with the
one read back from the registry (scripts/ci-publish.sh). Both the classic `docker save` layout (<id>.json) and the
OCI layout (blobs/sha256/<id>) are read.

usage: scripts/ci-image-digest.py <image.tar>
"""
import hashlib
import json
import sys
import tarfile


def main() -> int:
    if len(sys.argv) != 2:
        print(__doc__, file=sys.stderr)
        return 2
    with tarfile.open(sys.argv[1], "r") as tar:
        manifest = json.load(_member(tar, "manifest.json"))
        if not isinstance(manifest, list) or len(manifest) != 1:
            print("::error::The tarball must hold exactly one image", file=sys.stderr)
            return 1
        config = _member(tar, manifest[0]["Config"]).read()
    print("sha256:" + hashlib.sha256(config).hexdigest())
    return 0


def _member(tar: tarfile.TarFile, name: str):
    handle = tar.extractfile(name)
    if handle is None:
        raise SystemExit(f"::error::{name} is not a file in the tarball")
    return handle


if __name__ == "__main__":
    sys.exit(main())
