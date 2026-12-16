package jobhunter;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Histórico das vagas em data/jobs.json: não repete vaga e guarda o status de cada candidatura. */
public class Tracker {

    public enum Status { NOVA, APLICADA, ENTREVISTA, REJEITADA, DESCARTADA }

    public record Entry(int number, String key, Status status, int score, List<String> reasons, List<String> warnings,
                        String source, String title, String company, String location, String url,
                        String language, String foundOn) {
        Entry withStatus(Status newStatus) {
            return new Entry(number, key, newStatus, score, reasons, warnings, source, title, company,
                    location, url, language, foundOn);
        }
    }

    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private final Path file;
    private final List<Entry> entries;

    public Tracker(Path file) throws IOException {
        this.file = file;
        // um arquivo corrompido deve parar o programa, nunca ser sobrescrito por um vazio
        this.entries = Files.exists(file)
                ? new ArrayList<>(json.readValue(file.toFile(), new TypeReference<List<Entry>>() { }))
                : new ArrayList<>();
    }

    public static String key(String company, String title) {
        return normalize(company) + "|" + normalize(title);
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", " ").trim();
    }

    /** Devolve false se a vaga (mesma empresa e título) já era conhecida. */
    public boolean knows(Job job) {
        String key = key(job.company(), job.title());
        return entries.stream().anyMatch(e -> e.key().equals(key));
    }

    public boolean add(Job job, Scorer.Result result, String today) {
        return add(job, result, today, Status.NOVA);
    }

    public boolean add(Job job, Scorer.Result result, String today, Status status) {
        String key = key(job.company(), job.title());
        if (entries.stream().anyMatch(e -> e.key().equals(key))) return false;
        int number = entries.stream().mapToInt(Entry::number).max().orElse(0) + 1;
        String language = job.description().matches("(?is).*\\b(experiencia|desarrollador|conocimientos)\\b.*") ? "es" : "en";
        entries.add(new Entry(number, key, status, result.score(), result.reasons(), result.warnings(),
                job.source(), job.title(), job.company(), job.location(), job.url(), language, today));
        return true;
    }

    public Entry find(int number) {
        return entries.stream().filter(e -> e.number() == number).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Não existe vaga número " + number));
    }

    public void mark(int number, Status status) {
        Entry entry = find(number);
        entries.set(entries.indexOf(entry), entry.withStatus(status));
    }

    public List<Entry> entries() {
        return List.copyOf(entries);
    }

    public void save() throws IOException {
        Files.createDirectories(file.toAbsolutePath().getParent());
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        json.writeValue(temp.toFile(), entries);
        Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
}
