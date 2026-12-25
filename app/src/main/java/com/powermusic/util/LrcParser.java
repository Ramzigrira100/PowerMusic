package com.powermusic.util;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LrcParser {
    private static final Pattern LRC_TIMESTAMP_PATTERN =
            Pattern.compile("^\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]");
    private static final Pattern LRC_OFFSET_PATTERN =
            Pattern.compile("^\\[offset:\\s*([+-]?\\d{1,7})\\s*]", Pattern.CASE_INSENSITIVE);
    private static final int MAX_LINES = 5000;
    private static final int MAX_LINE_CHARS = 1000;
    /** Input cap: lyrics beyond this are truncated, never parsed unbounded. */
    private static final int MAX_INPUT_CHARS = 512 * 1024;
    private static final int MAX_TIMESTAMPS_PER_LINE = 32;

    public static class LyricLine {
        public final long timeMs;
        public final String text;

        public LyricLine(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text != null ? text : "";
        }
    }

    private LrcParser() {}

    public static List<LyricLine> parse(String rawText) {
        List<LyricLine> lines = new ArrayList<>();
        if (rawText == null || rawText.trim().isEmpty()) {
            return lines;
        }
        String bounded = rawText.length() > MAX_INPUT_CHARS
                ? rawText.substring(0, MAX_INPUT_CHARS)
                : rawText;
        String[] rawLines = bounded.split("\\r?\\n");
        boolean anyTimed = false;
        long offsetMs = 0L;

        for (String raw : rawLines) {
            if (lines.size() >= MAX_LINES) break;
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) continue;
            if (trimmed.length() > MAX_LINE_CHARS) {
                trimmed = trimmed.substring(0, MAX_LINE_CHARS);
            }

            Matcher offsetMatcher = LRC_OFFSET_PATTERN.matcher(trimmed);
            if (offsetMatcher.find()) {
                // LRC spec: a positive offset makes lyrics appear sooner.
                offsetMs = parseLongSafe(offsetMatcher.group(1));
                continue;
            }

            // Consume only LEADING timestamp tags; brackets inside the lyric
            // text itself are preserved instead of truncating the line.
            List<Long> timestamps = new ArrayList<>();
            String rest = trimmed;
            Matcher matcher = LRC_TIMESTAMP_PATTERN.matcher(rest);
            while (matcher.find() && timestamps.size() < MAX_TIMESTAMPS_PER_LINE) {
                anyTimed = true;
                long min = parseLongSafe(matcher.group(1));
                long sec = parseLongSafe(matcher.group(2));
                String fracStr = matcher.group(3);
                long ms = 0;
                if (fracStr != null) {
                    long val = parseLongSafe(fracStr);
                    if (fracStr.length() == 1) ms = val * 100L;
                    else if (fracStr.length() == 2) ms = val * 10L;
                    else ms = val;
                }
                timestamps.add(Math.max(0L, min * 60_000L + sec * 1000L + ms - offsetMs));
                rest = rest.substring(matcher.end());
                matcher = LRC_TIMESTAMP_PATTERN.matcher(rest);
            }

            if (!timestamps.isEmpty()) {
                String lyricText = rest.trim();
                if (!lyricText.isEmpty()) {
                    for (long ts : timestamps) {
                        if (lines.size() >= MAX_LINES) break;
                        lines.add(new LyricLine(ts, lyricText));
                    }
                }
            } else if (!isMetadataTag(trimmed)) {
                lines.add(new LyricLine(-1L, trimmed));
            }
        }

        if (anyTimed) {
            // Untimed lines sort first (timeMs=-1) but no longer disable
            // active-line highlighting for the timed lines after them.
            Collections.sort(lines, Comparator.comparingLong(l -> l.timeMs));
        }
        return lines;
    }

    private static boolean isMetadataTag(String line) {
        String lower = line.toLowerCase(Locale.US);
        return lower.startsWith("[ti:") || lower.startsWith("[ar:")
                || lower.startsWith("[al:") || lower.startsWith("[by:")
                || lower.startsWith("[offset:") || lower.startsWith("[length:")
                || lower.startsWith("[re:") || lower.startsWith("[ve:");
    }

    public static int findActiveLineIndex(List<LyricLine> lines, long positionMs) {
        if (lines == null || lines.isEmpty()) return -1;
        // Lines are sorted by timeMs (untimed lines carry -1 and sort
        // first), so binary-search the last line at or before positionMs.
        // This runs on every progress tick.
        int lo = 0;
        int hi = lines.size() - 1;
        int active = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            long ts = lines.get(mid).timeMs;
            if (ts < 0 || ts <= positionMs) {
                if (ts >= 0) active = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return active;
    }

    private static long parseLongSafe(String s) {
        if (s == null) return 0L;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0L;
        }
    }
}
