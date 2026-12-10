package com.photopack.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Calendar;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.Test;

public class SimplePdfWriterTest {
    /** Small JPEGs kept in src/test/resources. */
    private static byte[] jpeg(String name) throws IOException {
        try (InputStream in = SimplePdfWriterTest.class.getResourceAsStream("/" + name)) {
            assertNotNull(name, in);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) != -1) out.write(buffer, 0, n);
            return out.toByteArray();
        }
    }

    private static byte[] sample() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        SimplePdfWriter pdf = new SimplePdfWriter(out);
        pdf.addJpegPage(jpeg("wide.jpg"), 1200, 800); // landscape
        pdf.addJpegPage(jpeg("tall.jpg"), 600, 900); // portrait
        pdf.addJpegPage(jpeg("square.jpg"), 500, 500); // square
        pdf.finish(Calendar.getInstance());
        return out.toByteArray();
    }

    @Test
    public void writesAValidStructure() throws IOException {
        byte[] bytes = sample();
        String text = new String(bytes, StandardCharsets.ISO_8859_1);

        assertTrue(text.startsWith("%PDF-1.4\n"));
        assertTrue(text.endsWith("%%EOF\n"));
        assertTrue(text.contains("/Type /Pages /Kids [5 0 R 8 0 R 11 0 R] /Count 3"));
        assertTrue(text.contains("/MediaBox [0 0 841.89 595.28]")); // landscape page
        assertTrue(text.contains("/MediaBox [0 0 595.28 841.89]")); // portrait page

        // Every cross-reference entry points at the start of its object.
        Matcher start = Pattern.compile("startxref\n(\\d+)\n").matcher(text);
        assertTrue(start.find());
        int xref = Integer.parseInt(start.group(1));
        assertTrue(text.startsWith("xref\n0 13\n", xref));
        Matcher entry = Pattern.compile("(\\d{10}) 00000 n \n").matcher(text.substring(xref));
        int id = 1;
        while (entry.find()) {
            int offset = Integer.parseInt(entry.group(1));
            assertTrue("object " + id, text.startsWith(id + " 0 obj\n", offset));
            id++;
        }
        assertEquals(13, id);
    }

    @Test
    public void numbersStayWesternInArabic() throws IOException {
        Locale saved = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("ar", "EG"));
            String text = new String(sample(), StandardCharsets.ISO_8859_1);
            assertTrue(text.contains("/MediaBox [0 0 595.28 841.89]"));
        } finally {
            Locale.setDefault(saved);
        }
    }

    @Test
    public void photosFitInsideTheMarginsAndAreCentered() throws IOException {
        String text = new String(sample(), StandardCharsets.ISO_8859_1);
        Matcher m = Pattern.compile("q ([\\d.]+) 0 0 ([\\d.]+) ([\\d.]+) ([\\d.]+) cm").matcher(text);
        assertTrue(m.find()); // the landscape page
        float w = Float.parseFloat(m.group(1));
        float h = Float.parseFloat(m.group(2));
        float x = Float.parseFloat(m.group(3));
        float y = Float.parseFloat(m.group(4));
        assertEquals(1200f / 800f, w / h, 0.001f);
        assertEquals(SimplePdfWriter.A4_HEIGHT - 2 * SimplePdfWriter.MARGIN, w, 0.01f);
        assertEquals(SimplePdfWriter.A4_WIDTH, 2 * y + h, 0.01f);
        assertEquals(SimplePdfWriter.MARGIN, x, 0.01f);
    }

    /** Leaves a sample for checking with other PDF tools (build/test-pdf/sample.pdf). */
    @Test
    public void writesSampleFile() throws IOException {
        File dir = new File("build/test-pdf");
        assertTrue(dir.isDirectory() || dir.mkdirs());
        try (FileOutputStream out = new FileOutputStream(new File(dir, "sample.pdf"))) {
            out.write(sample());
        }
    }
}
