package de.erayaktas.jobbot;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * What the bot has to remember between two runs. Everything is stored as small text files in one folder
 * (in GitHub Actions: the "state" folder, which is saved to the seen-data branch after every run):
 *
 *   offset.txt           which Telegram updates were already processed
 *   last_search.txt      the day of the last job search
 *   pending.properties   message_id of an "apply" message -> posting id (a reply to that message is a cover letter)
 *   postings/ID.properties   the data of every posting that was sent with buttons
 */
public class BotState {

    static final int KEEP_DAYS = 30;   // postings and pending replies older than this are deleted

    private final Path dir;
    private final Path postingsDir;
    private final Properties pending = new Properties();
    private final LocalDate today;   // given from outside (not LocalDate.now()), so tests do not depend on the real date
    private long offset;

    /** @param today the current day in German time; used as date for new entries */
    public BotState(Path dir, LocalDate today) throws IOException {
        this.dir = dir;
        this.today = today;
        this.postingsDir = dir.resolve("postings");
        Files.createDirectories(postingsDir);
        Path offsetFile = dir.resolve("offset.txt");
        offset = Files.exists(offsetFile) ? Long.parseLong(Files.readString(offsetFile).strip()) : 0;
        Path pendingFile = dir.resolve("pending.properties");
        if (Files.exists(pendingFile)) {
            try (Reader r = Files.newBufferedReader(pendingFile, StandardCharsets.UTF_8)) {
                pending.load(r);
            }
        }
    }

    // --- Telegram update offset ---

    public long offset() {
        return offset;
    }

    public void setOffset(long offset) {
        this.offset = offset;
    }

    // --- Postings ---

    /** Short, stable id for a posting: fits into Telegram's 64-byte button data. */
    static String idFor(String refNr) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(refNr.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash, 0, 6);   // 12 hex characters
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Stores a posting and returns its id. */
    public String savePosting(JobBot.JobPosting p) throws IOException {
        String id = idFor(p.refNr());
        Properties props = new Properties();
        props.setProperty("refNr", p.refNr());
        props.setProperty("title", p.title());
        props.setProperty("company", p.company());
        props.setProperty("location", p.location());
        props.setProperty("occupation", p.occupation());
        props.setProperty("published", p.published());
        props.setProperty("link", p.link());
        props.setProperty("description", p.description());
        props.setProperty("saved", today.toString());
        try (Writer w = Files.newBufferedWriter(postingsDir.resolve(id + ".properties"), StandardCharsets.UTF_8)) {
            props.store(w, null);
        }
        return id;
    }

    public Optional<JobBot.JobPosting> loadPosting(String id) throws IOException {
        if (!id.matches("[0-9a-f]{12}")) return Optional.empty();   // never read paths that came from outside
        Path file = postingsDir.resolve(id + ".properties");
        if (!Files.exists(file)) return Optional.empty();
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(r);
        }
        return Optional.of(new JobBot.JobPosting(p.getProperty("refNr", ""), p.getProperty("title", "-"),
                p.getProperty("company", "-"), p.getProperty("location", "-"), p.getProperty("occupation", "-"),
                p.getProperty("published", "-"), p.getProperty("link", ""), p.getProperty("description", "")));
    }

    // --- Messages that wait for a cover letter as reply ---

    public void addPending(long messageId, String postingId) {
        pending.setProperty(Long.toString(messageId), postingId + "," + today);
    }

    public Optional<String> pendingPosting(long messageId) {
        String value = pending.getProperty(Long.toString(messageId));
        return value == null ? Optional.empty() : Optional.of(value.split(",")[0]);
    }

    // --- Daily job search ---

    public boolean searchedToday(LocalDate today) throws IOException {
        Path file = dir.resolve("last_search.txt");
        return Files.exists(file) && Files.readString(file).strip().equals(today.toString());
    }

    public void markSearched(LocalDate today) throws IOException {
        Files.writeString(dir.resolve("last_search.txt"), today.toString());
    }

    // --- Saving and cleaning up ---

    /** Deletes postings and pending replies older than KEEP_DAYS, so the state does not grow forever. */
    public void prune(LocalDate today) throws IOException {
        LocalDate limit = today.minusDays(KEEP_DAYS);
        pending.entrySet().removeIf(e -> {
            String[] parts = e.getValue().toString().split(",");
            return parts.length > 1 && LocalDate.parse(parts[1]).isBefore(limit);
        });
        try (Stream<Path> files = Files.list(postingsDir)) {
            for (Path file : files.toList()) {
                Properties p = new Properties();
                try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                    p.load(r);
                }
                String saved = p.getProperty("saved");
                if (saved != null && LocalDate.parse(saved).isBefore(limit)) Files.delete(file);
            }
        }
    }

    public void save() throws IOException {
        Files.writeString(dir.resolve("offset.txt"), Long.toString(offset));
        try (Writer w = Files.newBufferedWriter(dir.resolve("pending.properties"), StandardCharsets.UTF_8)) {
            pending.store(w, "message_id = posting id, date");
        }
    }
}
