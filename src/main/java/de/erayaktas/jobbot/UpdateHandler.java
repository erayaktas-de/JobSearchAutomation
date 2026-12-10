package de.erayaktas.jobbot;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Handles what you did in Telegram since the last run:
 *
 *  - [Bewerben] pressed: sends the cover letter prompt and remembers the message,
 *  - [Überspringen] pressed: marks the posting as skipped,
 *  - a reply to the prompt message: treats the text as the finished cover letter and sends back a PDF.
 *
 * Only updates from the configured chat are processed; everything else is ignored.
 */
public class UpdateHandler {

    static final String APPLY = "apply:";
    static final String SKIP = "skip:";
    static final int MIN_LETTER_LENGTH = 300;   // shorter replies are not treated as a cover letter

    private final Telegram telegram;
    private final BotState state;
    private final CoverLetterPrompt prompter;              // null when no applicant profile is set
    private final CoverLetterPdf.Sender sender;
    private final Function<JobBot.JobPosting, String> descriptionLoader;
    private final LocalDate today;

    public UpdateHandler(Telegram telegram, BotState state, CoverLetterPrompt prompter,
                         Function<JobBot.JobPosting, String> descriptionLoader, LocalDate today) {
        this.telegram = telegram;
        this.state = state;
        this.prompter = prompter;
        this.sender = CoverLetterPdf.Sender.fromProfile(prompter == null ? "" : prompter.profile());
        this.descriptionLoader = descriptionLoader;
        this.today = today;
    }

    /** The buttons that go under every new posting. */
    static List<Telegram.Button> buttonsFor(String postingId) {
        return List.of(new Telegram.Button("✍️ Bewerben", APPLY + postingId),
                new Telegram.Button("⏭ Überspringen", SKIP + postingId));
    }

    /** Fetches all new updates from Telegram and handles them. Returns how many were handled. */
    public int processUpdates() throws Exception {
        List<JsonNode> updates = telegram.getUpdates(state.offset());
        for (JsonNode update : updates) {
            // move the offset first: a broken update must not block all later ones
            state.setOffset(update.path("update_id").asLong() + 1);
            try {
                if (update.has("callback_query")) handleButton(update.get("callback_query"));
                else if (update.has("message")) handleMessage(update.get("message"));
            } catch (Exception e) {
                System.err.println("Could not handle update " + update.path("update_id") + ": " + e.getMessage());
            }
        }
        return updates.size();
    }

    private boolean fromOurChat(JsonNode message) {
        return message.path("chat").path("id").asText().equals(telegram.chatId());
    }

    private void handleButton(JsonNode query) throws Exception {
        JsonNode message = query.path("message");
        if (!fromOurChat(message)) return;
        String data = query.path("data").asText();
        long messageId = message.path("message_id").asLong();
        String originalText = message.path("text").asText();

        if (data.startsWith(SKIP)) {
            telegram.answerCallback(query.path("id").asText(), null);
            telegram.editMessage(messageId, originalText + "\n\n⏭ Übersprungen");
            return;
        }
        if (!data.startsWith(APPLY)) return;

        String postingId = data.substring(APPLY.length());
        Optional<JobBot.JobPosting> posting = state.loadPosting(postingId);
        if (posting.isEmpty()) {
            telegram.answerCallback(query.path("id").asText(), "Diese Anzeige ist nicht mehr gespeichert.");
            return;
        }
        telegram.answerCallback(query.path("id").asText(), "Der Prompt kommt gleich.");
        telegram.editMessage(messageId, originalText + "\n\n✍️ Bewerbung wird vorbereitet");
        sendPrompt(postingId, posting.get());
    }

    private void sendPrompt(String postingId, JobBot.JobPosting p) {
        if (prompter == null) {
            telegram.sendMessage("Kein Bewerberprofil gefunden. Bitte das Secret APPLICANT_PROFILE setzen "
                    + "(siehe profile.example.md).", null);
            return;
        }
        String description = descriptionLoader.apply(p);
        String email = JobBot.findEmail(description);

        String intro = "✍️ Anschreiben für: " + p.title() + " – " + p.company()
                + "\nBetreff: Bewerbung als " + p.title()
                + (email != null ? "\nE-Mail: " + email : "")
                + "\n\n1. Die nächste Nachricht kopieren und in Claude einfügen."
                + "\n2. Claudes Anschreiben als ANTWORT auf diese Nachricht schicken "
                + "(Nachricht gedrückt halten → Antworten). Dann kommt das PDF zurück.";
        long introId = telegram.sendMessage(intro, null);
        if (introId > 0) state.addPending(introId, postingId);

        String prompt = prompter.build(p.title(), p.company(), p.location(), description);
        for (String part : JobBot.splitForTelegram(prompt)) {
            long partId = telegram.sendMessage(part, null);
            if (partId > 0) state.addPending(partId, postingId);   // a reply to the prompt itself works too
        }
    }

    private void handleMessage(JsonNode message) throws Exception {
        if (!fromOurChat(message)) return;
        String text = message.path("text").asText("");
        JsonNode replyTo = message.path("reply_to_message");

        Optional<String> postingId = replyTo.isMissingNode()
                ? Optional.empty()
                : state.pendingPosting(replyTo.path("message_id").asLong());

        if (postingId.isEmpty()) {
            if (text.length() >= MIN_LETTER_LENGTH) {
                telegram.sendMessage("Ist das ein Anschreiben? Bitte als Antwort auf die Nachricht "
                        + "\"✍️ Anschreiben für: ...\" schicken, damit ich weiß, zu welcher Stelle es gehört.", null);
            }
            return;
        }
        if (text.length() < MIN_LETTER_LENGTH) {
            telegram.sendMessage("Das ist zu kurz für ein Anschreiben. Bitte den ganzen Brief von der Anrede "
                    + "bis zur Unterschrift schicken.", null);
            return;
        }

        Optional<JobBot.JobPosting> posting = state.loadPosting(postingId.get());
        if (posting.isEmpty()) {
            telegram.sendMessage("Die Anzeige zu diesem Anschreiben ist nicht mehr gespeichert.", null);
            return;
        }
        JobBot.JobPosting p = posting.get();
        String subject = "Bewerbung als " + p.title();
        byte[] pdf = CoverLetterPdf.create(sender, p.company(), p.location(), subject, text, today);
        String caption = "Betreff: " + subject + "\n" + p.company() + "\n" + p.link();
        telegram.sendDocument(fileName(p.company()), pdf, caption);
    }

    /** "ACME GmbH & Co. KG" -> "Anschreiben_ACME_GmbH_Co_KG.pdf" */
    static String fileName(String company) {
        String clean = company.replaceAll("[^A-Za-z0-9ÄÖÜäöüß]+", "_").replaceAll("^_|_$", "");
        if (clean.isEmpty()) clean = "Bewerbung";
        if (clean.length() > 40) clean = clean.substring(0, 40);
        return "Anschreiben_" + clean + ".pdf";
    }
}
