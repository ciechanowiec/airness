#!/usr/bin/env sh
# Builds the dev container image under the name devcontainer.json gives it, which the dev container tools then find
# on this machine and start. The tools run this script before they start the dev container, so every start builds
# what the repository pins, and a build whose inputs have not changed only reuses the layers it built before.
#
# The image is built here rather than by the tools because it starts from scratch, which the tools would try to
# pull. The published image of the same name serves as a cache: a layer it holds is not built again, and when it is
# missing or cannot be reached, the build makes every layer itself from the pinned archives.
set -eu

repository="$(cd "$(dirname "${0}")/.." && pwd)"
image="$(sed -n 's/^ *"image": "\(.*\)",$/\1/p' "${repository}/.devcontainer/devcontainer.json")"
if [ -z "${image}" ]; then
    printf 'The dev container configuration %s names no image\n' "${repository}/.devcontainer/devcontainer.json" >&2
    exit 1
fi
sh "${repository}/.airness/toolchain.sh" fetch ubuntu "${repository}/.devcontainer/ubuntu-base.tgz"
docker build --build-arg BUILDKIT_INLINE_CACHE=1 --cache-from "${image}" --tag "${image}" \
    --file "${repository}/.devcontainer/Dockerfile" "${repository}"
