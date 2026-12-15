#!/usr/bin/env bash
set -euo pipefail

usage() {
    cat <<'HELP'
Usage: ./boot [mode] [--no-open] [--gpu|--cpu]

  pilot, baby-version   Open the small CPU pilot in Docker (default).
  full, 40y-old-adult-version
                        Open the full notebook in local JupyterLab.
  boundary              Open the boundary metrics notebook in Docker.
  review                Open the visual review notebook in Docker.
  stop                  Stop the local JupyterLab services.
  --no-open             Print the notebook URL without opening a browser.
  --gpu / --cpu         Override GPU detection for full mode.

Ports: LOW_LABEL_PORT (default: 8888), LOW_LABEL_GPU_PORT (default: 8889).
HELP
}

project_dir=$(cd -- "$(dirname -- "$0")" && pwd)
mode=pilot
open_browser=true
gpu_mode=auto
if [[ $# -gt 0 && "$1" != --* ]]; then
    mode=$1
    shift
fi
for option in "$@"; do
    case "$option" in
        --no-open) open_browser=false ;;
        --gpu) gpu_mode=gpu ;;
        --cpu) gpu_mode=cpu ;;
        --help) usage; exit 0 ;;
        *) usage >&2; exit 2 ;;
    esac
done

open_notebook() {
    local url=$1
    printf '%s\n' "$url"
    if [[ "$open_browser" == false ]]; then
        return
    fi
    if command -v open >/dev/null 2>&1; then
        open "$url" || printf 'Open the URL above in your browser.\n' >&2
    elif command -v xdg-open >/dev/null 2>&1; then
        xdg-open "$url" || printf 'Open the URL above in your browser.\n' >&2
    fi
}

case "$mode" in
    help|-h|--help) usage; exit 0 ;;
    pilot|baby-version) notebook=low_label_segmentation_local.ipynb ;;
    full|adult|40y-old-adult-version|colab) notebook=low_label_segmentation_colab.ipynb ;;
    boundary) notebook=boundary_analysis.ipynb ;;
    review) notebook=boundary_review_100.ipynb ;;
    stop) ;;
    *) usage >&2; exit 2 ;;
esac

if [[ "$gpu_mode" != auto && "${notebook:-}" != low_label_segmentation_colab.ipynb ]]; then
    printf 'Use --gpu or --cpu with full mode.\n' >&2
    exit 2
fi

if ! command -v docker >/dev/null 2>&1 || ! docker compose version >/dev/null 2>&1; then
    printf 'Install Docker with the Compose plugin before using local modes.\n' >&2
    exit 1
fi

if ! docker info >/dev/null 2>&1; then
    if [[ "$mode" != stop && "$(uname -s)" == Darwin ]] && {
        docker desktop start --detach --timeout 5 >/dev/null 2>&1 || open -g -a Docker >/dev/null 2>&1
    }; then
        printf 'Waiting for Docker Desktop to start…\n' >&2
        for ((attempt=0; attempt<30; attempt++)); do
            if docker info >/dev/null 2>&1; then
                break
            fi
            sleep 2
        done
    fi
    if ! docker info >/dev/null 2>&1; then
        printf 'Docker Engine is unavailable. Start Docker Desktop or the Docker daemon and run this command again.\n' >&2
        exit 1
    fi
fi

LOW_LABEL_UID=$(id -u)
LOW_LABEL_GID=$(id -g)
export LOW_LABEL_UID LOW_LABEL_GID
compose=(docker compose --project-directory "$project_dir" -f "$project_dir/compose.yaml")
if [[ "$mode" == stop ]]; then
    "${compose[@]}" --profile gpu stop
    exit 0
fi

if [[ ! -f "$project_dir/$notebook" ]]; then
    printf 'Notebook not found: %s\n' "$project_dir/$notebook" >&2
    exit 1
fi

service=notebook
if [[ "$notebook" == low_label_segmentation_colab.ipynb ]]; then
    if [[ "$gpu_mode" == gpu ]] || {
        [[ "$gpu_mode" == auto ]] && {
            docker info --format '{{json .Runtimes}}' | grep -q '"nvidia"' ||
                { command -v nvidia-smi >/dev/null 2>&1 && nvidia-smi -L >/dev/null 2>&1; }
        }
    }; then
        service=notebook-gpu
        compose+=(--profile gpu)
    else
        printf 'Opening the full notebook for viewing on CPU. Training requires CUDA.\n' >&2
    fi
fi

"${compose[@]}" up --build --wait --wait-timeout 90 "$service"
port_mapping=$("${compose[@]}" port "$service" 8888)
token=$("${compose[@]}" exec -T "$service" python -c '
from jupyter_server.serverapp import list_running_servers
server = next(server for server in list_running_servers() if server["port"] == 8888)
print(server["token"])
')
open_notebook "http://$port_mapping/lab/tree/$notebook?token=$token"
