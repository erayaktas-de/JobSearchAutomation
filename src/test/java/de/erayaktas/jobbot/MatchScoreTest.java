package de.erayaktas.jobbot;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MatchScoreTest {

    static final String PROFILE = """
            Kenntnisse:
            - Java (gute Kenntnisse)
            - Maven, JUnit 5 (Grundkenntnisse)
            - Git, GitHub Actions, IntelliJ IDEA
            - REST-APIs, JSON
            - MS Office
            """;

    @Test
    void perfectFit() {
        MatchScore s = MatchScore.rate("Du entwickelst Backend-Services in Java und arbeitest mit Git.", PROFILE);
        assertEquals(10, s.score());
        assertEquals(List.of("Java", "Git"), s.matched());
        assertTrue(s.missing().isEmpty());
    }

    @Test
    void partialFit() {
        // posting wants Java, Python, Docker, Git -> 2 of 4 -> 2 + 8 * 0.5 = 6
        MatchScore s = MatchScore.rate("Kenntnisse in Java oder Python, erste Erfahrung mit Docker und Git", PROFILE);
        assertEquals(6, s.score());
        assertEquals(List.of("Python", "Docker"), s.missing());
    }

    @Test
    void noFit() {
        MatchScore s = MatchScore.rate("Erfahrung mit SAP und Kubernetes", PROFILE);
        assertEquals(2, s.score());
    }

    @Test
    void unknownPostingIsNeutral() {
        assertEquals(5, MatchScore.rate("Wir suchen eine motivierte Verstärkung.", PROFILE).score());
        assertEquals(5, MatchScore.rate("", PROFILE).score());
    }

    @Test
    void javaScriptIsNotJava() {
        assertEquals(List.of("JavaScript"), MatchScore.skillsIn("Frontend mit JavaScript"));
        assertEquals(List.of("Java"), MatchScore.skillsIn("Backend mit Java 21"));
    }

    @Test
    void skillsAreFoundInTheProfile() {
        List<String> skills = MatchScore.skillsIn(PROFILE);
        assertTrue(skills.containsAll(List.of("Java", "Maven", "Testing", "Git", "CI/CD", "REST/APIs", "MS Office")));
        assertFalse(skills.contains("Python"));
    }

    @Test
    void summaryIsReadable() {
        MatchScore s = new MatchScore(6, List.of("Java"), List.of("Docker"));
        assertEquals("⭐ 6/10 · passt: Java · fehlt: Docker", s.summary());
    }
}
