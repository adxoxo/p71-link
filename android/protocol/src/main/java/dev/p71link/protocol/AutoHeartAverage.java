package dev.p71link.protocol;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * Daily average of the watch's automatic heart-rate history, derived on display from saved records.
 * Only automatic day records (kind hr_day) are used, never manual readings, and never more than one day.
 * The day is the latest well-formed requested date, even when that day has no usable sample: an older
 * day is never shown in its place. A sample counts when it is an integral number from 1 to 255 (the
 * raw unsigned byte the watch sends); 0 means the watch stored no sample in that slot. Anything else is
 * excluded and counted, never replaced. The mean is sum / count of counted samples. It is not
 * time-weighted, not full-day coverage and not clinically validated. Raw records are never changed.
 */
public final class AutoHeartAverage {
    public static final String KIND = "hr_day";

    private AutoHeartAverage() {}

    /** One saved record as the app stores it; any field may be missing or malformed. */
    public static final class Record {
        final String kind, requestedDate;
        final long savedMs;
        final List<?> samples;

        /**
         * @param kind          record kind; only {@link #KIND} is used
         * @param requestedDate values.requestedDate, expected as yyyy-mm-dd
         * @param savedMs       record time: when this phone saved the sync, not a measurement time
         * @param samples       values.samples elements as stored, or null when the field is missing
         */
        public Record(String kind, String requestedDate, long savedMs, List<?> samples) {
            this.kind = kind;
            this.requestedDate = requestedDate;
            this.savedMs = savedMs;
            this.samples = samples;
        }
    }

    public static final class Summary {
        /** The requested day used, or null when no automatic record has a usable date. */
        public final LocalDate day;
        /** Save (sync) time of the chosen record; 0 when unknown. */
        public final long savedMs;
        /** Counted samples (1..255), the sum of their values, and their lowest and highest values. */
        public final int count;
        public final long sum;
        public final int min, max;
        /** Slots holding 0 (no sample) and values excluded as malformed or outside 0..255. */
        public final int empty, excluded;
        /** True when the chosen record has no samples list at all. */
        public final boolean samplesMissing;
        /** Automatic records seen, including ones without a usable date. */
        public final int records;

        Summary(LocalDate day, long savedMs, int count, long sum, int min, int max, int empty, int excluded,
                boolean samplesMissing, int records) {
            this.day = day;
            this.savedMs = savedMs;
            this.count = count;
            this.sum = sum;
            this.min = min;
            this.max = max;
            this.empty = empty;
            this.excluded = excluded;
            this.samplesMissing = samplesMissing;
            this.records = records;
        }

        /** True when there is at least one counted sample. */
        public boolean hasAverage() { return count > 0; }

        /** The mean rounded half-up to one decimal for display, or null when no sample counted. */
        public BigDecimal meanOneDecimal() {
            if (count == 0) return null;
            return BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(count), 1, RoundingMode.HALF_UP);
        }
    }

    /** Summarise the latest automatic day among {@code records}. */
    public static Summary summarize(List<Record> records) {
        Record best = null;
        LocalDate bestDay = null;
        int automatic = 0;
        if (records != null) {
            for (Record r : records) {
                if (r == null || !KIND.equals(r.kind)) continue;
                automatic++;
                LocalDate d = parseDay(r.requestedDate);
                if (d == null) continue;
                int c = bestDay == null ? 1 : d.compareTo(bestDay);
                if (c > 0 || (c == 0 && r.savedMs >= best.savedMs)) {
                    best = r;
                    bestDay = d;
                }
            }
        }
        if (best == null) return new Summary(null, 0, 0, 0, 0, 0, 0, 0, false, automatic);
        if (best.samples == null) return new Summary(bestDay, best.savedMs, 0, 0, 0, 0, 0, 0, true, automatic);
        int count = 0, empty = 0, excluded = 0, min = 0, max = 0;
        long sum = 0;
        for (Object o : best.samples) {
            long v = sampleValue(o);
            if (v == 0) {
                empty++;
            } else if (v >= 1 && v <= 255) {
                int b = (int) v;
                min = count == 0 ? b : Math.min(min, b);
                max = count == 0 ? b : Math.max(max, b);
                sum += b;
                count++;
            } else {
                excluded++;
            }
        }
        return new Summary(bestDay, best.savedMs, count, sum, min, max, empty, excluded, false, automatic);
    }

    /** A strict yyyy-mm-dd requested date, or null when missing or not well formed. */
    static LocalDate parseDay(String s) {
        if (s == null || s.length() != 10) return null;
        try {
            LocalDate d = LocalDate.parse(s);
            return d.toString().equals(s) ? d : null;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** The integral value of a stored sample, or -1 when it is not an integral finite number. */
    static long sampleValue(Object o) {
        if (o instanceof Integer || o instanceof Long || o instanceof Short || o instanceof Byte) return ((Number) o).longValue();
        if (o instanceof Double || o instanceof Float) {
            double d = ((Number) o).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d) || d != Math.rint(d) || Math.abs(d) > 1e9) return -1;
            return (long) d;
        }
        if (o instanceof BigDecimal) {
            BigDecimal b = (BigDecimal) o;
            try {
                return b.stripTrailingZeros().scale() <= 0 && b.abs().compareTo(BigDecimal.valueOf(1_000_000_000L)) <= 0
                        ? b.longValueExact() : -1;
            } catch (ArithmeticException e) {
                return -1;
            }
        }
        if (o instanceof java.math.BigInteger) {
            java.math.BigInteger b = (java.math.BigInteger) o;
            return b.bitLength() < 32 ? b.longValue() : -1;
        }
        return -1;
    }
}
