#!/usr/bin/env bash
# Back up the active Compose release-test data into the version-keyed archives
# described by the ci-rosetta-data-backups skill. The stack must be stopped.

containers_mounting_path() {
  local root=$1 cid
  for cid in $(docker ps -q 2>/dev/null); do
    if docker inspect --format '{{range .Mounts}}{{println .Source}}{{end}}' "$cid" 2>/dev/null |
        grep -qF -- "$root/"; then
      docker inspect --format '{{.Name}}' "$cid" 2>/dev/null
    fi
  done
}

backup_presynced_compose_data() {
  local data_root=$1 backup_root=$2 rosetta_version=$3 node_version=$4
  local script_dir sql_line node_line sql_archive node_archive path busy

  script_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd) || return
  # shellcheck source=release_test_presync.sh
  source "$script_dir/release_test_presync.sh" || return

  sql_line=$(presync_rosetta_major_line "$rosetta_version") || return
  node_line=$(presync_node_minor_line "$node_version") || return

  for path in "$data_root" "$backup_root"; do
    [[ -d "$path" && ! -L "$path" && "$(realpath -e "$path")" == "$path" ]] || {
      echo "Expected a canonical directory: $path" >&2
      return 1
    }
  done
  for path in "$data_root/sql_data" "$data_root/node_data"; do
    [[ -d "$path" && ! -L "$path" && "$(realpath -e "$path")" == "$path" ]] || {
      echo "Expected a canonical data directory: $path" >&2
      return 1
    }
    [[ -n "$(sudo ls -A "$path" 2>/dev/null)" ]] || {
      echo "Refusing to back up an empty directory: $path" >&2
      return 1
    }
  done

  busy=$(containers_mounting_path "$data_root") || return
  if [[ -n "$busy" ]]; then
    echo "Refusing to back up while containers still mount $data_root:$busy" >&2
    return 1
  fi

  sql_archive="$backup_root/sql_data.bak-$sql_line.tar.zst"
  node_archive="$backup_root/node_data.bak-$node_line.tar.zst"

  sudo tar -C "$data_root" -I "zstd -3 -T4 -q" \
    --exclude='sql_data/postmaster.pid' \
    -cf "$sql_archive.tmp" sql_data || return
  sudo zstd -t "$sql_archive.tmp" >/dev/null || {
    echo "Corrupt backup: $sql_archive.tmp" >&2
    return 1
  }
  sudo mv -f "$sql_archive.tmp" "$sql_archive" || return
  echo "Wrote $sql_archive."

  sudo tar -C "$data_root" -I "zstd -3 -T4 -q" \
    --exclude='node_data/node.socket' \
    -cf "$node_archive.tmp" node_data || return
  sudo zstd -t "$node_archive.tmp" >/dev/null || {
    echo "Corrupt backup: $node_archive.tmp" >&2
    return 1
  }
  sudo mv -f "$node_archive.tmp" "$node_archive" || return
  echo "Wrote $node_archive."
}
