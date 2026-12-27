package com.traveler.client;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Pinyin search helper for Chinese item names, backed by a compact syllable table bundled with the mod. */
final class TravelerPinyin {
    private static final int MAX_VARIANTS = 16;
    private static final Map<Character, List<String>> READINGS = new HashMap<>();
    private static boolean loaded;

    private TravelerPinyin() {
    }

    private static void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        try (InputStream stream = TravelerPinyin.class.getClassLoader()
                .getResourceAsStream("assets/traveler/pinyin.txt")) {
            if (stream == null) {
                return;
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    int space = line.indexOf(' ');
                    if (space <= 0) {
                        continue;
                    }
                    String syllable = line.substring(0, space);
                    for (int i = space + 1; i < line.length(); i++) {
                        READINGS.computeIfAbsent(line.charAt(i), ignored -> new ArrayList<>()).add(syllable);
                    }
                }
            }
        } catch (Exception ignored) {
        }
    }

    static boolean matches(String text, String query) {
        if (text == null) {
            return false;
        }
        if (query == null || query.isEmpty()) {
            return true;
        }
        if (text.toLowerCase(Locale.ROOT).contains(query)) {
            return true;
        }
        String needle = normalize(query);
        if (needle.isEmpty()) {
            return false;
        }
        load();
        List<String> full = new ArrayList<>(List.of(""));
        List<String> initials = new ArrayList<>(List.of(""));
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            List<String> readings = READINGS.get(ch);
            if (readings == null) {
                if (Character.isLetterOrDigit(ch)) {
                    String lower = String.valueOf(ch).toLowerCase(Locale.ROOT);
                    for (int j = 0; j < full.size(); j++) {
                        full.set(j, full.get(j) + lower);
                        initials.set(j, initials.get(j) + lower);
                    }
                }
                continue;
            }
            List<String> nextFull = new ArrayList<>();
            List<String> nextInitials = new ArrayList<>();
            int limit = Math.min(readings.size(), 3);
            for (int j = 0; j < full.size(); j++) {
                for (int r = 0; r < limit && nextFull.size() < MAX_VARIANTS; r++) {
                    String syllable = readings.get(r);
                    nextFull.add(full.get(j) + syllable);
                    nextInitials.add(initials.get(j) + syllable.charAt(0));
                }
            }
            full = nextFull;
            initials = nextInitials;
        }
        for (int i = 0; i < full.size(); i++) {
            if (full.get(i).contains(needle) || initials.get(i).contains(needle)) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(String query) {
        StringBuilder builder = new StringBuilder(query.length());
        for (int i = 0; i < query.length(); i++) {
            char ch = Character.toLowerCase(query.charAt(i));
            if (ch >= 'a' && ch <= 'z') {
                builder.append(ch == 'v' ? 'u' : ch);
            }
        }
        return builder.toString();
    }
}
