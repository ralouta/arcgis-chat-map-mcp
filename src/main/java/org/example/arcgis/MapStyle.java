package org.example.arcgis;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

/** Validates the requested fields and copies only those needed by the map. */
final class MapStyle {
    private final Map<String, String> fields = new LinkedHashMap<>();
    private final String classificationField;
    private final String classificationType;
    private boolean classificationPresent;

    MapStyle(JSONObject input) {
        Object rawStyle = input.opt("style");
        if (rawStyle != null && !(rawStyle instanceof JSONObject)) {
            throw new IllegalArgumentException("style must be an object.");
        }
        JSONObject style = (JSONObject) rawStyle;
        if (style == null) {
            classificationField = null;
            classificationType = null;
        } else {
            classificationField = fieldName(style.opt("field"));
            classificationType = style.optString("type");
            if (!"categorical".equals(classificationType) && !"numeric".equals(classificationType)) {
                throw new IllegalArgumentException("style.type must be categorical or numeric.");
            }
            fields.put(classificationField, "data0");
        }
        Object rawPopupFields = input.opt("popupFields");
        if (rawPopupFields != null && !(rawPopupFields instanceof JSONArray)) {
            throw new IllegalArgumentException("popupFields must be an array.");
        }
        JSONArray popupFields = (JSONArray) rawPopupFields;
        if (popupFields != null) {
            if (popupFields.length() > 5) {
                throw new IllegalArgumentException("popupFields may contain at most five fields.");
            }
            for (int i = 0; i < popupFields.length(); i++) {
                String name = fieldName(popupFields.opt(i));
                if (!fields.containsKey(name)) {
                    fields.put(name, "data" + fields.size());
                }
            }
        }
    }

    private static String fieldName(Object value) {
        if (!(value instanceof String name) || name.isBlank() || name.length() > 128) {
            throw new IllegalArgumentException("Field names must be non-empty strings of at most 128 characters.");
        }
        return name;
    }

    JSONObject attributes(JSONObject source) {
        JSONObject result = new JSONObject();
        for (var entry : fields.entrySet()) {
            String name = entry.getKey();
            if (source != null && source.has(name) && name.equals(classificationField)) {
                classificationPresent = true;
            }
            Object value = source == null ? null : source.opt(name);
            if (value == null || value == JSONObject.NULL) {
                continue;
            }
            if (!(value instanceof String || value instanceof Number || value instanceof Boolean)) {
                throw new IllegalArgumentException("Selected field values must be strings, numbers, booleans, or null.");
            }
            if (name.equals(classificationField) && "numeric".equals(classificationType)) {
                if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())) {
                    throw new IllegalArgumentException("Numeric classification requires finite numbers or null.");
                }
                result.put(entry.getValue(), number.doubleValue());
            } else {
                String text = value.toString();
                if (text.length() > 1000) {
                    throw new IllegalArgumentException("Selected field values must be at most 1000 characters.");
                }
                result.put(entry.getValue(), text);
            }
        }
        return result;
    }

    void finish(JSONObject output, int count) {
        if (classificationField != null && count > 0 && !classificationPresent) {
            throw new IllegalArgumentException("The classification field is absent from the returned attributes.");
        }
        if (classificationField != null) {
            output.put("style", new JSONObject().put("field", fields.get(classificationField))
                .put("type", classificationType).put("label", classificationField));
        }
        List<JSONObject> selected = new ArrayList<>();
        for (var entry : fields.entrySet()) {
            selected.add(new JSONObject().put("name", entry.getValue()).put("label", entry.getKey())
                .put("type", entry.getKey().equals(classificationField) && "numeric".equals(classificationType)
                    ? "double" : "string"));
        }
        if (!selected.isEmpty()) {
            output.put("selectedFields", new JSONArray(selected));
        }
    }
}
