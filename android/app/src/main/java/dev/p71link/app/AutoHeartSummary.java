package dev.p71link.app;

import dev.p71link.protocol.AutoHeartAverage;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The one automatic heart-rate summary shown on Health, Heart rate and Activity and sleep. It reads the
 * saved records only; rendering never starts a measurement or a sync. Manual readings are not used.
 */
final class AutoHeartSummary {
    private AutoHeartSummary() {}

    /** Summarise the latest automatic day saved on this phone. */
    static AutoHeartAverage.Summary of(HealthLog log) {
        List<AutoHeartAverage.Record> records = new ArrayList<>();
        for (JSONObject o : log.all()) {
            JSONObject v = o.optJSONObject("values");
            Object date = v == null ? null : v.opt("requestedDate");
            Object time = o.opt("time");
            JSONArray a = v == null ? null : v.optJSONArray("samples");
            List<Object> samples = null;
            if (a != null) {
                samples = new ArrayList<>(a.length());
                for (int i = 0; i < a.length(); i++) {
                    Object x = a.opt(i);
                    samples.add(x == JSONObject.NULL ? null : x);
                }
            }
            records.add(new AutoHeartAverage.Record(o.optString("kind", null), date instanceof String ? (String) date : null,
                    time instanceof Number ? ((Number) time).longValue() : 0, samples));
        }
        return AutoHeartAverage.summarize(records);
    }

    /** "Automatic average 72.4 bpm", or an explicit unavailable state. */
    static String headline(AutoHeartAverage.Summary s) {
        if (!s.hasAverage()) return "Automatic average unavailable";
        return String.format(Locale.getDefault(), "Automatic average %.1f bpm", s.meanOneDecimal());
    }

    /** Requested day, received sample count, sync time and exclusions. */
    static String detail(AutoHeartAverage.Summary s, boolean withRange) {
        if (s.day == null) {
            return s.records == 0 ? "No automatic heart-rate history saved. Read history to sync it."
                    : "Saved automatic history has no usable requested date.";
        }
        StringBuilder b = new StringBuilder("Requested day ");
        if (s.day.equals(LocalDate.now())) b.append("today, ");
        b.append(s.day);
        if (s.samplesMissing) b.append(" · no samples saved");
        else b.append(" · ").append(s.count == 1 ? "1 received sample" : s.count + " received samples");
        if (withRange && s.count > 1) b.append(" · range ").append(s.min).append("–").append(s.max).append(" bpm");
        if (s.excluded > 0) b.append(" · ").append(s.excluded).append(s.excluded == 1 ? " value excluded" : " values excluded");
        b.append(" · synced ").append(HealthPage.when(s.savedMs));
        return b.toString();
    }

    /**
     * Health tab row: the same headline and detail as the other screens, so the requested date, received
     * sample count and sync time are always visible and an old saved average cannot look current.
     * Without automatic history it points to Read history; a manual measurement never fills this in.
     */
    static String compact(AutoHeartAverage.Summary s) {
        if (s.day == null) return detail(s, false);
        return headline(s) + ". " + detail(s, false);
    }
}
