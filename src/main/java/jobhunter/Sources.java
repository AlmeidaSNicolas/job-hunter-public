package jobhunter;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.w3c.dom.Element;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Pattern;

/** APIs públicas de vagas. Nenhuma requisição leva dado pessoal. */
public class Sources {

    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(15))
            .build();
    private final ObjectMapper json = new ObjectMapper();

    @FunctionalInterface
    public interface Source {
        List<Job> fetch() throws IOException, InterruptedException;
    }

    public Map<String, Source> all() {
        Map<String, Source> sources = new LinkedHashMap<>();
        sources.put("Remotive", () -> map(get("https://remotive.com/api/remote-jobs?search=java").path("jobs"),
                n -> job("Remotive", n, "title", "company_name", text(n, "candidate_required_location"),
                        "url", "description", date(text(n, "publication_date")))));
        sources.put("Jobicy", () -> map(get("https://jobicy.com/api/v2/remote-jobs?count=100&tag=java").path("jobs"),
                n -> job("Jobicy", n, "jobTitle", "companyName", text(n, "jobGeo"),
                        "url", "jobDescription", date(text(n, "pubDate")))));
        sources.put("RemoteOK", () -> map(get("https://remoteok.com/api?tags=java"),
                n -> job("RemoteOK", n, "position", "company", text(n, "location"),
                        "url", "description", date(text(n, "date")))));
        sources.put("Arbeitnow", () -> map(get("https://www.arbeitnow.com/api/job-board-api").path("data"),
                n -> job("Arbeitnow", n, "title", "company_name", text(n, "location"),
                        "url", "description", Instant.ofEpochSecond(n.path("created_at").asLong()))));
        sources.put("Himalayas", this::himalayas);

        sources.put("Tecnoempleo", this::tecnoempleo);

        // InfoJobs exige um app registrado em developer.infojobs.net.
        String infoJobsId = Config.get("INFOJOBS_CLIENT_ID");
        String infoJobsSecret = Config.get("INFOJOBS_CLIENT_SECRET");
        if (infoJobsId != null && infoJobsSecret != null) {
            sources.put("InfoJobs", () -> infoJobs(infoJobsId, infoJobsSecret));
        }

        // Adzuna cobre a Espanha, mas exige chave gratuita (developer.adzuna.com).
        String id = Config.get("ADZUNA_APP_ID");
        String key = Config.get("ADZUNA_APP_KEY");
        if (id != null && key != null) {
            sources.put("Adzuna", () -> map(get("https://api.adzuna.com/v1/api/jobs/es/search/1?app_id=" + id
                            + "&app_key=" + key + "&what=java&results_per_page=50&sort_by=date&max_days_old=45").path("results"),
                    n -> new Job("Adzuna", clean(text(n, "title")), n.path("company").path("display_name").asText(""),
                            n.path("location").path("display_name").asText("") + ", España",
                            text(n, "redirect_url"), clean(text(n, "description")), date(text(n, "created")))));
        }
        return sources;
    }

    /** Vêm 20 vagas por página; 10 páginas bastam sem abusar da API. */
    private List<Job> himalayas() throws IOException, InterruptedException {
        List<Job> jobs = new ArrayList<>();
        for (int page = 1; page <= 10; page++) {
            jobs.addAll(map(get("https://himalayas.app/jobs/api/search?q=java&page=" + page).path("jobs"),
                    n -> job("Himalayas", n, "title", "companyName", joined(n.path("locationRestrictions")),
                            "applicationLink", "description", Instant.ofEpochSecond(n.path("pubDate").asLong()))));
            Thread.sleep(500);
        }
        return jobs;
    }

    private List<Job> tecnoempleo() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://www.tecnoempleo.com/alertas-empleo-rss.php?te=java"))
                .header("User-Agent", "job-hunter").timeout(Duration.ofSeconds(30)).build();
        HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode());
        }
        return parseRss(response.body());
    }

    /** O feed corta a descrição; a exigência de anos costuma ficar no fim, só na página da vaga. */
    Job withFullDescription(Job job) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(job.url()))
                .header("User-Agent", "job-hunter").timeout(Duration.ofSeconds(30)).build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode());
        }
        Thread.sleep(1000);
        return new Job(job.source(), job.title(), job.company(), job.location(), job.url(),
                job.description() + " " + parseJobPosting(response.body()), job.published());
    }

    /** Lê a descrição do bloco JSON-LD "JobPosting" da página. */
    static String parseJobPosting(String html) throws IOException {
        var blocks = Pattern.compile("(?s)<script type=\"application/ld\\+json\">(.*?)</script>").matcher(html);
        ObjectMapper lenient = JsonMapper.builder().enable(JsonReadFeature.ALLOW_UNESCAPED_CONTROL_CHARS).build();
        while (blocks.find()) {
            JsonNode node = lenient.readTree(blocks.group(1));
            if ("JobPosting".equals(node.path("@type").asText())) {
                return clean(node.path("description").asText(""));
            }
        }
        throw new IOException("página sem a descrição da vaga");
    }

    static List<Job> parseRss(byte[] xml) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            // o XML vem de fora: sem DTD não há XXE
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            var items = factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml)).getElementsByTagName("item");
            List<Job> jobs = new ArrayList<>();
            for (int i = 0; i < items.getLength(); i++) {
                Element item = (Element) items.item(i);
                String description = clean(child(item, "description"));
                jobs.add(new Job("Tecnoempleo", clean(child(item, "title")), between(description, "Empresa:", "Provincia:"),
                        between(description, "Provincia:", "Población:") + ", España",
                        child(item, "link").trim(), description, null));
            }
            return jobs;
        } catch (ParserConfigurationException | SAXException e) {
            throw new IOException("feed ilegível: " + e.getMessage(), e);
        }
    }

    private static String child(Element item, String tag) {
        var nodes = item.getElementsByTagName(tag);
        return nodes.getLength() == 0 ? "" : nodes.item(0).getTextContent();
    }

    private static String between(String text, String start, String end) {
        int from = text.indexOf(start);
        int to = text.indexOf(end);
        return from < 0 || to < from ? "" : text.substring(from + start.length(), to).trim();
    }

    /** Escrito a partir da documentação; ainda não testado com credenciais reais. */
    private List<Job> infoJobs(String id, String secret) throws IOException, InterruptedException {
        String basic = Base64.getEncoder().encodeToString((id + ":" + secret).getBytes(StandardCharsets.UTF_8));
        HttpRequest request = HttpRequest.newBuilder(URI.create("https://api.infojobs.net/api/9/offer?q=java"))
                .header("Authorization", "Basic " + basic)
                .header("User-Agent", "job-hunter").timeout(Duration.ofSeconds(30)).build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode());
        }
        return map(json.readTree(response.body()).path("offers"), n -> new Job("InfoJobs", clean(text(n, "title")),
                n.path("author").path("name").asText(""),
                text(n, "city") + ", " + n.path("province").path("value").asText("") + ", España",
                text(n, "link"),
                clean(text(n, "requirementMin") + " Experiencia: " + n.path("experienceMin").path("value").asText("")
                        + " " + n.path("teleworking").path("value").asText("")),
                date(text(n, "published"))));
    }

    private JsonNode get(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", "job-hunter")
                .timeout(Duration.ofSeconds(30))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IOException("HTTP " + response.statusCode());
        }
        return json.readTree(response.body());
    }

    private static List<Job> map(JsonNode items, Function<JsonNode, Job> mapper) throws IOException {
        if (!items.isArray()) {
            throw new IOException("resposta em formato inesperado");
        }
        List<Job> jobs = new ArrayList<>();
        for (JsonNode item : items) {
            Job job = mapper.apply(item);
            // o primeiro item do RemoteOK é um aviso legal, sem título
            if (!job.title().isBlank() && job.url().startsWith("http")) {
                jobs.add(job);
            }
        }
        return jobs;
    }

    private static Job job(String source, JsonNode n, String title, String company, String location,
                           String url, String description, Instant published) {
        return new Job(source, clean(text(n, title)), clean(text(n, company)), clean(location),
                text(n, url), clean(text(n, description)), published);
    }

    private static String text(JsonNode node, String field) {
        return node.path(field).asText("");
    }

    private static String joined(JsonNode array) {
        List<String> values = new ArrayList<>();
        array.forEach(v -> values.add(v.asText()));
        return values.isEmpty() ? "Worldwide" : String.join(", ", values);
    }

    static String clean(String html) {
        return html.replaceAll("<[^>]+>", " ")
                .replace("&nbsp;", " ").replace("&#39;", "'").replace("&quot;", "\"")
                .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")
                .replaceAll("\\s+", " ").trim();
    }

    /** Devolve null quando a data não vem ou não dá para ler; a vaga não é descartada por isso. */
    static Instant date(String value) {
        try {
            return value.matches(".*(Z|[+-]\\d\\d:?\\d\\d)$")
                    ? OffsetDateTime.parse(value).toInstant()
                    : LocalDateTime.parse(value).toInstant(ZoneOffset.UTC);
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }
}
