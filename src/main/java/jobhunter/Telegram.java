package jobhunter;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Aviso no Telegram: só as vagas novas, com link para cada uma. */
public class Telegram {

    private static final int LIMIT = 4000; // o Telegram aceita até 4096 por mensagem

    // vagas das últimas 24h com Candidatura simplificada (f_AL); quem clica em enviar é você.
    // O local vai por geoId: com a conta logada, o LinkedIn pode ignorar o nome escrito.
    private static final String LINKEDIN = "https://www.linkedin.com/jobs/search/?f_AL=true&f_TPR=r86400&f_E=2%2C3&keywords=java&geoId=";
    private static final String LINKEDIN_SEARCHES = "🔎 <b>Procurar no LinkedIn</b> (últimas 24h)\n"
            + link(LINKEDIN + "105646813&f_WT=2", "Espanha remoto");

    private final String token;
    private final String chatId;

    private Telegram(String token, String chatId) {
        this.token = token;
        this.chatId = chatId;
    }

    static boolean configured() {
        return Config.get("TELEGRAM_BOT_TOKEN") != null && Config.get("TELEGRAM_CHAT_ID") != null;
    }

    static Telegram fromConfig() {
        if (!configured()) {
            throw new IllegalStateException("Faltam TELEGRAM_BOT_TOKEN e TELEGRAM_CHAT_ID no arquivo .env");
        }
        return new Telegram(Config.get("TELEGRAM_BOT_TOKEN"), Config.get("TELEGRAM_CHAT_ID"));
    }

    @FunctionalInterface
    interface Sender {
        void send(String text) throws IOException, InterruptedException;
    }

    /**
     * Manda só o que ainda não foi avisado; sem vaga nova, não manda nada.
     * Os números ficam no arquivo até o envio dar certo, para uma falha de rede não perder vaga.
     */
    static void notifyNew(List<Tracker.Entry> entries, Collection<Integer> added, Path pending, Sender sender)
            throws IOException, InterruptedException {
        Set<Integer> numbers = new LinkedHashSet<>();
        if (Files.exists(pending)) {
            for (String line : Files.readAllLines(pending)) {
                if (!line.isBlank()) numbers.add(Integer.parseInt(line.trim()));
            }
        }
        numbers.addAll(added);
        List<Tracker.Entry> news = entries.stream()
                .filter(e -> numbers.contains(e.number()) && e.status() == Tracker.Status.NOVA)
                .toList();
        if (news.isEmpty()) {
            Files.deleteIfExists(pending);
            return;
        }
        Files.createDirectories(pending.toAbsolutePath().getParent());
        Files.write(pending, news.stream().map(e -> String.valueOf(e.number())).toList());
        sender.send(message(news));
        Files.delete(pending);
    }

    /** Uma vaga por bloco, júnior primeiro, em HTML do Telegram. */
    static String message(List<Tracker.Entry> news) {
        return message(news.size() == 1 ? "1 vaga nova" : news.size() + " vagas novas", news);
    }

    /** Resposta ao "bom dia": tudo que ainda está em aberto, novo ou não. */
    static String openJobs(List<Tracker.Entry> entries) {
        List<Tracker.Entry> open = entries.stream()
                .filter(e -> e.status() == Tracker.Status.NOVA)
                .toList();
        return message("Bom dia! " + (open.size() == 1 ? "1 vaga em aberto" : open.size() + " vagas em aberto"), open);
    }

    private static String message(String header, List<Tracker.Entry> news) {
        StringBuilder text = new StringBuilder("☕ <b>").append(header).append("</b>\n");
        section(text, "🟢 <b>JÚNIOR</b>", news, Scorer.JUNIOR_LEVEL);
        section(text, "🔵 <b>PLENO</b>", news, Scorer.MID_LEVEL);
        // registradas antes de o filtro anotar o nível
        section(text, "⚪ <b>SEM NÍVEL ANOTADO</b>", news.stream()
                .filter(e -> !e.reasons().contains(Scorer.JUNIOR_LEVEL) && !e.reasons().contains(Scorer.MID_LEVEL))
                .toList(), null);
        return text.append("\n━━━━━━━━━━\n").append(LINKEDIN_SEARCHES).toString();
    }

    private static void section(StringBuilder text, String heading, List<Tracker.Entry> news, String level) {
        List<Tracker.Entry> jobs = news.stream()
                .filter(e -> level == null || e.reasons().contains(level))
                .sorted(Comparator.comparingInt(Tracker.Entry::score).reversed())
                .toList();
        if (jobs.isEmpty()) return;
        text.append("\n").append(heading).append("\n");
        for (Tracker.Entry e : jobs) {
            text.append("\n<b>").append(link(e.url(), e.title())).append("</b>\n")
                    .append("🏢 ").append(escape(e.company().isBlank() ? "empresa não informada" : e.company())).append("\n")
                    .append("📍 ").append(escape(place(e.location()))).append("\n");
            if (!e.warnings().isEmpty()) {
                text.append("⚠️ ").append(escape(String.join("; ", e.warnings()))).append("\n");
            }
            text.append("<i>").append(escape(e.source())).append(" · #").append(e.number()).append("</i>\n");
        }
    }

