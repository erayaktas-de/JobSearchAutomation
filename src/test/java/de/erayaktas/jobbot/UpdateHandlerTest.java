package de.erayaktas.jobbot;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests the button and reply flow without the internet: FakeTelegram records what the bot
 * would send and returns updates that the test prepares.
 */
class UpdateHandlerTest {

    static final String CHAT = "12345";
    static final LocalDate TODAY = LocalDate.of(2026, 12, 10);
    static final String LETTER = """
            Sehr geehrte Damen und Herren,

            mit großem Interesse habe ich Ihre Anzeige gelesen. Als Informatikstudent bringe ich \
            gute Kenntnisse in Java mit und habe in meinem eigenen Projekt mit Maven, JUnit und \
            GitHub Actions gearbeitet. Gerne möchte ich diese Erfahrung in Ihr Team einbringen.

            Mit freundlichen Grüßen
            Max Mustermann""";

    /** A Telegram client that sends nothing and remembers every call. */
    static class FakeTelegram extends Telegram {
        final List<String> messages = new ArrayList<>();
        final List<List<Button>> buttons = new ArrayList<>();
        final List<String> edits = new ArrayList<>();
        final List<String> callbacks = new ArrayList<>();
        final List<String> documentNames = new ArrayList<>();
        final List<byte[]> documents = new ArrayList<>();
        List<JsonNode> nextUpdates = new ArrayList<>();
        long nextMessageId = 100;
        long requestedOffset = -1;

        FakeTelegram() {
            super("no-token", CHAT);
        }

        @Override
        public long sendMessage(String text, List<Button> b) {
            messages.add(text);
            buttons.add(b);
            return nextMessageId++;
        }

        @Override
        public void editMessage(long messageId, String text) {
            edits.add(messageId + ":" + text);
        }

        @Override
        public void answerCallback(String id, String text) {
            callbacks.add(id);
        }

        @Override
        public List<JsonNode> getUpdates(long offset) {
            requestedOffset = offset;
            List<JsonNode> result = nextUpdates;
            nextUpdates = new ArrayList<>();
            return result;
        }

        @Override
        public void sendDocument(String fileName, byte[] content, String caption) {
            documentNames.add(fileName);
            documents.add(content);
        }
    }

    @TempDir
    Path stateDir;

    FakeTelegram telegram;
    BotState state;
    UpdateHandler handler;
    String postingId;

    @BeforeEach
    void setUp() throws Exception {
        telegram = new FakeTelegram();
        state = new BotState(stateDir, TODAY);
        CoverLetterPrompt prompter = CoverLetterPrompt.of("Name: Max Mustermann\nWohnort: Darmstadt\nKenntnisse: Java");
        handler = new UpdateHandler(telegram, state, prompter,
                p -> "Wir suchen Unterstützung. Bewerbung an jobs@acme.de", TODAY);
        postingId = state.savePosting(new JobBot.JobPosting("10001-123", "Werkstudent Java (m/w/d)", "ACME GmbH",
                "Darmstadt", "-", "2026-12-09", "https://example.com/job", ""));
    }

    static JsonNode json(String text) throws Exception {
        return Telegram.JSON.readTree(text.replace('\'', '"'));
    }

    static JsonNode button(long updateId, String data, String chat) throws Exception {
        return json("{'update_id':" + updateId + ",'callback_query':{'id':'cb" + updateId + "','data':'" + data
                + "','message':{'message_id':7,'text':'Werkstudent Java','chat':{'id':" + chat + "}}}}");
    }

    static JsonNode reply(long updateId, long replyTo, String text) throws Exception {
        return Telegram.JSON.createObjectNode().put("update_id", updateId).set("message",
                Telegram.JSON.createObjectNode()
                        .put("message_id", 500 + updateId).put("text", text)
                        .<com.fasterxml.jackson.databind.node.ObjectNode>set("chat",
                                Telegram.JSON.createObjectNode().put("id", Long.parseLong(CHAT)))
                        .set("reply_to_message", Telegram.JSON.createObjectNode().put("message_id", replyTo)));
    }

    @Test
    void newPostingsGetTwoButtons() {
        List<Telegram.Button> buttons = UpdateHandler.buttonsFor(postingId);
        assertEquals(2, buttons.size());
        assertEquals("apply:" + postingId, buttons.get(0).data());
        assertTrue(buttons.get(0).data().getBytes().length <= 64, "Telegram allows max. 64 bytes");
    }

