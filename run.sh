#!/bin/sh
# Uso: ./run.sh buscar | marcar <n> <status> | carta <n>
cd "$(dirname "$0")" || exit 1
./mvnw -q compile exec:java -Dexec.args="${*:-buscar}"
