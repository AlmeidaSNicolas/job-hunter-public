#!/bin/sh
# Executado pelo launchd. O instalar.sh copia este arquivo para fora do projeto,
# para que uma pasta movida apareça no log. Uso: diario.sh <pasta do projeto>
# O projeto precisa estar no disco interno: o macOS bloqueia o launchd no SSD externo.
PROJETO="$1"
LOG="$HOME/Library/Logs/job-hunter/diario.log"
export JAVA_HOME="/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home"
export PATH="$JAVA_HOME/bin:/usr/bin:/bin:/usr/sbin:/sbin"
umask 077

log() { echo "$(date '+%Y-%m-%d %H:%M:%S') $*" >> "$LOG"; }

# apaga do texto os valores do .env e qualquer coisa com cara de token do Telegram
limpar() {
    awk -v env="$PROJETO/.env" '
        BEGIN { while ((getline l < env) > 0) { i = index(l, "="); v = substr(l, i + 1); gsub(/^[ \t]+|[ \t\r]+$/, "", v)
                if (i && l !~ /^#/ && length(v) > 3) secret[v] = 1 } }
        { for (v in secret) while ((i = index($0, v)) > 0) $0 = substr($0, 1, i - 1) "***" substr($0, i + length(v))
          gsub(/[0-9]+:[A-Za-z0-9_-]{30,}/, "***"); print }'
}

log "início"
if [ ! -x "$PROJETO/run.sh" ]; then
    log "FALHOU: projeto não encontrado em $PROJETO (a pasta foi movida?)"
    exit 1
fi
# logo depois de acordar, a rede pode demorar alguns segundos
i=0
while ! curl -s -m 5 -o /dev/null https://api.telegram.org && [ $i -lt 30 ]; do sleep 10; i=$((i + 1)); done

saida=$("$PROJETO/run.sh" buscar 2>&1)
codigo=$?
printf '%s\n' "$saida" | limpar >> "$LOG"
log "fim (código $codigo)"
exit $codigo
