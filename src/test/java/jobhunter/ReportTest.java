package jobhunter;

import org.junit.jupiter.api.Test;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReportTest {

    @Test
    void reportEscapesThirdPartyText() {
        var entry = new Tracker.Entry(1, "k", Tracker.Status.NOVA, 1, List.of(), List.of(), "test",
                "<script>", "A", "Spain", "https://example.com", "es", "2026-12-14");
        assertFalse(Report.html(List.of(entry)).contains("<script>"));
    }
}
