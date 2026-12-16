package jobhunter;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Decide se uma vaga interessa e quanto. É o arquivo para revisar quando o resultado parecer errado. */
public class Scorer {

    public record Result(int score, List<String> reasons, List<String> warnings) {
    }

    static final String JUNIOR_LEVEL = "júnior";
    static final String MID_LEVEL = "pleno";

    private static final Pattern JAVA = p("\\bjava\\b");
    private static final Pattern SPRING = p("\\bspring ?boot\\b");
    private static final Pattern SENIOR = p("\\b(senior|s[eéê]nior|sr|lead|leader|l[ií]der|coordinador|coordenador|jefe|experto|especialista|specialist|iii|iv|principal|staff|architect|arquitecto|manager|head|director|expert)\\b");
    // outra função, mesmo com Java no título
    private static final Pattern OTHER_ROLE = p("\\b(dba|bbdd|base de datos|database admin\\w*|data engineer\\w*|ingeniero de datos|data scientist|support|soporte|suporte|admin|administrador(/a)?|sap|analista funcional|business analyst|qa|test|testing|devops|sistemas inform\\w*)\\b");
    private static final Pattern INTERN = p("\\b(intern|internship|becari[oa](/a)?|beca|pr[aá]cticas|est[aá]gio|estagi[aá]ri\\w+)\\b");
    // pleno também entra; "semi senior" é pleno, não sênior
    private static final Pattern MID = p("\\b(pleno|mid|mid[- ]level|intermediate|intermedio|semi[- ]?s[eéê]nior|ssr)\\b");
    private static final Pattern SEMI = p("\\bsemi[- ]?s[eéê]nior\\b");
    // sênior só no texto: olha o pedido de contratação, não "você vai trabalhar com seniors"
    private static final Pattern HIRES_SENIOR = p("\\b(buscamos|buscando|busca|seeking|looking for|hiring)\\b[^.]{0,60}?\\bs[eéê]nior\\b");
    private static final Pattern OPEN_LEVELS = p("\\b(junior|j[uú]nior|mid|pleno|all levels)\\b");
    private static final Pattern JUNIOR = p("\\b(junior|j[uú]nior|jr|entry[- ]level|graduate|trainee)\\b");
    // nível citado no texto, só quando fala da vaga: "you will mentor junior developers" não conta
    private static final String ABOUT_THE_JOB = "\\b(perfil|nivel|nível|level|vaga|puesto|posici[oó]n|position|role|buscamos|busca|seeking|looking for|hiring)\\b[^.]{0,60}?";
    private static final Pattern BODY_JUNIOR = p(ABOUT_THE_JOB + "\\b(junior|j[uú]nior|jr|entry[- ]level|trainee)\\b");
    private static final Pattern BODY_MID = p(ABOUT_THE_JOB + "\\b(pleno|mid[- ]level|mid|semi[- ]?s[eéê]nior|ssr)\\b");
    // "perfil senior", "nivel: sénior"
    private static final Pattern SENIOR_PROFILE = p("\\b(perfil|nivel|nível|level|seniority)\\b\\W{0,5}s[eéê]nior\\b");
    private static final Pattern YEARS = p("\\b(\\d{1,2})\\s*(?:\\+|(?:-|\\s+(?:y|a|e|to)\\s+)\\s*\\d{1,2})?\\s*(?:years?|yrs|años)\\b[^.]{0,40}?(?:experience|experiencia)");
    private static final Pattern YEARS_ES = p("\\bexperiencia\\b[^.]{0,30}?\\b(\\d{1,2})\\s*(?:\\+|(?:-|\\s+(?:y|a)\\s+)\\s*\\d{1,2})?\\s*años");
    // o campo de local pode dizer Espanha e o texto pedir quem mora no Brasil
    private static final Pattern BRAZIL = p("\\b(estiver|resid\\w+|morar|more|moram|based|located|living) (no|in|en) bra[sz]il\\b|\\bCLT\\b|R\\$|\\bcontrato PJ\\b");
    private static final Pattern US_CITIZENS = p("\\b(USC/GC|US citizens? only|green card holders? only)\\b");
    private static final Pattern YEARS_LABEL = p("\\b(?:experience|experiencia)\\s*:\\s*(\\d{1,2})\\b");
    private static final Pattern FRENCH = p("\\b(with french|french speaker|franc[eé]s)\\b");
    private static final Pattern NEARBY = p("\\b(" + regiao() + ")\\b");
    private static final Pattern REMOTE = p("\\b(remoto|remote|teletrabajo)\\b");
    private static final Pattern SPAIN = p("\\b(spain|españa|madrid|barcelona|bilbao|santander|cantabria|bizkaia|vizcaya|valencia|m[aá]laga|sevilla|cantabria)\\b");
    private static final Pattern EUROPE = p("\\b(europe|emea|eu|european union|worldwide|anywhere|global)\\b");
    private static final Pattern USA = p("\\b(usa|us|united states|north america|americas)\\b");
    private static final Pattern NO_VISA = p("(no visa sponsorship|not (able|able to|offer|provide)[^.]{0,30}sponsor|unable to sponsor|(must|need to) (be|have)[^.]{0,30}(authorized|authorised|right) to work)");
    private static final Pattern WONT_SPONSOR = p("\\b(does|do|will) not (offer |provide )?sponsor|\\bunable to sponsor\\b|\\bno visa sponsorship\\b");
    private static final Pattern VISA = p("(visa sponsorship|we sponsor|sponsorship (is )?(available|provided)|relocation (and|&) visa)");
    private static final Pattern GERMAN = p("\\b(deutschkenntnisse|flie(ß|ss)end(e)? deutsch|fluent (in )?german|german (is )?required)\\b|\\(m/w/d\\)");

