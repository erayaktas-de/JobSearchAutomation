package de.erayaktas.jobbot;

import org.junit.jupiter.api.Test;
import org.openpdf.text.pdf.PdfReader;
import org.openpdf.text.pdf.parser.PdfTextExtractor;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class CoverLetterPdfTest {

    private static final String PROFILE = """
            Name: Max Mustermann
            Adresse: Musterstraße 1, 64283 Darmstadt
            E-Mail: max@example.com
            Telefon: 0151 1234567
            Studium: B.Sc. Informatik
            """;

    private static final String LETTER = """
            Sehr geehrte Damen und Herren,

            mit großem Interesse habe ich Ihre Anzeige gelesen.
            Java und Cloud-Themen begeistern mich.

            Mit freundlichen Grüßen
            Max Mustermann""";

    @Test
    void readsSenderFromProfile() {
        CoverLetterPdf.Sender sender = CoverLetterPdf.Sender.fromProfile(PROFILE);
        assertEquals("Max Mustermann", sender.name());
        assertEquals("Musterstraße 1, 64283 Darmstadt", sender.address());
        assertEquals("64283 Darmstadt", sender.city());
        assertEquals("Darmstadt", sender.placeForDate());
        assertEquals("max@example.com", sender.email());
        assertEquals("0151 1234567", sender.phone());
    }

    @Test
    void wohnortIsUsedWhenThereIsNoAddress() {
        CoverLetterPdf.Sender sender = CoverLetterPdf.Sender.fromProfile("Name: Max\nWohnort: Frankfurt am Main");
        assertEquals("Frankfurt am Main", sender.placeForDate());
        assertEquals("", sender.email());
    }

    @Test
    void pdfContainsAllParts() throws Exception {
        byte[] pdf = CoverLetterPdf.create(CoverLetterPdf.Sender.fromProfile(PROFILE),
                "ACME GmbH", "Darmstadt", "Bewerbung als Werkstudent IT", LETTER, LocalDate.of(2026, 12, 10));

        assertTrue(new String(pdf, 0, 5).startsWith("%PDF-"), "not a PDF file");

        PdfReader reader = new PdfReader(pdf);
        assertEquals(1, reader.getNumberOfPages());
        String text = new PdfTextExtractor(reader).getTextFromPage(1);
        reader.close();

        assertTrue(text.contains("Max Mustermann"));
        assertTrue(text.contains("ACME GmbH"));
        assertTrue(text.contains("Darmstadt, 10.12.2026"));
        assertTrue(text.contains("Bewerbung als Werkstudent IT"));
        assertTrue(text.contains("großem Interesse"), "umlauts and ß must survive");
        assertTrue(text.contains("Anlagen: Lebenslauf"));
    }

    @Test
    void worksWithEmptyProfile() {
        byte[] pdf = CoverLetterPdf.create(CoverLetterPdf.Sender.fromProfile(""),
                "ACME GmbH", "-", "Bewerbung", LETTER, LocalDate.now());
        assertTrue(pdf.length > 0);
    }
}
