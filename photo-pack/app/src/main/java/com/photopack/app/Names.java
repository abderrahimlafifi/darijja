package com.photopack.app;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** File name helpers. Plain Java, so they can be tested on the computer. */
final class Names {
    private Names() {}

    /** converted-YYYY-MM-DD.pdf, always with Western digits whatever the phone language. */
    static String outputName(String extension, Calendar day) {
        return String.format(Locale.US, "converted-%04d-%02d-%02d.%s",
                day.get(Calendar.YEAR), day.get(Calendar.MONTH) + 1,
                day.get(Calendar.DAY_OF_MONTH), extension);
    }

    /** Keep only the last part of a name and drop characters that can't be in file names. */
    static String safeName(String raw, String fallback) {
        String name = raw == null ? "" : raw;
        name = name.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        StringBuilder out = new StringBuilder(name.length());
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c >= 0x20 && c != 0x7f) out.append(c);
        }
        name = out.toString().trim();
        while (name.startsWith(".")) name = name.substring(1);
        name = name.trim();
        return name.isEmpty() ? fallback : name;
    }

    /** Hands out names that are unique ignoring case: "photo.jpg", "photo (1).jpg", ... */
    static final class Unique {
        private final Set<String> taken = new HashSet<>();

        String claim(String name) {
            String candidate = name;
            if (taken.contains(candidate.toLowerCase(Locale.ROOT))) {
                int dot = name.lastIndexOf('.');
                String stem = dot > 0 ? name.substring(0, dot) : name;
                String ext = dot > 0 ? name.substring(dot) : "";
                int n = 1;
                do {
                    candidate = stem + " (" + n++ + ")" + ext;
                } while (taken.contains(candidate.toLowerCase(Locale.ROOT)));
            }
            taken.add(candidate.toLowerCase(Locale.ROOT));
            return candidate;
        }
    }

    static List<String> dedupe(List<String> names) {
        Unique unique = new Unique();
        List<String> result = new ArrayList<>(names.size());
        for (String name : names) result.add(unique.claim(name));
        return result;
    }

    /** Add an extension when a name has none, e.g. "IMG_2041" from an image/jpeg photo. */
    static String withExtension(String name, String extension) {
        if (extension == null || extension.isEmpty() || !extension(name).isEmpty()) return name;
        return name + "." + extension;
    }

    static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }
}