    /** Há vaga que lista dezenas de países; no celular basta saber se a Espanha está neles. */
    static String place(String location) {
        if (location.isBlank()) return "local não informado";
        String[] parts = location.split(",\\s*");
        if (parts.length <= 3) return location;
        boolean spain = location.contains("Spain") || location.contains("España");
        return (spain ? "Spain" : parts[0]) + " e mais " + (parts.length - 1) + " locais";
    }

    private static String link(String url, String label) {
        return "<a href=\"" + escape(url) + "\">" + escape(label) + "</a>";
    }

    // o texto vem de terceiros
    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** Divide em mensagens sem cortar linhas ao meio. */
    static List<String> chunks(String text) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : text.split("\n", -1)) {
            String piece = line.length() > LIMIT - 1 ? line.substring(0, LIMIT - 1) : line;
            if (current.length() + piece.length() + 1 > LIMIT) {
                parts.add(current.toString());
                current.setLength(0);
            }
            current.append(piece).append('\n');
        }
        parts.add(current.toString());
        return parts;
    }

    void send(String text) throws IOException, InterruptedException {
        for (String part : chunks(text)) {
            String form = "chat_id=" + encode(chatId) + "&disable_web_page_preview=true&parse_mode=HTML&text=" + encode(part);
            JsonNode answer = call(token, "sendMessage", form);
            // a resposta do Telegram vai para o log: é a prova de que a mensagem saiu
            System.out.println("Telegram respondeu ok=" + answer.path("ok").asBoolean()
                    + " message_id=" + answer.path("result").path("message_id").asLong());
        }
    }

    record Updates(long next, boolean greeted) {
    }

    // mensagem antiga não vale: o Mac pode ter ficado desligado desde ontem
    private static final Duration GREETING_MAX_AGE = Duration.ofHours(12);

    /** Espera até 50 s por mensagens novas. */
    Updates poll(long offset) throws IOException, InterruptedException {
        JsonNode answer = call(token, "getUpdates", "timeout=50&offset=" + offset, Duration.ofSeconds(70));
        return read(answer.path("result"), offset, chatId, Instant.now());
    }

    /** Só o dono do chat é atendido; qualquer pessoa pode mandar mensagem a um bot. */
    static Updates read(JsonNode updates, long offset, String chatId, Instant now) {
        boolean greeted = false;
        for (JsonNode update : updates) {
            offset = Math.max(offset, update.path("update_id").asLong() + 1);
            JsonNode message = update.path("message");
            if (message.path("chat").path("id").asText().equals(chatId)
                    && isGreeting(message.path("text").asText())
                    && Instant.ofEpochSecond(message.path("date").asLong()).isAfter(now.minus(GREETING_MAX_AGE))) {
                greeted = true;
            }
        }
        return new Updates(offset, greeted);
    }

    static boolean isGreeting(String text) {
        return text.strip().toLowerCase(Locale.ROOT).matches("(?s)(bom\\s*dia|buenos d[ií]as)\\b.*");
    }

    /** Mande qualquer mensagem ao bot antes de rodar isto. */
    static String chatIds() throws IOException, InterruptedException {
        String token = Config.get("TELEGRAM_BOT_TOKEN");
        if (token == null) throw new IllegalStateException("Falta TELEGRAM_BOT_TOKEN no arquivo .env");
        List<String> chats = new ArrayList<>();
        for (JsonNode update : call(token, "getUpdates", "").path("result")) {
            JsonNode chat = update.path("message").path("chat");
            String line = chat.path("id").asText("") + " " + chat.path("first_name").asText("");
            if (!line.isBlank() && !chats.contains(line)) chats.add(line);
        }
        return chats.isEmpty() ? "Nenhuma conversa: mande um oi para o bot e rode de novo" : String.join("\n", chats);
    }

    private static JsonNode call(String token, String method, String form) throws IOException, InterruptedException {
        return call(token, method, form, Duration.ofSeconds(30));
    }

    private static JsonNode call(String token, String method, String form, Duration timeout)
            throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.telegram.org/bot" + token + "/" + method))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .timeout(timeout)
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build();
        HttpResponse<String> response;
        try (HttpClient http = HttpClient.newHttpClient()) {
            response = http.send(request, HttpResponse.BodyHandlers.ofString());
        }
        if (response.statusCode() != 200) {
            // a URL tem o token, por isso ela nunca entra na mensagem de erro
            throw new IOException("Telegram respondeu HTTP " + response.statusCode() + " em " + method);
        }
        return new ObjectMapper().readTree(response.body());
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
