package com.sent.promptoptimizer;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Persistent, private-to-this-app history; the newest item is always first. */
public final class HistoryRepository {
    public static final int MAX_RECORDS = 20;
    private static final String FILE = "prompt_optimizer_history";
    private static final String KEY = "items";
    private final SharedPreferences preferences;
    private final List<OptimizedPrompt> records = new ArrayList<>();

    public HistoryRepository(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
        load();
    }

    public synchronized List<OptimizedPrompt> getAll() {
        return Collections.unmodifiableList(new ArrayList<>(records));
    }

    public synchronized void add(OptimizedPrompt item) {
        if (item == null) return;
        records.removeIf(old -> old.getCreatedAt() == item.getCreatedAt() && old.getContent().equals(item.getContent()));
        records.add(0, item);
        trimToLimit(records);
        persist();
    }

    static void trimToLimit(List<OptimizedPrompt> items) {
        while (items.size() > MAX_RECORDS) items.remove(items.size() - 1);
    }

    public synchronized void removeAt(int index) {
        if (index >= 0 && index < records.size()) {
            records.remove(index);
            persist();
        }
    }

    public synchronized void clear() {
        records.clear();
        preferences.edit().remove(KEY).apply();
    }

    private void load() {
        records.clear();
        try {
            JSONArray array = new JSONArray(preferences.getString(KEY, "[]"));
            for (int i = 0; i < array.length() && i < MAX_RECORDS; i++) {
                JSONObject object = array.optJSONObject(i);
                if (object == null) continue;
                String content = object.optString("content", "");
                if (content.isEmpty()) continue;
                records.add(new OptimizedPrompt(
                    object.optString("scenario", "通用写作"),
                    object.optString("style", "清晰具体"),
                    object.optString("content", ""),
                    object.optLong("createdAt", 0L),
                    object.optString("originalInput", PromptOptimizer.extractOriginal(content))
                ));
            }
        } catch (Exception ignored) {
            records.clear();
        }
    }

    private void persist() {
        JSONArray array = new JSONArray();
        try {
            for (OptimizedPrompt record : records) {
                JSONObject item = new JSONObject();
                item.put("scenario", record.getScenario());
                item.put("style", record.getStyle());
                item.put("content", record.getContent());
                item.put("originalInput", record.getOriginalInput());
                item.put("createdAt", record.getCreatedAt());
                array.put(item);
            }
        } catch (org.json.JSONException ignored) {
            return;
        }
        preferences.edit().putString(KEY, array.toString()).apply();
    }
}
