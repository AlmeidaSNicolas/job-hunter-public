#!/bin/sh
# Agenda a busca diária às 9h. Rode de novo depois de mudar o diario.sh.
set -e
PROJETO=$(cd "$(dirname "$0")/.." && pwd)
LABEL=dev.jobhunter
DESTINO="$HOME/Library/Application Support/job-hunter"
PLIST="$HOME/Library/LaunchAgents/$LABEL.plist"
mkdir -p "$DESTINO" "$HOME/Library/Logs/job-hunter" "$HOME/Library/LaunchAgents"
cp "$PROJETO/agendar/diario.sh" "$DESTINO/diario.sh"
cat > "$PLIST" <<PLIST_FIM
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
    <key>Label</key><string>$LABEL</string>
    <key>ProgramArguments</key><array>
        <string>/bin/sh</string>
        <string>$DESTINO/diario.sh</string>
        <string>$PROJETO</string>
    </array>
    <key>StartCalendarInterval</key><dict><key>Hour</key><integer>9</integer><key>Minute</key><integer>0</integer></dict>
    <key>StandardErrorPath</key><string>$HOME/Library/Logs/job-hunter/launchd.log</string>
</dict></plist>
PLIST_FIM
plutil -lint "$PLIST"
launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null || true
launchctl bootstrap "gui/$(id -u)" "$PLIST"
OUVIR=$LABEL.ouvir
OUVIR_PLIST="$HOME/Library/LaunchAgents/$OUVIR.plist"
cat > "$OUVIR_PLIST" <<PLIST_FIM
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0"><dict>
    <key>Label</key><string>$OUVIR</string>
    <key>ProgramArguments</key><array>
        <string>/bin/sh</string>
        <string>$PROJETO/run.sh</string>
        <string>ouvir</string>
    </array>
    <key>EnvironmentVariables</key><dict>
        <key>JAVA_HOME</key><string>/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home</string>
    </dict>
    <key>RunAtLoad</key><true/>
    <key>KeepAlive</key><true/>
    <key>ThrottleInterval</key><integer>60</integer>
    <key>StandardOutPath</key><string>$HOME/Library/Logs/job-hunter/ouvir.log</string>
    <key>StandardErrorPath</key><string>$HOME/Library/Logs/job-hunter/ouvir.log</string>
</dict></plist>
PLIST_FIM
plutil -lint "$OUVIR_PLIST"
launchctl bootout "gui/$(id -u)/$OUVIR" 2>/dev/null || true
launchctl bootstrap "gui/$(id -u)" "$OUVIR_PLIST"
echo "Escutando o 'bom dia' no Telegram. Log: $HOME/Library/Logs/job-hunter/ouvir.log"
echo "Agendado para as 9h. Log: $HOME/Library/Logs/job-hunter/diario.log"
