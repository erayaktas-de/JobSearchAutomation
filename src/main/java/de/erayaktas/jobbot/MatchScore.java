package de.erayaktas.jobbot;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Rates how well a posting fits the applicant profile, without any AI: it looks for known skills
 * (Java, SQL, Docker, ...) in the posting and checks which of them also appear in the profile.
 *
 *   score = 2 + 8 * (skills you have / skills the posting asks for), rounded, 2..10
 *   no known skill in the posting -> 5 (neutral, we cannot tell)
 */
public record MatchScore(int score, List<String> matched, List<String> missing) {

    /** Skill name -> regex that finds it in a text. Edit this list to fit your field. */
    static final Map<String, Pattern> SKILLS = new LinkedHashMap<>();

    static {
        skill("Java", "\\bjava\\b(?!\\s*script)");
        skill("Python", "\\bpython\\b");
        skill("SQL", "\\b(?:sql|mysql|postgres(?:ql)?|datenbank(?:en)?|database)\\b");
        skill("JavaScript", "\\bjava\\s*script\\b|\\bjs\\b");
        skill("TypeScript", "\\btypescript\\b");
        skill("React", "\\breact\\b");
        skill("Angular", "\\bangular\\b");
        skill("Spring", "\\bspring(?:\\s*boot)?\\b");
        skill("C#/.NET", "\\bc#|\\.net\\b");
        skill("C/C++", "\\bc\\+\\+|\\bc/c\\+\\+");
        skill("PHP", "\\bphp\\b");
        skill("HTML/CSS", "\\bhtml\\b|\\bcss\\b");
        skill("Git", "\\bgit(?:hub|lab)?\\b");
        skill("CI/CD", "\\bci/cd\\b|\\bgithub actions\\b|\\bjenkins\\b|\\bpipelines?\\b");
        skill("Maven", "\\bmaven\\b|\\bgradle\\b");
        skill("Testing", "\\bjunit\\b|\\bunit[- ]?tests?\\b|\\btestautomatisierung\\b|\\bsoftwaretest");
        skill("REST/APIs", "\\brest(?:ful)?\\b|\\bapis?\\b|\\bschnittstellen?\\b");
        skill("Docker", "\\bdocker\\b|\\bcontainer");
        skill("Kubernetes", "\\bkubernetes\\b|\\bk8s\\b");
        skill("Cloud", "\\bcloud\\b|\\baws\\b|\\bazure\\b|\\bgcp\\b");
        skill("Linux", "\\blinux\\b|\\bunix\\b");
        skill("Machine Learning", "\\bmachine learning\\b|\\bdeep learning\\b|\\bml\\b|\\bk(?:ü|ue)nstliche intelligenz\\b");
        skill("Data Analysis", "\\bdata analytics?\\b|\\bdatenanalyse\\b|\\bpower ?bi\\b|\\btableau\\b|\\bpandas\\b");
        skill("SAP", "\\bsap\\b");
        skill("MS Office", "\\bms[- ]?office\\b|\\bmicrosoft office\\b|\\bexcel\\b|\\bpowerpoint\\b");
        skill("Agile", "\\bscrum\\b|\\bagil(?:e)?\\b|\\bkanban\\b|\\bjira\\b");
        skill("IT-Security", "\\bit[- ]?security\\b|\\bit[- ]?sicherheit\\b|\\bcyber");
        skill("Networks", "\\bnetzwerk(?:e|technik)?\\b|\\bnetwork(?:s|ing)?\\b|\\btcp/ip\\b");
    }

    private static void skill(String name, String regex) {
        SKILLS.put(name, Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
    }

    /** The skills of the profile = the known skills that appear anywhere in the profile text. */
    static List<String> skillsIn(String text) {
        List<String> found = new ArrayList<>();
        if (text == null) return found;
        for (Map.Entry<String, Pattern> e : SKILLS.entrySet()) {
            if (e.getValue().matcher(text).find()) found.add(e.getKey());
        }
        return found;
    }

    public static MatchScore rate(String postingText, String profile) {
        List<String> wanted = skillsIn(postingText);
        List<String> have = skillsIn(profile);
        List<String> matched = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (String s : wanted) {
            if (have.contains(s)) matched.add(s);
            else missing.add(s);
        }
        int score = wanted.isEmpty() ? 5 : (int) Math.round(2 + 8.0 * matched.size() / wanted.size());
        return new MatchScore(score, matched, missing);
    }

    /** One line for the Telegram message, e.g. "⭐ 7/10 · passt: Java, Git · fehlt: Docker" */
    public String summary() {
        StringBuilder sb = new StringBuilder("⭐ " + score + "/10");
        if (!matched.isEmpty()) sb.append(" · passt: ").append(String.join(", ", matched));
        if (!missing.isEmpty()) sb.append(" · fehlt: ").append(String.join(", ", missing));
        if (matched.isEmpty() && missing.isEmpty()) sb.append(" · keine bekannten Skills in der Anzeige");
        return sb.toString();
    }
}
