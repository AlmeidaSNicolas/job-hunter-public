package jobhunter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TelegramTest {


    private Job job(String title, String location, String description) {
        return new Job("test", title, "Acme", location, "https://example.com/1", description, null);
    }

    private static final Scorer.Result JUNIOR = new Scorer.Result(1, List.of("júnior"), List.of());

    private Tracker tracker(Path dir) throws IOException {
        Tracker tracker = new Tracker(dir.resolve("jobs.json"));
        tracker.add(job("Java Old", "Spain", ""), JUNIOR, "2026-12-13");
        tracker.add(job("Java <New> & co", "Spain", ""), JUNIOR, "2026-12-14");
        return tracker;
    }

    @Test
    void sendsOnlyNewJobsWithEscapedTextAndGeoIdLinks(@TempDir Path dir) throws Exception {
        List<String> sent = new ArrayList<>();
        Telegram.notifyNew(tracker(dir).entries(), List.of(2), dir.resolve("avisar.txt"), sent::add);
        String text = String.join("", sent);
        assertEquals(1, sent.size());
        assertTrue(text.contains("1 vaga nova") && text.contains("Java &lt;New&gt; &amp; co"), text);
        assertFalse(text.contains("Java Old"), text);
        for (String geoId : List.of("geoId=105646813&amp;f_WT=2")) {
            assertTrue(text.contains(geoId), geoId);
        }
        assertFalse(text.contains("location="), text);
        assertFalse(Files.exists(dir.resolve("avisar.txt")));
    }

    @Test
    void sendsNothingWithoutNewJobs(@TempDir Path dir) throws Exception {
        Telegram.notifyNew(tracker(dir).entries(), List.of(), dir.resolve("avisar.txt"), text -> fail(text));
    }

    @Test
    void keepsJobsForTheNextRunWhenSendingFails(@TempDir Path dir) throws Exception {
        Path pending = dir.resolve("avisar.txt");
        var entries = tracker(dir).entries();
        assertThrows(IOException.class, () -> Telegram.notifyNew(entries, List.of(2), pending, text -> {
            throw new IOException("sem rede");
        }));
        List<String> sent = new ArrayList<>();
        Telegram.notifyNew(entries, List.of(), pending, sent::add);
        assertTrue(sent.get(0).contains("Java &lt;New&gt;"));
    }

    @Test
    void shortensLongCountryListsAndSplitsLongMessages() {
        assertEquals("Spain e mais 3 locais", Telegram.place("Albania, Andorra, Spain, Sweden"));
        assertTrue(Telegram.chunks(("x".repeat(100) + "\n").repeat(100)).stream().allMatch(c -> c.length() <= 4000));
    }

    @Test
    void answersOnlyARecentGreetingFromTheOwner() throws Exception {
        var now = java.time.Instant.ofEpochSecond(1_000_000);
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        String update = "[{\"update_id\":7,\"message\":{\"chat\":{\"id\":%d},\"date\":%d,\"text\":\"%s\"}}]";
        var ok = Telegram.read(mapper.readTree(update.formatted(42, 999_000, "Bom dia!")), 0, "42", now);
        org.junit.jupiter.api.Assertions.assertTrue(ok.greeted());
        org.junit.jupiter.api.Assertions.assertEquals(8, ok.next());
        for (String ignored : java.util.List.of(update.formatted(99, 999_000, "bom dia"),
                update.formatted(42, 900_000, "bom dia"), update.formatted(42, 999_000, "oi"))) {
            org.junit.jupiter.api.Assertions.assertFalse(
                    Telegram.read(mapper.readTree(ignored), 0, "42", now).greeted(), ignored);
        }
    }
}