    /** Cidades da região preferida, separadas por |. Vem do .env (PREFERRED_REGION). */
    private static String regiao() {
        String valor = Config.get("PREFERRED_REGION");
        return valor == null ? "valencia" : valor;
    }

    private static final int MAX_YEARS = 2;
    private static final Duration MAX_AGE = Duration.ofDays(45);

    /** Vazio quer dizer que a vaga foi descartada. */
    public Optional<Result> score(Job job, Instant now) {
        String title = job.title();
        String body = job.description();

        // só vaga Java: citar Java na descrição não basta
        if (!JAVA.matcher(title).find() && !SPRING.matcher(title).find()) return Optional.empty();
        if (OTHER_ROLE.matcher(title).find() || INTERN.matcher(title).find()) return Optional.empty();
        boolean springInBody = SPRING.matcher(body).find();
        if (SENIOR.matcher(SEMI.matcher(title).replaceAll("pleno")).find()) return Optional.empty();
        if (!JUNIOR.matcher(title).find() && HIRES_SENIOR.matcher(SEMI.matcher(body).replaceAll("pleno")).results()
                .anyMatch(m -> !OPEN_LEVELS.matcher(m.group()).find())) {
            return Optional.empty();
        }
        if (!JUNIOR.matcher(title).find()
                && SENIOR_PROFILE.matcher(SEMI.matcher(body).replaceAll("pleno")).find()) return Optional.empty();
        if (GERMAN.matcher(title + " " + body).find()) return Optional.empty();
        if (job.published() != null && job.published().isBefore(now.minus(MAX_AGE))) return Optional.empty();

        if (BRAZIL.matcher(title + " " + body).find()) return Optional.empty();
        if (US_CITIZENS.matcher(body).find()) return Optional.empty();

        // vaga só dos EUA e sem patrocínio: de Espanha não dá para assumir
        if (USA.matcher(job.location()).find() && !EUROPE.matcher(job.location()).find()
                && WONT_SPONSOR.matcher(body).find()) return Optional.empty();

        int years = requiredYears(body);
        if (years > MAX_YEARS) return Optional.empty();

        // só entra vaga que diz ser júnior ou pleno: sem nenhuma pista do nível, fica de fora
        String level = level(title, body, years);
        if (level == null) return Optional.empty();

        int score = 0;
        List<String> reasons = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        score += 40;
        reasons.add("Java/Spring no título");
        if (springInBody) { score += 15; reasons.add("pede Spring Boot"); }
        reasons.add(level);
        score += level.equals(JUNIOR_LEVEL) ? 30 : 10;
        if (FRENCH.matcher(title).find()) { score -= 40; warnings.add("pede francês"); }

        String location = job.location();
        if (NEARBY.matcher(location).find()) { score += 25; reasons.add("região preferida"); }
        else if (SPAIN.matcher(location).find()) {
            if (REMOTE.matcher(location + " " + title + " " + body).find()) { score += 20; reasons.add("Espanha, remoto"); }
            else { score -= 15; warnings.add("parece presencial fora da região preferida"); }
        }
        else if (location.isBlank()) { warnings.add("local não informado"); }
        else if (EUROPE.matcher(location).find()) { score += 10; reasons.add("remoto Europa/mundo"); }
        else if (USA.matcher(location).find()) { score -= 10; warnings.add("EUA: confirmar se aceitam quem mora na Espanha"); }
        else return Optional.empty();

        if (NO_VISA.matcher(body).find()) { score -= 30; warnings.add("parece exigir permissão de trabalho"); }
        else if (VISA.matcher(body).find()) { score += 20; reasons.add("menciona patrocínio de visto"); }

        return Optional.of(new Result(score, reasons, warnings));
    }

    private static String level(String title, String body, int years) {
        if (JUNIOR.matcher(title).find()) return JUNIOR_LEVEL;
        if (MID.matcher(title).find()) return MID_LEVEL;
        if (BODY_JUNIOR.matcher(body).find()) return JUNIOR_LEVEL;
        if (BODY_MID.matcher(body).find()) return MID_LEVEL;
        return years > 0 ? JUNIOR_LEVEL : null;
    }

    private static int requiredYears(String text) {
        int max = 0;
        for (Pattern pattern : List.of(YEARS, YEARS_ES, YEARS_LABEL)) {
            Matcher matcher = pattern.matcher(text);
            while (matcher.find()) {
                int years = Integer.parseInt(matcher.group(1));
                // acima de 10 é a idade da empresa, não exigência
                if (years <= 10) max = Math.max(max, years);
            }
        }
        return max;
    }

    private static Pattern p(String regex) {
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.UNICODE_CHARACTER_CLASS);
    }
}
