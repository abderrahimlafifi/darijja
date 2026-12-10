package com.photopack.app;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/**
 * Writes a PDF with one JPEG photo per page, streamed straight to the output.
 *
 * Photos are embedded as JPEG data, so the PDF stays about as small as the
 * photos themselves. Each page is A4, turned to landscape for wide photos,
 * with the photo fit inside a small margin and centered.
 */
final class SimplePdfWriter {
    static final float A4_WIDTH = 595.28f;
    static final float A4_HEIGHT = 841.89f;
    static final float MARGIN = 18f; // a quarter inch

    private final OutputStream out;
    private final TreeMap<Integer, Long> offsets = new TreeMap<>();
    private final List<Integer> pages = new ArrayList<>();
    private long position;
    private int nextId = 3; // 1 is the catalog, 2 the page tree

    SimplePdfWriter(OutputStream out) throws IOException {
        this.out = out;
        write("%PDF-1.4\n");
        // A comment with high bytes tells tools the file is binary.
        writeBytes(new byte[] {'%', (byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'});
    }

    int pageCount() {
        return pages.size();
    }

    /** Add one page showing a baseline RGB JPEG of the given pixel size. */
    void addJpegPage(byte[] jpeg, int width, int height) throws IOException {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("empty image");
        int imageId = nextId++;
        int contentId = nextId++;
        int pageId = nextId++;

        boolean landscape = width > height;
        float pageW = landscape ? A4_HEIGHT : A4_WIDTH;
        float pageH = landscape ? A4_WIDTH : A4_HEIGHT;
        float scale = Math.min((pageW - 2 * MARGIN) / width, (pageH - 2 * MARGIN) / height);
        float drawW = width * scale;
        float drawH = height * scale;
        float x = (pageW - drawW) / 2;
        float y = (pageH - drawH) / 2;

        begin(imageId);
        write(String.format(Locale.US,
                "<< /Type /XObject /Subtype /Image /Width %d /Height %d /ColorSpace /DeviceRGB"
                        + " /BitsPerComponent 8 /Filter /DCTDecode /Length %d >>\nstream\n",
                width, height, jpeg.length));
        writeBytes(jpeg);
        write("\nendstream\nendobj\n");

        byte[] content = String.format(Locale.US, "q %.3f 0 0 %.3f %.3f %.3f cm /Im0 Do Q",
                drawW, drawH, x, y).getBytes(StandardCharsets.US_ASCII);
        begin(contentId);
        write(String.format(Locale.US, "<< /Length %d >>\nstream\n", content.length));
        writeBytes(content);
        write("\nendstream\nendobj\n");

        begin(pageId);
        write(String.format(Locale.US,
                "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 %.2f %.2f]"
                        + " /Resources << /XObject << /Im0 %d 0 R >> /ProcSet [/PDF /ImageC] >>"
                        + " /Contents %d 0 R >>\nendobj\n",
                pageW, pageH, imageId, contentId));
        pages.add(pageId);
    }

    /** Write the page tree, cross-reference table and trailer. Does not close the stream. */
    void finish(Calendar now) throws IOException {
        if (pages.isEmpty()) throw new IllegalStateException("no pages");

        begin(1);
        write("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n");

        StringBuilder kids = new StringBuilder();
        for (int id : pages) kids.append(id).append(" 0 R ");
        begin(2);
        write(String.format(Locale.US, "<< /Type /Pages /Kids [%s] /Count %d >>\nendobj\n",
                kids.toString().trim(), pages.size()));

        int infoId = nextId++;
        begin(infoId);
        write(String.format(Locale.US,
                "<< /Producer (Photo Pack) /CreationDate (D:%04d%02d%02d%02d%02d%02d) >>\nendobj\n",
                now.get(Calendar.YEAR), now.get(Calendar.MONTH) + 1, now.get(Calendar.DAY_OF_MONTH),
                now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), now.get(Calendar.SECOND)));

        long xref = position;
        int size = nextId;
        StringBuilder table = new StringBuilder();
        table.append("xref\n0 ").append(size).append('\n');
        table.append("0000000000 65535 f \n");
        for (int id = 1; id < size; id++) {
            Long offset = offsets.get(id);
            if (offset == null) {
                table.append("0000000000 65535 f \n");
            } else {
                table.append(String.format(Locale.US, "%010d 00000 n \n", offset));
            }
        }
        write(table.toString());
        write(String.format(Locale.US,
                "trailer\n<< /Size %d /Root 1 0 R /Info %d 0 R >>\nstartxref\n%d\n%%%%EOF\n",
                size, infoId, xref));
        out.flush();
    }

    private void begin(int id) throws IOException {
        offsets.put(id, position);
        write(id + " 0 obj\n");
    }

    private void write(String text) throws IOException {
        writeBytes(text.getBytes(StandardCharsets.US_ASCII));
    }

    private void writeBytes(byte[] bytes) throws IOException {
        out.write(bytes);
        position += bytes.length;
    }
}
