package de.erayaktas.jobbot;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for the parts of the bot that work without the internet:
 * the job filter, the JSON reading and the Telegram message splitting.
 * Maven runs them with "mvnw test" and before every "mvnw package".
 */
class JobBotTest {

    private static JobBot.JobPosting posting(String title, String occupation, LocalDate published) {
        return new JobBot.JobPosting("ref-1", title, "Firma", "Darmstadt", occupation,
                published.toString(), "https://example.com", "");
    }

    private static JobBot.JobPosting posting(String title) {
        return posting(title, "-", LocalDate.now());
    }

    // --- Filter ---

    @Test
    void acceptsItWerkstudentJob() {
        assertTrue(JobBot.matchesFilter(posting("Werkstudent Softwareentwicklung (m/w/d)")));
    }

    @Test
    void acceptsEnglishTitle() {
        assertTrue(JobBot.matchesFilter(posting("Working Student Cloud Platform")));
    }

    @Test
    void rejectsJobThatIsNotWerkstudent() {
        assertFalse(JobBot.matchesFilter(posting("Softwareentwickler Java (m/w/d)")));
    }

    @Test
    void rejectsExcludedWords() {
        assertFalse(JobBot.matchesFilter(posting("Werkstudent Marketing Software")));
        assertFalse(JobBot.matchesFilter(posting("Senior Werkstudent Data")));
    }

    @Test
    void rejectsWerkstudentWithoutItTopic() {
        assertFalse(JobBot.matchesFilter(posting("Werkstudent Buchhaltung")));
    }

    @Test
    void findsTopicInOccupation() {
        // the title alone has no IT word, the occupation has "informatik"
        assertTrue(JobBot.matchesFilter(posting("Werkstudent (m/w/d)", "Wirtschaftsinformatiker/in", LocalDate.now())));
    }

    @Test
    void itMatchesOnlyAsWholeWord() {
        // "\\bit\\b" must not match the "it" inside "Mitarbeiter"
        assertFalse(JobBot.matchesFilter(posting("Werkstudent Mitarbeiter Empfang")));
        assertTrue(JobBot.matchesFilter(posting("Werkstudent IT Support")));
    }

    @Test
    void rejectsOldPostings() {
        LocalDate old = LocalDate.now().minusDays(JobBot.MAX_AGE_DAYS + 1);
        assertFalse(JobBot.matchesFilter(posting("Werkstudent Software", "-", old)));
    }

    @Test
    void keepsPostingWithUnreadableDate() {
        JobBot.JobPosting p = new JobBot.JobPosting("ref", "Werkstudent Software", "F", "D", "-", "-", "link", "");
        assertTrue(JobBot.matchesFilter(p));
    }

    // --- JSON helpers ---

    @Test
    void stringValueDecodesEscapes() {
        String json = "{\"title\":\"M\\u00fcnchen \\/ Frankfurt \\\"IT\\\"\"}";
        assertEquals("München / Frankfurt \"IT\"", JobBot.stringValue(json, "title"));
    }

    @Test
    void stringValueReturnsDashWhenMissing() {
        assertEquals("-", JobBot.stringValue("{\"a\":\"b\"}", "title"));
    }

    @Test
    void numberValueReadsDigits() {
        assertEquals(1700000000L, JobBot.numberValue("{\"created_at\":1700000000,\"x\":1}", "created_at"));
        assertEquals(0L, JobBot.numberValue("{}", "created_at"));
    }

    @Test
    void parseReadsBundesagenturPostings() {
        String json = "{\"stellenangebote\":[{\"stellenangebotsart\":\"x\",\"referenznummer\":\"10001-1\","
                + "\"stellenangebotsTitel\":\"Werkstudent IT\",\"firma\":\"ACME\",\"ort\":\"Darmstadt\","
                + "\"hauptberuf\":\"Informatiker/in\",\"datumErsteVeroeffentlichung\":\"2026-12-01\"}]}";
        List<JobBot.JobPosting> result = JobBot.parse(json);
        assertEquals(1, result.size());
        assertEquals("10001-1", result.get(0).refNr());
        assertEquals("Werkstudent IT", result.get(0).title());
        assertEquals("ACME", result.get(0).company());
    }

    // --- Text helpers ---

    @Test
    void findsEmailInText() {
        assertEquals("jobs@acme.de", JobBot.findEmail("Bewerbung bitte an jobs@acme.de senden."));
        assertNull(JobBot.findEmail("Keine Adresse hier."));
    }

    @Test
    void stripHtmlRemovesTags() {
        assertEquals("Java & Cloud", JobBot.stripHtml("<p><b>Java</b> &amp; Cloud</p>"));
    }

    @Test
    void shortMessageIsNotSplit() {
        assertEquals(List.of("hallo"), JobBot.splitForTelegram("hallo"));
    }

    @Test
    void longMessageIsSplitIntoNumberedParts() {
        String text = "a".repeat(JobBot.TELEGRAM_MAX_LENGTH * 2);
        List<String> parts = JobBot.splitForTelegram(text);
        assertEquals(3, parts.size());
        assertTrue(parts.get(0).startsWith("(1/3)\n"));
        for (String part : parts) {
            assertTrue(part.length() <= JobBot.TELEGRAM_MAX_LENGTH, "Telegram limit exceeded");
        }
    }
}
