package com.devflow.project;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import java.util.Arrays;
import java.util.List;

/** project_members.restrictions: permission keys, comma-separated and sorted; NULL for none. */
@Converter
public class RestrictionsConverter implements AttributeConverter<List<String>, String> {

    @Override
    public String convertToDatabaseColumn(List<String> keys) {
        return keys == null || keys.isEmpty() ? null : String.join(",", keys.stream().sorted().distinct().toList());
    }

    @Override
    public List<String> convertToEntityAttribute(String column) {
        return column == null || column.isBlank() ? List.of()
                : Arrays.stream(column.split(",")).map(String::trim).filter(key -> !key.isEmpty()).toList();
    }
}
