#!/usr/bin/env bash
# Prints a component image tag, <version>_<revision>, from .env.docker-compose (#918).
# Usage: component_image_tag.sh CARDANO_NODE_VERSION CARDANO_NODE_IMAGE_REVISION
set -euo pipefail
env_file="${ENV_FILE:-.env.docker-compose}"
get() { grep -E "^$1=" "$env_file" | head -1 | cut -d= -f2- | tr -d '\r'; }
version="$(get "$1")"
revision="$(get "$2")"
[[ -n "$version" && -n "$revision" ]] || { echo "missing $1 or $2 in $env_file" >&2; exit 1; }
echo "${version}_${revision}"
