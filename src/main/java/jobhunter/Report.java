package jobhunter;

import java.util.Comparator;
import java.util.List;

/** Página local com as vagas, melhores primeiro. O texto vem de terceiros, então tudo é escapado. */
public class Report {

    public static String html(List<Tracker.Entry> entries) {
        StringBuilder rows = new StringBuilder();
        entries.stream()
                .filter(e -> e.status() != Tracker.Status.DESCARTADA)
                .sorted(Comparator.comparing(Tracker.Entry::status)
                        .thenComparing(Tracker.Entry::score, Comparator.reverseOrder()))
                .forEach(e -> rows.append("<tr><td>%d</td><td>%d</td><td><a href=\"%s\">%s</a><br>%s</td><td>%s</td><td>%s<br><b>%s</b></td><td>%s<br>%s<br>%s</td></tr>\n"
                        .formatted(e.number(), e.score(), escape(e.url()), escape(e.title()), escape(e.company()),
                                escape(e.location()), escape(String.join(", ", e.reasons())),
                                escape(String.join(", ", e.warnings())), e.status(), escape(e.source()), e.foundOn())));
        return """
                <!DOCTYPE html>
                <html lang="pt"><head><meta charset="utf-8"><title>Vagas</title>
                <style>body{font-family:sans-serif;margin:24px}table{border-collapse:collapse;width:100%%}
                td,th{border:1px solid #ccc;padding:6px;text-align:left;vertical-align:top}</style></head><body>
                <h1>Vagas</h1><table>
                <tr><th>Nº</th><th>Pontos</th><th>Vaga</th><th>Local</th><th>Por quê / atenção</th><th>Status</th></tr>
                %s</table></body></html>
                """.formatted(rows);
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
