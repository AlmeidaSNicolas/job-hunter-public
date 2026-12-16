package jobhunter;

import org.junit.jupiter.api.Test;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

class SourcesTest {

    @Test
    void readsFullDescriptionFromJobPage() throws IOException {
        String page = "<script type=\"application/ld+json\">{\"@type\":\"JobPosting\",\"description\":\"<p>Mínimo 4-5\naños</p>\"}</script>";
        assertEquals("Mínimo 4-5 años", Sources.parseJobPosting(page));
        assertThrows(IOException.class, () -> Sources.parseJobPosting("<html></html>"));
    }

    @Test
    void readsRssAndRefusesDoctype() throws IOException {
        String item = "<rss><channel><item><title>Java Junior</title><link>https://example.com/a</link>"
                + "<description><![CDATA[<b>Empresa:</b> Acme <b>Provincia:</b> Valencia <b>Población:</b> x]]></description></item></channel></rss>";
        Job job = Sources.parseRss(item.getBytes()).getFirst();
        assertEquals("Acme", job.company());
        assertEquals("Valencia, España", job.location());
        String evil = "<!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><rss/>";
        assertThrows(IOException.class, () -> Sources.parseRss(evil.getBytes()));
    }
}
