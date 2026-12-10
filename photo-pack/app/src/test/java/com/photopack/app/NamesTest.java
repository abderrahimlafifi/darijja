package com.photopack.app;

import static org.junit.Assert.assertEquals;

import java.util.Arrays;
import java.util.Calendar;
import java.util.Locale;
import org.junit.Test;

public class NamesTest {
    @Test
    public void outputNameUsesTheDateWithWesternDigits() {
        Locale saved = Locale.getDefault();
        try {
            Locale.setDefault(new Locale("ar", "MA"));
            Calendar day = Calendar.getInstance();
            day.set(2026, Calendar.JULY, 4);
            assertEquals("converted-2026-07-04.pdf", Names.outputName("pdf", day));
            assertEquals("converted-2026-07-04.zip", Names.outputName("zip", day));
        } finally {
            Locale.setDefault(saved);
        }
    }

    @Test
    public void duplicatesAreNumbered() {
        assertEquals(Arrays.asList("photo.jpg", "photo (1).jpg", "photo (2).jpg"),
                Names.dedupe(Arrays.asList("photo.jpg", "photo.jpg", "photo.jpg")));
        assertEquals(Arrays.asList("IMG.JPG", "img (1).jpg"),
                Names.dedupe(Arrays.asList("IMG.JPG", "img.jpg")));
        assertEquals(Arrays.asList("x.jpg", "x (1).jpg", "x (2).jpg"),
                Names.dedupe(Arrays.asList("x.jpg", "x (1).jpg", "x.jpg")));
        assertEquals(Arrays.asList("scan", "scan (1)"),
                Names.dedupe(Arrays.asList("scan", "scan")));
    }

    @Test
    public void safeNameKeepsOnlyTheFileName() {
        assertEquals("photo.jpg", Names.safeName("DCIM/Camera/photo.jpg", "x"));
        assertEquals("photo.jpg", Names.safeName("C:\\Users\\me\\photo.jpg", "x"));
        assertEquals("passwd", Names.safeName("../../etc/passwd", "x"));
        assertEquals("badname.jpg", Names.safeName("bad\u0000name.jpg", "x"));
        assertEquals("صورة العيد.jpg", Names.safeName("صورة العيد.jpg", "x"));
        assertEquals("photo-3.jpg", Names.safeName(null, "photo-3.jpg"));
        assertEquals("photo-3.jpg", Names.safeName("...", "photo-3.jpg"));
    }

    @Test
    public void uniqueNamesAreHandedOutInOrder() {
        Names.Unique names = new Names.Unique();
        assertEquals("a.jpg", names.claim("a.jpg"));
        assertEquals("b.jpg", names.claim("b.jpg"));
        assertEquals("A (1).JPG", names.claim("A.JPG"));
        assertEquals("a (2).jpg", names.claim("a.jpg"));
    }

    @Test
    public void extensionIsAddedOnlyWhenMissing() {
        assertEquals("IMG_2041.jpg", Names.withExtension("IMG_2041", "jpg"));
        assertEquals("scan.png", Names.withExtension("scan.png", "jpg"));
        assertEquals("photo-1", Names.withExtension("photo-1", null));
        assertEquals("photo-1", Names.withExtension("photo-1", ""));
    }
}
