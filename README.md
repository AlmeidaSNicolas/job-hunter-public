# job-hunter

Looks for junior and mid-level Java jobs on public APIs and RSS feeds, scores them, skips repeats and sends only the new ones to Telegram. It never applies on your behalf.

```
sources (APIs, RSS) → Scorer (filter and score) → Tracker (history)
                                                   ├→ data/vagas.html
                                                   └→ Telegram (new jobs only)
```

Java 21, no frameworks. Tests: `./mvnw test`.

## Setup

1. Copy `.env.example` to `.env`.
2. Create a bot with @BotFather and set `TELEGRAM_BOT_TOKEN`. Send it a message, run `./run.sh chatid` and set `TELEGRAM_CHAT_ID`.
3. Optional: free Adzuna keys (developer.adzuna.com) and `PREFERRED_REGION`.

## Commands

```bash
./run.sh buscar              # search and build data/vagas.html
./run.sh marcar 3 aplicada   # nova, aplicada, entrevista, rejeitada, descartada
./run.sh carta 3             # cover letter draft in data/cartas/
./run.sh ouvir               # answer "bom dia" on Telegram with the open jobs
./agendar/instalar.sh        # macOS: daily run at 9:00 and the listener
```

The command names and messages are in Portuguese.

Sources: Remotive, Jobicy, RemoteOK, Arbeitnow, Himalayas, Tecnoempleo, Adzuna and InfoJobs (not yet tested with real credentials).
