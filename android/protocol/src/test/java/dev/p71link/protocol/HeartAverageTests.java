package dev.p71link.protocol;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Automatic heart-rate daily average: sample rules, rounding, day choice, source identity, packet path. */
public final class HeartAverageTests {
    private static int passed, failed;
    private static final List<String> failures = new ArrayList<>();

    interface Body { void run() throws Exception; }

    static void test(String name, Body body) {
        try {
            body.run();
            passed++;
        } catch (Throwable t) {
            failed++;
            failures.add(name + ": " + t);
        }
    }

    static void ok(boolean c, String m) { if (!c) throw new AssertionError(m); }

    static void eq(Object a, Object b, String m) { if (!java.util.Objects.equals(a, b)) throw new AssertionError(m + " expected " + b + " got " + a); }

    static AutoHeartAverage.Record day(String date, long saved, Object... samples) {
        return new AutoHeartAverage.Record("hr_day", date, saved, Arrays.asList(samples));
    }

    static AutoHeartAverage.Summary one(AutoHeartAverage.Record r) { return AutoHeartAverage.summarize(Collections.singletonList(r)); }

    static BigDecimal d(String s) { return new BigDecimal(s); }

    public static void main(String[] args) {
        test("zero is a missing slot: [60, 0, 80] averages 70.0 from 2 samples", () -> {
            AutoHeartAverage.Summary s = one(day("2026-11-02", 1, 60, 0, 80));
            eq(s.count, 2, "count");
            eq(s.sum, 140L, "sum");
            eq(s.empty, 1, "empty slot");
            eq(s.meanOneDecimal(), d("70.0"), "mean");
            eq(s.min, 60, "min");
            eq(s.max, 80, "max");
        });
        test("empty and all-zero days have no average", () -> {
            AutoHeartAverage.Summary e = one(day("2026-11-02", 1));
            ok(!e.hasAverage() && e.meanOneDecimal() == null && e.count == 0, "empty list");
            AutoHeartAverage.Summary z = one(day("2026-11-02", 1, 0, 0, 0, 0));
            ok(!z.hasAverage() && z.meanOneDecimal() == null, "all zero is unavailable, never 0 bpm");
            eq(z.empty, 4, "zeros counted as missing");
        });
        test("malformed, fractional and out-of-byte values are excluded, never replaced", () -> {
            AutoHeartAverage.Summary s = one(day("2026-11-02", 1, 70, null, "72", Double.NaN, Double.POSITIVE_INFINITY, 70.5,
                    -1, 256, 300L, Boolean.TRUE, 80.0, d("90.00"), d("90.5"), 255, 1));
            // Counted: 70, 80.0, 90.00, 255, 1.
            eq(s.count, 5, "count");
            eq(s.sum, 70L + 80 + 90 + 255 + 1, "sum");
            eq(s.excluded, 10, "excluded");
            eq(s.empty, 0, "no zero slots");
            eq(s.meanOneDecimal(), d("99.2"), "mean of counted samples only");
            eq(s.max, 255, "a raw byte 255 is a watch value, not clipped");
        });
        test("one sample keeps its own value and count 1", () -> {
            AutoHeartAverage.Summary s = one(day("2026-11-02", 1, 0, 61, 0));
            eq(s.count, 1, "count");
            eq(s.meanOneDecimal(), d("61.0"), "mean");
        });
        test("one-decimal display rounding is half-up and changes no stored value", () -> {
            eq(one(day("2026-11-02", 1, 70, 71, 71)).meanOneDecimal(), d("70.7"), "70.666");
            eq(one(day("2026-11-02", 1, 70, 71, 71, 71)).meanOneDecimal(), d("70.8"), "70.75 rounds up");
            eq(one(day("2026-11-02", 1, 1, 2)).meanOneDecimal(), d("1.5"), "1.5");
            eq(one(day("2026-11-02", 1, 70, 70, 70, 71)).meanOneDecimal(), d("70.3"), "70.25 rounds up");
            List<Object> raw = new ArrayList<>(Arrays.asList(70, 71, 71));
            AutoHeartAverage.summarize(Collections.singletonList(new AutoHeartAverage.Record("hr_day", "2026-11-02", 1, raw)));
            eq(raw, Arrays.asList(70, 71, 71), "raw samples untouched");
        });
        test("the latest requested day wins even when it has no samples", () -> {
            AutoHeartAverage.Summary s = AutoHeartAverage.summarize(Arrays.asList(
                    day("2026-11-01", 500, 80, 80), day("2026-11-02", 100, 0, 0), day("2026-10-31", 900, 90)));
            eq(s.day.toString(), "2026-11-02", "latest day, not the latest save");
            ok(!s.hasAverage(), "no older average shown instead");
        });
        test("same-day ties use the later save; days are never combined", () -> {
            AutoHeartAverage.Summary s = AutoHeartAverage.summarize(Arrays.asList(
                    day("2026-11-02", 200, 100, 100), day("2026-11-02", 100, 60, 60), day("2026-11-01", 300, 50)));
            eq(s.savedMs, 200L, "later save");
            eq(s.count, 2, "only that record's samples");
            eq(s.meanOneDecimal(), d("100.0"), "no mixing");
        });
        test("records without a well-formed requested date are never used as a day", () -> {
            for (String bad : new String[]{null, "", "2026-13-40", "11/02/2026", "2026-11-2", "2026-11-02T00:00", " 2026-11-02"}) {
                AutoHeartAverage.Summary s = one(day(bad, 1, 70, 80));
                ok(s.day == null && !s.hasAverage(), "bad date " + bad);
                eq(s.records, 1, "record still seen");
            }
            AutoHeartAverage.Summary s = AutoHeartAverage.summarize(Arrays.asList(day("garbage", 999, 99), day("2026-10-30", 1, 70)));
            eq(s.day.toString(), "2026-10-30", "only the dated record");
            eq(s.meanOneDecimal(), d("70.0"), "its own samples");
        });
        test("a chosen day without a samples list is unavailable", () -> {
            AutoHeartAverage.Summary s = one(new AutoHeartAverage.Record("hr_day", "2026-11-02", 1, null));
            ok(s.samplesMissing && !s.hasAverage() && s.day != null, "missing samples");
        });
        test("manual and other records are never used", () -> {
            AutoHeartAverage.Summary s = AutoHeartAverage.summarize(Arrays.asList(
                    new AutoHeartAverage.Record("heart_rate", "2026-11-05", 9999, Arrays.asList(150)),
                    new AutoHeartAverage.Record("activity", "2026-11-04", 9999, Arrays.asList(5000)),
                    day("2026-11-02", 1, 64, 66)));
            eq(s.day.toString(), "2026-11-02", "automatic day only");
            eq(s.meanOneDecimal(), d("65.0"), "manual value excluded");
            eq(s.records, 1, "one automatic record");
            AutoHeartAverage.Summary none = AutoHeartAverage.summarize(Collections.singletonList(
                    new AutoHeartAverage.Record("heart_rate", "2026-11-05", 1, Arrays.asList(72))));
            ok(none.day == null && none.records == 0 && !none.hasAverage(), "manual only: no automatic summary");
            ok(AutoHeartAverage.summarize(null).day == null, "nothing saved");
        });
        test("watch packets to reader samples to the same average", () -> {
            Health.HeartRateDayReader r = new Health.HeartRateDayReader();
            ok(!r.accept(ShortProtocol.frame(0x15, 0, 3, 5)), "header: 3 packets, 5 min");
            ok(!r.accept(ShortProtocol.frame(0x15, 1, 0x10, 0, 0, 0, 70, 0, 80, 0, 0, 0, 0, 0, 0)), "packet 1");
            ok(r.accept(ShortProtocol.frame(0x15, 2, 90, 255, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)), "packet 2 completes");
            int[] raw = r.samples();
            eq(raw.length, 22, "9 + 13 slots");
            // HistorySync saves samples as stored integers; the summary reads them back unchanged.
            List<Object> stored = new ArrayList<>();
            for (int v : raw) stored.add(v);
            AutoHeartAverage.Summary s = one(new AutoHeartAverage.Record("hr_day", "2026-11-02", 1, stored));
            eq(s.count, 5, "70, 80, 90, 255, 1");
            eq(s.empty, 17, "zero slots are missing");
            eq(s.meanOneDecimal(), d("99.2"), "496 / 5");
        });
        System.out.println("heart average passed " + passed + ", failed " + failed);
        for (String f : failures) System.out.println("FAIL " + f);
        System.exit(failed == 0 ? 0 : 1);
    }
}
