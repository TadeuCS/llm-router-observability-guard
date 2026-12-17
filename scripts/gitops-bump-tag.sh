#!/usr/bin/env bash
# Uso: gitops-bump-tag.sh <manifest> <image-repo> <tag>
# Troca a imagem do container "backend" por <image-repo>:<tag>, preservando o resto da linha.
# Sai com 1 se o container/linha de image nao for encontrado (nunca falha em silencio).
# Idempotente: se a tag ja for a mesma, sai com 0 sem alterar o arquivo (o job nao faz commit).
set -euo pipefail

if [[ $# -ne 3 ]]; then
  echo "uso: $0 <manifest> <image-repo> <tag>" >&2
  exit 2
fi
manifest=$1 repo=$2 tag=$3
[[ -f "$manifest" ]] || { echo "manifesto nao encontrado: $manifest" >&2; exit 2; }

tmp=$(mktemp)
trap 'rm -f "$tmp"' EXIT

awk -v img="$repo:$tag" '
  /^[[:space:]]*-[[:space:]]*name:[[:space:]]*backend[[:space:]]*$/ { in_backend = 1 }
  in_backend && /^[[:space:]]*image:[[:space:]]/ {
    sub(/image:[[:space:]]*[^[:space:]]+/, "image: " img); in_backend = 0; found = 1
  }
  { print }
  END { if (!found) exit 3 }
' "$manifest" >"$tmp" || { echo "linha image do container backend nao encontrada em $manifest" >&2; exit 1; }

if cmp -s "$manifest" "$tmp"; then
  echo "tag ja atualizada ($repo:$tag); nada a fazer"
else
  cat "$tmp" >"$manifest"
  echo "imagem atualizada para $repo:$tag"
fi
