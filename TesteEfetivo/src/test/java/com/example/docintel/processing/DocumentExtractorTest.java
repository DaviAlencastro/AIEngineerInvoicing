package com.example.docintel.processing;

import com.example.docintel.TestProperties;
import com.example.docintel.shared.ApiException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.assertj.core.api.Assertions.*;

class DocumentExtractorTest {
    @TempDir Path root;
    private DocumentExtractor extractor;
    @BeforeEach void setup() { extractor = new DocumentExtractor(TestProperties.at(root)); }

    @Test void extractsUtf8BomAndNormalizesLines() throws Exception {
        Path file = root.resolve("text.txt");
        Files.writeString(file, "\uFEFFPagamento em 30 dias.\r\nMulta de 2%.", StandardCharsets.UTF_8);
        var extraction = extractor.extract(file, "text/plain");
        assertThat(extraction.sections().getFirst().text()).isEqualTo("Pagamento em 30 dias.\nMulta de 2%.");
    }

    @Test void rejectsInvalidEncodingAndOversizedText() throws Exception {
        Path file = root.resolve("invalid.txt");
        Files.write(file, new byte[]{(byte) 0xff, (byte) 0xfe});
        assertThatThrownBy(() -> extractor.extract(file, "text/plain")).isInstanceOf(ApiException.class).extracting("code").isEqualTo("INVALID_TEXT_ENCODING");
        Files.writeString(file, "x".repeat(50001));
        assertThatThrownBy(() -> extractor.extract(file, "text/plain")).extracting("code").isEqualTo("TEXT_LIMIT_EXCEEDED");
    }

    @Test void extractsPdfWithPageLocation() throws Exception {
        Path file = root.resolve("contract.pdf");
        try (PDDocument pdf = new PDDocument()) {
            PDPage page = new PDPage(); pdf.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(pdf, page)) {
                stream.beginText(); stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                stream.newLineAtOffset(50, 700); stream.showText("Payment is due in 30 days."); stream.endText();
            }
            pdf.save(file.toFile());
        }
        var extraction = extractor.extract(file, "application/pdf");
        assertThat(extraction.pages()).isEqualTo(1);
        assertThat(extraction.sections().getFirst().page()).isEqualTo(1);
        assertThat(extraction.sections().getFirst().text()).contains("30 days");
        assertThat(extraction.limitation()).contains("no OCR");
    }

    @Test void rejectsScannedOrEmptyPdfAndPageLimit() throws Exception {
        Path file = root.resolve("empty.pdf");
        try (PDDocument pdf = new PDDocument()) { pdf.addPage(new PDPage()); pdf.save(file.toFile()); }
        assertThatThrownBy(() -> extractor.extract(file, "application/pdf")).extracting("code").isEqualTo("NO_EXTRACTABLE_TEXT");
        try (PDDocument pdf = new PDDocument()) { for (int i = 0; i < 11; i++) pdf.addPage(new PDPage()); pdf.save(file.toFile()); }
        assertThatThrownBy(() -> extractor.extract(file, "application/pdf")).extracting("code").isEqualTo("PAGE_LIMIT_EXCEEDED");
    }

    @Test void chunkReferencesIdentifyOriginalLinesAndPages() {
        Chunker chunker = new Chunker(TestProperties.at(root));
        String text = "First line\nSecond line\nThird line";
        var chunks = chunker.split(new DocumentExtractor.Extraction(java.util.List.of(new DocumentExtractor.Section(text, null)), 0, text.length(), null));
        assertThat(chunks.getFirst().lineStart()).isEqualTo(1);
        assertThat(chunks.getFirst().lineEnd()).isEqualTo(3);
        assertThat(chunks.getFirst().content()).isEqualTo(text);
    }
}
