#!/usr/bin/env sh
# Crée un projet à partir du template, en une commande (pas besoin de cloner à la main) :
#   curl -fsSL https://raw.githubusercontent.com/gontran-anson/hexagomal-springboot-template/main/create.sh | sh -s mon-projet
# Télécharge le template dans ./mon-projet puis lance l'assistant (./hexa init). Prérequis : git, Java 17+.
set -eu

TEMPLATE=https://github.com/gontran-anson/hexagomal-springboot-template.git
NAME="${1:-}"
if [ -z "$NAME" ]; then
  printf '  ? Dossier du projet [mon-projet] : ' > /dev/tty
  read -r NAME < /dev/tty
  NAME="${NAME:-mon-projet}"
fi

command -v git  > /dev/null || { echo "git est requis." >&2; exit 1; }
command -v java > /dev/null || { echo "Java 17+ est requis." >&2; exit 1; }
[ -e "$NAME" ] && { echo "« $NAME » existe déjà : choisir un autre nom." >&2; exit 1; }

git clone -q --depth 1 "$TEMPLATE" "$NAME"
cd "$NAME"
# Les questions se lisent au clavier, pas dans le pipe de curl.
exec ./hexa init < /dev/tty
