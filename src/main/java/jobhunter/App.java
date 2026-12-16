package jobhunter;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Coleta, filtra, registra e prepara a carta. Não envia candidatura: isso é sempre manual. */
public class App {

    private static final Path DATA = Path.of("data");

    public static void main(String[] args) throws IOException, InterruptedException {
        Tracker tracker = new Tracker(DATA.resolve("jobs.json"));
        switch (args.length == 0 ? "buscar" : args[0]) {
            case "buscar" -> searchAlone(true);
            case "ouvir" -> listen();
            case "abertas" -> Telegram.fromConfig().send(Telegram.openJobs(tracker.entries()));
            case "marcar" -> {
                require(args, 3, "marcar <n> <nova|aplicada|entrevista|rejeitada|descartada>");
                tracker.mark(Integer.parseInt(args[1]), Tracker.Status.valueOf(args[2].toUpperCase(Locale.ROOT)));
                save(tracker);
            }
            case "carta" -> {
                require(args, 2, "carta <n>");
                letter(tracker.find(Integer.parseInt(args[1])));
            }
            case "importar" -> {
                require(args, 2, "importar <arquivo.tsv>");
                importFile(tracker, Path.of(args[1]));
            }
            case "avisar" -> notifyNew(tracker, List.of());
            case "chatid" -> System.out.println(Telegram.chatIds());
            default -> throw new IllegalArgumentException("Comandos: buscar, ouvir, abertas, marcar, carta, importar, avisar, chatid");
        }
    }

    /** Fica esperando o "bom dia" no Telegram; quem mantém o processo de pé é o launchd. */
    private static void listen() throws InterruptedException {
        Telegram telegram = Telegram.fromConfig();
        long offset = 0;
        while (true) {
            try {
                var updates = telegram.poll(offset);
                offset = updates.next();
                if (updates.greeted()) {
                    // confirma a leitura antes de buscar, para um reinício não repetir a resposta
                    telegram.poll(offset);
                    telegram.send("Bom dia! Buscando vagas, leva um minuto.");
                    telegram.send(Telegram.openJobs(searchAlone(false).entries()));
                }
            } catch (IOException e) {
                System.out.println("ouvir: " + e.getMessage());
                Thread.sleep(30_000);
            }
        }
    }

    /** Uma busca por vez: a das 9h e a do "bom dia" são processos diferentes e gravam o mesmo histórico. */
    private static Tracker searchAlone(boolean notify) throws IOException, InterruptedException {
        Files.createDirectories(DATA);
        try (var file = FileChannel.open(DATA.resolve(".lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             var lock = file.lock()) {
            Tracker tracker = new Tracker(DATA.resolve("jobs.json"));
            search(tracker, notify);
            return tracker;
        }
    }

    private static void search(Tracker tracker, boolean notify) throws IOException, InterruptedException {
        Scorer scorer = new Scorer();
        int failed = 0;
        int added = 0;
        int last = tracker.entries().stream().mapToInt(Tracker.Entry::number).max().orElse(0);
        Sources catalog = new Sources();
        Map<String, Sources.Source> sources = catalog.all();
        for (var source : sources.entrySet()) {
            try {
                var jobs = source.getValue().fetch();
                int fromSource = 0;
                for (Job job : jobs) {
                    var result = scorer.score(job, Instant.now());
                    if (result.isPresent() && job.source().equals("Tecnoempleo") && !tracker.knows(job)) {
                        try {
                            job = catalog.withFullDescription(job);
                            result = scorer.score(job, Instant.now());
                        } catch (IOException e) {
                            // sem o texto completo não dá para filtrar; a vaga volta na próxima busca
                            System.out.println("sem página, fica para depois: " + job.url());
                            continue;
                        }
                    }
                    if (result.isPresent() && tracker.add(job, result.get(), LocalDate.now().toString())) fromSource++;
                }
                added += fromSource;
                System.out.printf("%-10s %3d lidas, %2d novas%n", source.getKey(), jobs.size(), fromSource);
            } catch (IOException e) {
                failed++;
                System.out.printf("%-10s FALHOU: %s%n", source.getKey(), e.getMessage());
            }
        }
        if (failed == sources.size()) throw new IOException("Todas as fontes falharam; nada foi alterado");
        save(tracker);
        System.out.println(added + " vagas novas. Abra data/vagas.html");
        if (notify && Telegram.configured()) {
            notifyNew(tracker, tracker.entries().stream().map(Tracker.Entry::number).filter(n -> n > last).toList());
        }
    }

    private static void notifyNew(Tracker tracker, List<Integer> added) throws IOException, InterruptedException {
        Telegram.notifyNew(tracker.entries(), added, DATA.resolve("avisar.txt"),
                text -> Telegram.fromConfig().send(text));
    }

    /**
     * Vagas vindas de alertas por e-mail ou candidaturas já feitas.
     * Uma por linha: status, site, título, empresa, local, url (separados por tab).
     */
    static void importFile(Tracker tracker, Path file) throws IOException {
        Scorer scorer = new Scorer();
        int added = 0;
        for (String line : Files.readAllLines(file)) {
            if (line.isBlank()) continue;
            String[] f = line.split("\t");
            if (f.length != 6) throw new IllegalArgumentException("Linha sem 6 colunas: " + line);
            Tracker.Status status = Tracker.Status.valueOf(f[0].toUpperCase(Locale.ROOT));
            Job job = new Job(f[1], f[2], f[3], f[4], f[5], "", null);
            // o que já foi enviado entra sempre; vaga nova passa pelo mesmo filtro da busca
            var result = status == Tracker.Status.NOVA
                    ? scorer.score(job, Instant.now())
                    : java.util.Optional.of(new Scorer.Result(0, java.util.List.of("importada"), java.util.List.of()));
            if (result.isPresent() && tracker.add(job, result.get(), LocalDate.now().toString(), status)) added++;
        }
        save(tracker);
        System.out.println(added + " importadas");
    }

    private static void save(Tracker tracker) throws IOException {
        tracker.save();
        Files.writeString(DATA.resolve("vagas.html"), Report.html(tracker.entries()));
    }

    private static void letter(Tracker.Entry entry) throws IOException {
        String template = Files.readString(Path.of("cartas", entry.language() + ".txt"));
        Path output = DATA.resolve("cartas").resolve("carta-" + entry.number() + ".txt");
        Files.createDirectories(output.getParent());
        // CREATE_NEW: não apaga uma carta que você já editou
        Files.writeString(output, template.replace("{puesto}", entry.title()).replace("{empresa}", entry.company()),
                java.nio.file.StandardOpenOption.CREATE_NEW);
        System.out.println(output + " criada. CV: cv/CV_" + entry.language().toUpperCase(Locale.ROOT) + ".pdf");
    }

    private static void require(String[] args, int length, String usage) {
        if (args.length != length) throw new IllegalArgumentException("Uso: " + usage);
    }
}
