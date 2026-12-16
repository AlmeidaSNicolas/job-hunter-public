package jobhunter;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Chaves e tokens: variável de ambiente ou arquivo .env (fora do git). Nunca são impressos. */
final class Config {

    static String get(String name) {
        String value = System.getenv(name);
        if (value != null && !value.isBlank()) return value;
        Path env = Path.of(".env");
        if (!Files.exists(env)) return null;
        try {
            return Files.readAllLines(env).stream()
                    .filter(line -> line.startsWith(name + "="))
                    .map(line -> line.substring(name.length() + 1).trim())
                    .filter(v -> !v.isEmpty())
                    .findFirst().orElse(null);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
