package jobhunter;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TrackerTest {


    private Job job(String title, String location, String description) {
        return new Job("test", title, "Acme", location, "https://example.com/1", description, null);
    }

    @Test
    void sameJobIsNotAddedTwiceAndStatusSurvivesReload(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("jobs.json");
        Tracker tracker = new Tracker(file);
        var result = new Scorer.Result(1, List.of(), List.of());
        assertTrue(tracker.add(job("Java Developer", "Spain", ""), result, "2026-12-14"));
        assertFalse(tracker.add(job("JAVA developer!", "Madrid", ""), result, "2026-12-14"));
        tracker.mark(1, Tracker.Status.APLICADA);
        tracker.save();
        assertEquals(Tracker.Status.APLICADA, new Tracker(file).find(1).status());
    }

    @Test
    void corruptHistoryIsNotOverwritten(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("jobs.json"), "{broken");
        assertThrows(IOException.class, () -> new Tracker(file));
    }
}
