package com.taskq.jobs.pdfgenerator;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * PDF Generator. Renders {@code payload.textContent} (or generated filler) into a genuinely
 * valid PDF 1.4 document — correct header, object table, xref and trailer — written byte-by-byte
 * rather than via a PDF library, keeping this job zero-dependency like the other nine
 * (docs/09-docker-jobs.md). It is a minimal text-layout generator, not a full layout engine:
 * one font, fixed leading, mechanical page breaks.
 *
 * <p>Simulated failure (~8%, per docs/09-docker-jobs.md): a malformed template.
 */
public final class Main {

    private static final double FAILURE_RATE = 0.08;
    private static final int LINES_PER_PAGE = 46;
    private static final int FONT_SIZE = 11;
    private static final int LEADING = 15;

    public static void main(String[] args) {
        long start = System.currentTimeMillis();
        String correlationId = JobEnv.get("CORRELATION_ID", "unknown");
        String payload = JobEnv.get("PAYLOAD_JSON", "");

        String textContent = JobEnv.stringField(payload, "textContent");
        int documentCount = JobEnv.intField(payload, "documentCount", 3, 1, 200);
        int paragraphs = JobEnv.intField(payload, "paragraphs", 40, 1, 5000);

        JobEnv.log(correlationId, "PDF Generator starting: documentCount=" + documentCount
                + " " + (textContent != null ? "supplied content" : paragraphs + " generated paragraphs"));

        try {
            if (JobEnv.shouldFail(payload, FAILURE_RATE)) {
                throw new IllegalStateException("Malformed template: unresolved placeholder '{{body}}'");
            }

            long totalBytes = 0;
            for (int i = 1; i <= documentCount; i++) {
                List<String> lines = textContent != null
                        ? List.of(textContent.split("\\R"))
                        : generateLines(paragraphs);
                byte[] pdf = renderPdf("TaskQ Report " + i, lines);
                totalBytes += pdf.length;
                JobEnv.log(correlationId, "  document " + i + ": " + lines.size() + " lines, "
                        + pdf.length / 1024 + " KB");
            }

            JobEnv.paceTo(start, payload);
            JobEnv.log(correlationId, "Completed: " + documentCount + " PDFs generated, "
                    + totalBytes / 1024 + " KB total, exiting 0");
            System.exit(0);
        } catch (Exception e) {
            JobEnv.log(correlationId, "FAILED: " + e.getMessage() + ", exiting 1");
            System.exit(1);
        }
    }

    private static List<String> generateLines(int paragraphs) {
        List<String> lines = new ArrayList<>();
        for (int p = 1; p <= paragraphs; p++) {
            lines.add("Section " + p);
            lines.add("This paragraph documents throughput, latency and error-rate observations");
            lines.add("captured during the reporting window for section " + p + ".");
            lines.add("");
        }
        return lines;
    }

    /** Assembles a valid PDF: objects, a correct byte-offset xref table, and a trailer. */
    private static byte[] renderPdf(String title, List<String> lines) throws IOException {
        List<List<String>> pages = paginate(lines);
        List<byte[]> objects = new ArrayList<>();

        // 1: Catalog, 2: Pages, 3: Font, then one Page + one Contents object per page.
        int firstPageObj = 4;
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < pages.size(); i++) {
            kids.append(firstPageObj + i * 2).append(" 0 R ");
        }

        objects.add(bytes("<< /Type /Catalog /Pages 2 0 R >>"));
        objects.add(bytes("<< /Type /Pages /Count " + pages.size() + " /Kids [" + kids.toString().trim() + "] >>"));
        objects.add(bytes("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>"));

        for (int i = 0; i < pages.size(); i++) {
            int contentsObj = firstPageObj + i * 2 + 1;
            objects.add(bytes("<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] "
                    + "/Resources << /Font << /F1 3 0 R >> >> /Contents " + contentsObj + " 0 R >>"));

            StringBuilder stream = new StringBuilder("BT /F1 " + FONT_SIZE + " Tf " + LEADING + " TL 54 738 Td\n");
            if (i == 0) {
                stream.append('(').append(escape(title)).append(") Tj T*\nT*\n");
            }
            for (String line : pages.get(i)) {
                stream.append('(').append(escape(line)).append(") Tj T*\n");
            }
            stream.append("ET");
            byte[] streamBytes = bytes(stream.toString());
            objects.add(bytes("<< /Length " + streamBytes.length + " >>\nstream\n"
                    + stream + "\nendstream"));
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(bytes("%PDF-1.4\n"));
        int[] offsets = new int[objects.size() + 1];
        for (int i = 0; i < objects.size(); i++) {
            offsets[i + 1] = out.size();
            out.write(bytes((i + 1) + " 0 obj\n"));
            out.write(objects.get(i));
            out.write(bytes("\nendobj\n"));
        }

        int xrefStart = out.size();
        StringBuilder xref = new StringBuilder("xref\n0 " + (objects.size() + 1) + "\n0000000000 65535 f \n");
        for (int i = 1; i <= objects.size(); i++) {
            xref.append(String.format("%010d 00000 n %n", offsets[i]));
        }
        xref.append("trailer\n<< /Size ").append(objects.size() + 1)
                .append(" /Root 1 0 R >>\nstartxref\n").append(xrefStart).append("\n%%EOF");
        out.write(bytes(xref.toString()));
        return out.toByteArray();
    }

    private static List<List<String>> paginate(List<String> lines) {
        List<List<String>> pages = new ArrayList<>();
        for (int i = 0; i < lines.size(); i += LINES_PER_PAGE) {
            pages.add(lines.subList(i, Math.min(i + LINES_PER_PAGE, lines.size())));
        }
        return pages.isEmpty() ? List.of(List.of("")) : pages;
    }

    /** PDF string literals must escape backslash and both parentheses. */
    private static String escape(String text) {
        return text.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)");
    }

    private static byte[] bytes(String s) {
        return s.getBytes(StandardCharsets.ISO_8859_1);
    }

    private Main() {
    }
}
