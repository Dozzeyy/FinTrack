#!/usr/bin/env sh
set -eu
TAG="b13085"
COMMIT="aa16847d7c49c1094d076dc8e1cdd2413b485a98"
DEST="$(cd "$(dirname "$0")/.." && pwd)/app/src/main/cpp/llama.cpp"

if [ -f "$DEST/include/llama.h" ]; then
    echo "llama.cpp already present at $DEST"
    exit 0
fi
git clone --depth 1 --branch "$TAG" https://github.com/ggml-org/llama.cpp.git "$DEST"
ACTUAL="$(git -C "$DEST" rev-parse HEAD)"
if [ "$ACTUAL" != "$COMMIT" ]; then
    echo "ERROR: $TAG resolved to $ACTUAL, expected $COMMIT" >&2
    exit 1
fi
echo "llama.cpp $TAG ($COMMIT) ready."