    @Test
    void applyButtonSendsPromptAndRemovesButtons() throws Exception {
        telegram.nextUpdates.add(button(1, "apply:" + postingId, CHAT));
        handler.processUpdates();

        assertEquals(List.of("cb1"), telegram.callbacks);
        assertTrue(telegram.edits.get(0).startsWith("7:"), "the posting message is edited");
        assertTrue(telegram.messages.get(0).contains("Bewerbung als Werkstudent Java"));
        assertTrue(telegram.messages.get(0).contains("jobs@acme.de"), "contact e-mail from the description");
        assertTrue(telegram.messages.get(1).contains("<mein_profil>"), "second message is the prompt");
        assertEquals(2, state.offset(), "offset = last update_id + 1");
    }

    @Test
    void skipButtonOnlyMarksThePosting() throws Exception {
        telegram.nextUpdates.add(button(1, "skip:" + postingId, CHAT));
        handler.processUpdates();

        assertTrue(telegram.edits.get(0).contains("Übersprungen"));
        assertTrue(telegram.messages.isEmpty());
    }

    @Test
    void replyWithLetterReturnsPdf() throws Exception {
        telegram.nextUpdates.add(button(1, "apply:" + postingId, CHAT));
        handler.processUpdates();
        long introMessageId = 100;   // the first message the fake sent

        telegram.nextUpdates.add(reply(2, introMessageId, LETTER));
        handler.processUpdates();

        assertEquals(List.of("Anschreiben_ACME_GmbH.pdf"), telegram.documentNames);
        PdfReader reader = new PdfReader(telegram.documents.get(0));
        String text = new PdfTextExtractor(reader).getTextFromPage(1);
        reader.close();
        assertTrue(text.contains("Bewerbung als Werkstudent Java"));
        assertTrue(text.contains("ACME GmbH"));
        assertTrue(text.contains("Darmstadt, 10.12.2026"));
    }

    @Test
    void replyToThePromptItselfWorksToo() throws Exception {
        telegram.nextUpdates.add(button(1, "apply:" + postingId, CHAT));
        handler.processUpdates();

        telegram.nextUpdates.add(reply(2, 101, LETTER));   // 101 = the prompt message
        handler.processUpdates();
        assertEquals(1, telegram.documents.size());
    }

    @Test
    void shortReplyIsNotTreatedAsLetter() throws Exception {
        telegram.nextUpdates.add(button(1, "apply:" + postingId, CHAT));
        handler.processUpdates();

        telegram.nextUpdates.add(reply(2, 100, "danke"));
        handler.processUpdates();
        assertTrue(telegram.documents.isEmpty());
        assertTrue(telegram.messages.get(telegram.messages.size() - 1).contains("zu kurz"));
    }

    @Test
    void updatesFromOtherChatsAreIgnored() throws Exception {
        telegram.nextUpdates.add(button(1, "apply:" + postingId, "99999"));
        handler.processUpdates();

        assertTrue(telegram.messages.isEmpty());
        assertTrue(telegram.callbacks.isEmpty());
        assertEquals(2, state.offset(), "ignored updates are still marked as read");
    }

    @Test
    void stateSurvivesTheNextRun() throws Exception {
        telegram.nextUpdates.add(button(5, "apply:" + postingId, CHAT));
        handler.processUpdates();
        state.save();

        // next hour: a new process reads the same folder
        BotState next = new BotState(stateDir, TODAY.plusDays(1));
        assertEquals(6, next.offset());
        assertEquals(postingId, next.pendingPosting(100).orElseThrow());
        assertEquals("ACME GmbH", next.loadPosting(postingId).orElseThrow().company());
    }

    @Test
    void oldEntriesAreDeleted() throws Exception {
        state.addPending(100, postingId);
        state.prune(TODAY.plusDays(BotState.KEEP_DAYS + 1));
        assertTrue(state.loadPosting(postingId).isEmpty());
        assertTrue(state.pendingPosting(100).isEmpty());
    }

    @Test
    void entriesExactlyKeepDaysOldAreKept() throws Exception {
        state.addPending(100, postingId);
        state.prune(TODAY.plusDays(BotState.KEEP_DAYS));
        assertTrue(state.loadPosting(postingId).isPresent());
        assertTrue(state.pendingPosting(100).isPresent());
    }

    @Test
    void invalidPostingIdsAreRejected() throws Exception {
        assertTrue(state.loadPosting("../../etc/passwd").isEmpty());
    }

    @Test
    void fileNameIsSafe() {
        assertEquals("Anschreiben_ACME_GmbH_Co_KG.pdf", UpdateHandler.fileName("ACME GmbH & Co. KG"));
        assertEquals("Anschreiben_Bewerbung.pdf", UpdateHandler.fileName("---"));
    }
}
