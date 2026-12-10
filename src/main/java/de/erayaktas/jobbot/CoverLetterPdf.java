package de.erayaktas.jobbot;

import org.openpdf.text.Chunk;
import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.pdf.PdfWriter;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Turns the text of a cover letter (Anschreiben) into an A4 PDF in a simple German business letter layout:
 * sender, recipient, place and date, subject in bold, the letter text and "Anlagen" at the end.
 *
 * The letter text is what Claude returns: from the greeting ("Sehr geehrte ...") to the signature.
 * The sender data comes from the applicant profile (lines "Name:", "Adresse:", "Wohnort:", "E-Mail:", "Telefon:").
 *
 * Uses the PDF standard font Helvetica: German umlauts and ß work, Turkish letters like ş or ğ do not.
 */
public class CoverLetterPdf {

    private static final Font NORMAL = new Font(Font.HELVETICA, 11);
    private static final Font BOLD = new Font(Font.HELVETICA, 11, Font.BOLD);
    private static final Font SMALL = new Font(Font.HELVETICA, 9);
    private static final DateTimeFormatter GERMAN_DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final float CM = 28.35f;   // PDF units per centimetre

    /** The applicant's contact data for the letter head. Empty strings are left out. */
    public record Sender(String name, String address, String city, String email, String phone) {

        /** Reads "Key: value" lines from the applicant profile. Missing keys become "". */
        public static Sender fromProfile(String profile) {
            String address = value(profile, "Adresse");
            String city = value(profile, "Wohnort");
            if (city.isEmpty()) city = lastPart(address);
            return new Sender(value(profile, "Name"), address, city,
                    value(profile, "E-Mail"), value(profile, "Telefon"));
        }

        private static String value(String profile, String key) {
            for (String line : profile.split("\\R")) {
                String trimmed = line.strip();
                if (trimmed.regionMatches(true, 0, key + ":", 0, key.length() + 1)) {
                    return trimmed.substring(key.length() + 1).strip();
                }
            }
            return "";
        }

        // "Musterstr. 1, 64283 Darmstadt" -> "64283 Darmstadt"
        private static String lastPart(String address) {
            int comma = address.lastIndexOf(',');
            return comma < 0 ? address : address.substring(comma + 1).strip();
        }

        /** Only the place name for "Darmstadt, 10.12.2026": drops a postcode in front. */
        String placeForDate() {
            return city.replaceFirst("^\\d{4,5}\\s+", "");
        }
    }

    /** Creates the PDF and returns its bytes. */
    public static byte[] create(Sender sender, String company, String location, String subject,
                                String letterText, LocalDate date) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Document document = new Document(PageSize.A4, 2.5f * CM, 2 * CM, 2 * CM, 2 * CM);
        PdfWriter.getInstance(document, out);
        document.addTitle(subject);
        document.addAuthor(sender.name());
        document.open();

        // Sender, top right
        Paragraph head = new Paragraph();
        head.setAlignment(Element.ALIGN_RIGHT);
        head.add(new Chunk(sender.name() + "\n", BOLD));
        for (String line : nonEmpty(sender.address(), sender.email(), sender.phone())) {
            head.add(new Chunk(line + "\n", SMALL));
        }
        document.add(head);

        // Recipient
        Paragraph recipient = new Paragraph();
        recipient.setSpacingBefore(1.5f * CM);
        for (String line : nonEmpty(company, location)) {
            recipient.add(new Chunk(line + "\n", NORMAL));
        }
        document.add(recipient);

        // Place and date, right
        String place = sender.placeForDate();
        Paragraph dateLine = new Paragraph((place.isEmpty() ? "" : place + ", ") + date.format(GERMAN_DATE), NORMAL);
        dateLine.setAlignment(Element.ALIGN_RIGHT);
        dateLine.setSpacingBefore(1 * CM);
        document.add(dateLine);

        // Subject
        Paragraph subjectLine = new Paragraph(subject, BOLD);
        subjectLine.setSpacingBefore(0.8f * CM);
        subjectLine.setSpacingAfter(0.5f * CM);
        document.add(subjectLine);

        // Letter text: one PDF paragraph per text paragraph (separated by blank lines)
        for (String block : letterText.strip().split("\\R\\s*\\R")) {
            Paragraph p = new Paragraph(block.strip().replaceAll("\\R", "\n"), NORMAL);
            p.setAlignment(Element.ALIGN_JUSTIFIED);
            p.setLeading(15);
            p.setSpacingAfter(8);
            document.add(p);
        }

        Paragraph attachments = new Paragraph("Anlagen: Lebenslauf", SMALL);
        attachments.setSpacingBefore(0.8f * CM);
        document.add(attachments);

        document.close();
        return out.toByteArray();
    }

    private static List<String> nonEmpty(String... values) {
        List<String> result = new ArrayList<>();
        for (String v : values) {
            if (v != null && !v.isBlank() && !v.equals("-")) result.add(v.strip());
        }
        return result;
    }

    /**
     * Command line use, e.g. after copying Claude's letter into letter.txt:
     *   java -cp target/job-bot.jar de.erayaktas.jobbot.CoverLetterPdf letter.txt "ACME GmbH" "Darmstadt" "Werkstudent IT" Anschreiben.pdf
     * The profile is read from APPLICANT_PROFILE or profile.md, like in the bot.
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 5) {
            System.err.println("Usage: CoverLetterPdf <letter.txt> <company> <location> <job title> <output.pdf>");
            System.exit(1);
        }
        String profile = System.getenv("APPLICANT_PROFILE");
        if (profile == null || profile.isBlank()) {
            Path file = Paths.get(System.getenv().getOrDefault("PROFILE_FILE", "profile.md"));
            profile = Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
        }
        Sender sender = Sender.fromProfile(profile);
        if (sender.name().isEmpty()) {
            System.err.println("Warning: no \"Name:\" line found in the profile.");
        }

        String letter = Files.readString(Paths.get(args[0]), StandardCharsets.UTF_8);
        byte[] pdf = create(sender, args[1], args[2], "Bewerbung als " + args[3], letter, LocalDate.now());
        Files.write(Paths.get(args[4]), pdf);
        System.out.println("Saved " + args[4] + " (" + pdf.length / 1024 + " KB)");
    }
}
