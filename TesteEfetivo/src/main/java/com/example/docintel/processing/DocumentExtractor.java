package com.example.docintel.processing;

import com.example.docintel.shared.ApiException;
import com.example.docintel.shared.AppProperties;
import java.io.IOException;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class DocumentExtractor {
    private final AppProperties properties;
    public record Section(String text, Integer page) {}
    public record Extraction(List<Section> sections, int pages, int characters, String limitation) {}

    public DocumentExtractor(AppProperties properties) { this.properties = properties; }

    public Extraction extract(Path file, String type) {
        try {
            return type.equals("application/pdf") ? pdf(file) : txt(file);
        } catch (InvalidPasswordException ex) {
            throw failure("PDF_PASSWORD_REQUIRED", "Password-protected PDFs are not supported.");
        } catch (CharacterCodingException ex) {
            throw failure("INVALID_TEXT_ENCODING", "TXT must be encoded as UTF-8.");
        } catch (IOException ex) {
            throw failure("DOCUMENT_EXTRACTION_FAILED", "Could not extract document text.");
        }
    }

    private Extraction txt(Path file) throws IOException {
        String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(Files.readAllBytes(file))).toString();
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        if (text.length() > properties.maxCharacters()) throw textLimit();
        if (text.chars().anyMatch(c -> Character.isISOControl(c) && c != '\n' && c != '\t' && c != '\f')) {
            throw failure("INVALID_TXT", "TXT contains binary control characters.");
        }
        if (text.isBlank()) throw failure("NO_EXTRACTABLE_TEXT", "Document contains no usable text.");
        return new Extraction(List.of(new Section(text, null)), 0, text.length(), null);
    }

    private Extraction pdf(Path file) throws IOException {
        try (PDDocument pdf = Loader.loadPDF(file.toFile())) {
            if (pdf.isEncrypted()) throw failure("PDF_PASSWORD_REQUIRED", "Encrypted PDFs are not supported.");
            if (!pdf.getCurrentAccessPermission().canExtractContent()) throw failure("PDF_EXTRACTION_FORBIDDEN", "PDF does not permit text extraction.");
            int pages = pdf.getNumberOfPages();
            if (pages > properties.maxPages()) throw failure("PAGE_LIMIT_EXCEEDED", "PDF exceeds 10 pages.");
            List<Section> sections = new ArrayList<>();
            int characters = 0;
            int emptyPages = 0;
            for (int page = 1; page <= pages; page++) {
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setSortByPosition(true);
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                LimitedWriter writer = new LimitedWriter(properties.maxCharacters() - characters);
                stripper.writeText(pdf, writer);
                String text = writer.text();
                characters += text.length();
                if (text.isBlank()) emptyPages++;
                else sections.add(new Section(text, page));
            }
            if (sections.isEmpty()) throw failure("NO_EXTRACTABLE_TEXT", "PDF contains no usable text. OCR is not supported.");
            String limitation = "Only extractable text was processed; image content was not analyzed (no OCR).";
            if (emptyPages > 0) limitation += " Pages without extractable text: " + emptyPages + ".";
            return new Extraction(List.copyOf(sections), pages, characters, limitation);
        }
    }

    private static ApiException failure(String code, String message) { return new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, code, message); }
    private static ApiException textLimit() { return failure("TEXT_LIMIT_EXCEEDED", "Extracted text exceeds 50000 characters."); }

    private static class LimitedWriter extends Writer {
        private final int limit;
        private final StringBuilder buffer = new StringBuilder();
        LimitedWriter(int limit) { this.limit = limit; }
        @Override public void write(char[] chars, int offset, int length) {
            if ((long) buffer.length() + length > limit) throw textLimit();
            buffer.append(chars, offset, length);
        }
        @Override public void flush() {}
        @Override public void close() {}
        String text() { return buffer.toString(); }
    }
}
