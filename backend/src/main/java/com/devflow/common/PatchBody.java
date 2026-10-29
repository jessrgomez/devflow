package com.devflow.common;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A PATCH request body: only the fields it contains change, and a field sent
 * as null is cleared (unlike a field that is left out). Reading a field with
 * the wrong JSON type fails with a 400 naming that field.
 */
public class PatchBody {

    private final Map<String, Object> fields;

    public PatchBody(Map<String, Object> fields) {
        this.fields = fields == null ? Map.of() : fields;
    }

    public boolean has(String field) {
        return fields.containsKey(field);
    }

    /** The field's text, or {@code fallback} when the field isn't in the body. Null stays null. */
    public String string(String field, String fallback) {
        if (!has(field)) {
            return fallback;
        }
        Object value = fields.get(field);
        if (value == null || value instanceof String) {
            return (String) value;
        }
        throw wrongType(field);
    }

    public Integer integer(String field, Integer fallback) {
        if (!has(field)) {
            return fallback;
        }
        Object value = fields.get(field);
        if (value == null) {
            return null;
        }
        if (value instanceof Number number && number.doubleValue() == Math.rint(number.doubleValue())
                && Math.abs(number.doubleValue()) <= Integer.MAX_VALUE) {
            return number.intValue();
        }
        throw wrongType(field);
    }

    /** A true/false field; null isn't allowed (there's nothing to clear). */
    public boolean bool(String field, boolean fallback) {
        if (!has(field)) {
            return fallback;
        }
        if (fields.get(field) instanceof Boolean value) {
            return value;
        }
        throw wrongType(field);
    }

    public List<String> stringList(String field, List<String> fallback) {
        return list(field, fallback, item -> {
            if (item instanceof String text) {
                return text;
            }
            throw wrongType(field);
        });
    }

    /** A list of JSON objects, each turned into a value by {@code convert}. */
    public <T> List<T> objectList(String field, List<T> fallback, Function<Map<String, Object>, T> convert) {
        return list(field, fallback, item -> {
            if (item instanceof Map<?, ?> map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> object = (Map<String, Object>) map;
                return convert.apply(object);
            }
            throw wrongType(field);
        });
    }

    private <T> List<T> list(String field, List<T> fallback, Function<Object, T> convert) {
        if (!has(field)) {
            return fallback;
        }
        if (!(fields.get(field) instanceof List<?> items)) {
            throw wrongType(field);
        }
        List<T> result = new ArrayList<>(items.size());
        for (Object item : items) {
            result.add(convert.apply(item));
        }
        return result;
    }

    private static ValidationException wrongType(String field) {
        return ValidationException.of(field, "This value has the wrong type.");
    }
}
