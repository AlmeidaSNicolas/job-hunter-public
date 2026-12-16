package jobhunter;

import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScorerTest {

    private final Scorer scorer = new Scorer();
    private final Instant now = Instant.parse("2026-12-14T00:00:00Z");

    private Job job(String title, String location, String description) {
        return new Job("test", title, "Acme", location, "https://example.com/1", description, now);
    }

    @Test
    void onlyJavaDeveloperJuniorOrMid() {
        for (String title : List.of("DBA Oracle Cloud / Java", "Data Engineer PowerCenter Java Azure",
                "JAVA Developer (Intern)", "Junior Application Support Engineer (Java)", "Becario/a Programador/a Java", "Prácticas- Desarrollo Java", "Backend Engineer")) {
            assertTrue(scorer.score(job(title, "Spain", "java java Spring Boot"), now).isEmpty(), title);
        }
        assertTrue(scorer.score(job("Junior Java Developer", "Spain", ""), now).isPresent());
    }

    @Test
    void discardsUsOnlyJobsThatDoNotSponsor() {
        assertTrue(scorer.score(job("Junior Java Engineer", "United States", "We do not sponsor work authorizations"), now).isEmpty());
        assertTrue(scorer.score(job("Junior Java Engineer", "Spain", "No visa sponsorship"), now).isPresent());
    }

    @Test
    void companyHistoryIsNotAYearsRequirement() {
        assertTrue(scorer.score(job("Junior Java Developer", "Spain", "Más de 25 años de experiencia en el sector"), now).isPresent());
        assertTrue(scorer.score(job("Junior Java Developer", "Spain", "Mínimo 4-5 años de experiencia relacionada"), now).isEmpty());
    }

    @Test
    void acceptsMidLevelButNotSeniorHiddenInTheText() {
        assertTrue(scorer.score(job("Desarrollador Java Semi Senior", "Spain", ""), now).isPresent());
        assertTrue(scorer.score(job("Desenvolvedor Java Pleno", "Spain", ""), now).orElseThrow().reasons().contains("pleno"));
        assertTrue(scorer.score(job("Pleno Java Developer", "Spain", "Buscamos un desarrollador Java sénior"), now).isEmpty());
        assertTrue(scorer.score(job("Pleno Java Developer", "Spain", "You will learn from senior engineers"), now).isPresent());
        assertTrue(scorer.score(job("Pleno Java Developer", "Spain", "We are hiring at all levels (junior, mid, senior)"), now).isPresent());
    }

    @Test
    void discardsBrazilOnlyUsCitizenOnlyAndLabelledExperience() {
        assertTrue(scorer.score(job("Junior Java Developer", "Portugal, Spain", "Enquanto estiver no Brasil, o trabalho é remoto"), now).isEmpty());
        assertTrue(scorer.score(job("Junior Java Developer", "Spain", "Contratação CLT"), now).isEmpty());
        assertTrue(scorer.score(job("Junior Java Developer", "United States", "Visa required: USC/GC only"), now).isEmpty());
        assertTrue(scorer.score(job("Junior Java Developer", "United States", "Experience : 4 to 6 years"), now).isEmpty());
        assertTrue(scorer.score(job("Junior Java Developer", "Spain", "We also have offices in Brazil"), now).isPresent());
    }

    @Test
    void juniorJavaInSpainScoresHigh() {
        var result = scorer.score(job("Junior Java Developer", "Valencia, España", "Spring Boot"), now).orElseThrow();
        assertEquals(110, result.score());
    }

    @Test
    void discardsSeniorJavascriptFarAwayAndTooMuchExperience() {
        assertTrue(scorer.score(job("Senior Java Developer", "Spain", ""), now).isEmpty());
        assertTrue(scorer.score(job("Desenvolvedor Java Sênior", "Spain", ""), now).isEmpty());
        assertTrue(scorer.score(job("ADMIN BBDD Oracle", "Spain", "java java"), now).isEmpty());
        assertTrue(scorer.score(job("Líder Técnico Java", "Spain", ""), now).isEmpty());
        assertTrue(scorer.score(job("JavaScript Developer", "Spain", "javascript javascript"), now).isEmpty());
        assertTrue(scorer.score(job("Junior Java Developer", "Argentina, Brazil", ""), now).isEmpty());
        assertTrue(scorer.score(job("Junior Java Developer", "Europe", "5+ years of experience"), now).isEmpty());
    }

    @Test
    void companyAgeIsNotRequiredExperience() {
        assertTrue(scorer.score(job("Junior Java Developer", "Europe", "We have 20 years in business."), now).isPresent());
    }

    @Test
    void warnsWhenWorkAuthorizationIsRequired() {
        var result = scorer.score(job("Junior Java Developer", "Europe", "You must have the right to work here."), now);
        assertEquals(List.of("parece exigir permissão de trabalho"), result.orElseThrow().warnings());
    }

    @Test
    void prefersValenciaAndRemoteOverOnsiteElsewhere() {
        int nearby = scorer.score(job("Junior Java Developer", "Valencia, España", ""), now).orElseThrow().score();
        var onsite = scorer.score(job("Junior Java Developer", "Madrid, España", ""), now).orElseThrow();
        assertTrue(nearby > onsite.score());
        assertEquals(List.of("parece presencial fora da região preferida"), onsite.warnings());
        assertTrue(scorer.score(job("Junior Java Developer", "Spain", "Experiencia mínima de 5 años"), now).isEmpty());
    }

    @Test
    void onlyJobsThatSayTheyAreJuniorOrMid() {
        assertTrue(scorer.score(job("Java Developer", "Spain", "Spring Boot"), now).isEmpty());
        assertTrue(scorer.score(job("Java Developer", "Spain", "You will mentor junior developers"), now).isEmpty());
        assertTrue(scorer.score(job("Java Developer III", "Spain", "2 years of experience"), now).isEmpty());
        assertTrue(scorer.score(job("Especialista Java", "Spain", "2 years of experience"), now).isEmpty());
        assertTrue(scorer.score(job("Java Developer", "Spain", "Perfil: Senior. 2 años de experiencia"), now).isEmpty());
        assertLevel("júnior", "Java Developer", "Buscamos un perfil junior");
        assertLevel("júnior", "Java Developer", "2 years of experience");
        assertLevel("júnior", "Java Developer",
                "Buscamos perfiles Junior con entre 1 y 2 años de experiencia e Intermediate con entre 2 y 4 años de experiencia");
        assertLevel("júnior", "Java Developer", "Experiencia de unos 2-3 años");
        for (String tooMuch : List.of("3 years of experience", "Experiencia: 3 años", "Experiencia: 3-5 años")) {
            assertTrue(scorer.score(job("Pleno Java Developer", "Spain", tooMuch), now).isEmpty(), tooMuch);
        }
        assertLevel("pleno", "Mid Java Developer", "");
    }

    @Test
    void discardsBrazilJobListedAsSpain() {
        assertTrue(scorer.score(job("Desenvolvedor Java Pleno", "Portugal, Spain",
                "Trabalho remoto enquanto estiver no Brasil"), now).isEmpty());
        assertTrue(scorer.score(job("Desenvolvedor Java Pleno", "Portugal, Spain", "Trabalho remoto"), now).isPresent());
    }

    private void assertLevel(String level, String title, String description) {
        assertTrue(scorer.score(job(title, "Spain", description), now).orElseThrow().reasons().contains(level),
                title + " / " + description);
    }
}
