package jobhunter;

import java.time.Instant;

/** Uma vaga já normalizada, venha de onde vier. */
public record Job(String source, String title, String company, String location,
                  String url, String description, Instant published) {
}
