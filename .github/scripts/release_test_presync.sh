#!/usr/bin/env bash
# Restore pre-synced release-test data. Backup naming, compression and
# extraction follow the ci-rosetta-data-backups skill.

presync_rosetta_major_line() {
  local tag=$1
  tag=${tag%%@*}
  tag=${tag##*:}
  tag=${tag%-pre-release}
  [[ "$tag" =~ ^([0-9]+)\.[0-9]+\.[0-9]+ ]] || {
    echo "Cannot derive the Rosetta major line from $1." >&2
    return 1
  }
  printf '%s.x\n' "${BASH_REMATCH[1]}"
}

presync_node_minor_line() {
  local tag=$1
  tag=${tag%%@*}
  tag=${tag##*:}
  [[ "$tag" =~ ^([0-9]+)\.([0-9]+)\.[0-9]+ ]] || {
    echo "Cannot derive the Cardano node minor line from $1." >&2
    return 1
  }
  printf '%s.%s.x\n' "${BASH_REMATCH[1]}" "${BASH_REMATCH[2]}"
}

verify_presync_backup() {
  local archive=$1
  [[ -f "$archive" ]] || { echo "Missing pre-synced backup: $archive" >&2; return 1; }
  zstd -t "$archive" >/dev/null || { echo "Corrupt pre-synced backup: $archive" >&2; return 1; }
}

presync_sql_backup_path() {
  local line
  line=$(presync_rosetta_major_line "$1") || return 1
  printf '%s/sql_data.bak-%s.tar.zst\n' "$DATA_ROOT" "$line"
}

presync_node_backup_path() {
  local line
  line=$(presync_node_minor_line "$1") || return 1
  printf '%s/node_data.bak-%s.tar.zst\n' "$DATA_ROOT" "$line"
}

restore_presynced_compose_data() {
  local sql_backup node_backup sql_restored=false node_restored=false

  sql_backup=$(presync_sql_backup_path "$1") || return
  node_backup=$(presync_node_backup_path "$2") || return

  if [[ -f "$sql_backup" ]]; then
    verify_presync_backup "$sql_backup" || return
    sudo tar -C "$DATA_ROOT" -I "zstd -d -T0 -q" -xf "$sql_backup" || return
    echo "Restored $(basename "$sql_backup") from $DATA_ROOT."
    sql_restored=true
  else
    echo "No SQL backup for this line ($sql_backup); leaving sql_data empty for a fresh resync."
  fi

  if [[ -f "$node_backup" ]]; then
    verify_presync_backup "$node_backup" || return
    sudo tar -C "$DATA_ROOT" -I "zstd -d -T0 -q" -xf "$node_backup" || return
    echo "Restored $(basename "$node_backup") from $DATA_ROOT."
    node_restored=true
  else
    echo "No node backup for this minor ($node_backup); leaving node_data empty for a fresh sync."
  fi

  if [[ -n "${GITHUB_OUTPUT:-}" ]]; then
    printf 'sql_restored=%s\nnode_restored=%s\n' "$sql_restored" "$node_restored" >> "$GITHUB_OUTPUT"
  fi
}

# --- Kubernetes -------------------------------------------------------------

wait_presync_k8s_pvc_bound() {
  local pvc=$1 tries=0
  until [[ "$(kubectl get pvc "$pvc" --namespace "$NAMESPACE" -o jsonpath='{.status.phase}' 2>/dev/null)" == Bound ]]; do
    (( tries >= 150 )) && { echo "Timed out waiting for PVC $pvc to bind." >&2; return 1; }
    sleep 2
    tries=$((tries + 1))
  done
}

restore_presynced_k8s_volume() {
  local archive=$1 pvc=$2 pv path
  pv=$(kubectl get pvc "$pvc" --namespace "$NAMESPACE" -o jsonpath='{.spec.volumeName}') || return
  [[ -n "$pv" ]] || { echo "PVC $pvc is not bound." >&2; return 1; }
  path=$(kubectl get pv "$pv" -o jsonpath='{.spec.local.path}') || return
  if [[ -z "$path" ]]; then
    path=$(kubectl get pv "$pv" -o jsonpath='{.spec.hostPath.path}') || return
  fi
  [[ -n "$path" && "$path" != / && ! -L "$path" && "$(realpath -e "$path")" == "$path" ]] || {
    echo "Cannot resolve a canonical host path for PVC $pvc (got: ${path:-empty})." >&2; return 1;
  }
  [[ "$path" == "$K8S_STORAGE_ROOT"/* ]] || {
    echo "Refusing to restore outside K8S_STORAGE_ROOT: $path" >&2; return 1;
  }
  sudo find "$path" -xdev -mindepth 1 -delete || return
  sudo tar -C "$path" -I "zstd -d -T0 -q" --strip-components=1 -xf "$archive" || return
  echo "Restored $(basename "$archive") into $path."
}

restore_presynced_k8s_data() {
  local sql_backup node_backup pvc

  source "$RELEASE_SCRIPTS/release_test_k8s.sh" || return

  sql_backup=$(presync_sql_backup_path "$1") || return
  node_backup=$(presync_node_backup_path "$2") || return

  for pvc in "$NODE_PVC" "$POSTGRES_PVC"; do
    wait_presync_k8s_pvc_bound "$pvc" || return
  done

  stop_k8s_release || return

  if [[ -f "$sql_backup" ]]; then
    restore_presynced_k8s_volume "$sql_backup" "$POSTGRES_PVC" || return
  else
    echo "No SQL backup for this line ($sql_backup); leaving $POSTGRES_PVC empty for a fresh resync."
  fi

  if [[ -f "$node_backup" ]]; then
    restore_presynced_k8s_volume "$node_backup" "$NODE_PVC" || return
  else
    echo "No node backup for this minor ($node_backup); leaving $NODE_PVC empty for a fresh sync."
  fi

  kubectl scale deployment,statefulset --namespace "$NAMESPACE" \
    --selector "app.kubernetes.io/instance=$HELM_RELEASE" --replicas=1 || return
  echo "Restored pre-synced Kubernetes data from $DATA_ROOT."
}
