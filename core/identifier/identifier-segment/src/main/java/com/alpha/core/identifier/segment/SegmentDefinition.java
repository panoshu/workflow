package com.alpha.core.identifier.segment;

import com.alpha.core.identifier.api.IdAlgorithm;
import com.alpha.core.identifier.api.IdDescriptor;
import com.alpha.core.identifier.api.IdErrors;
import com.alpha.core.identifier.api.IdGenerationException;

import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Common immutable formatting and physical-sequence definition for all SEGMENT IDs.
 *
 */
public record SegmentDefinition(
        String namespace,
        String businessKey,
        String format,
        String sequenceKeyFormat,
        String datePattern,
        int sequenceLength) {

    private static final ConcurrentMap<String, DateTimeFormatter> DATE_FORMATTERS = new ConcurrentHashMap<>();

    public static DateTimeFormatter dateFormatter(String pattern) {
        return DATE_FORMATTERS.computeIfAbsent(pattern, DateTimeFormatter::ofPattern);
    }

    public SegmentDefinition {
        namespace = Objects.requireNonNullElse(namespace, "").trim();
        businessKey = Objects.requireNonNullElse(businessKey, "").trim();
        format = Objects.requireNonNullElse(format, "");
        sequenceKeyFormat = Objects.requireNonNullElse(sequenceKeyFormat, "");
        datePattern = Objects.requireNonNullElse(datePattern, "yyyyMMdd");

        if (namespace.isBlank() || businessKey.isBlank() || sequenceLength < 0) {
            throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR);
        }
        validateTemplate(format, true);
        validateTemplate(sequenceKeyFormat, false);
        if (format.contains("%d") || sequenceKeyFormat.contains("%d")) {
            if (datePattern.isBlank()) throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR);
            try {
                dateFormatter(datePattern);
            } catch (RuntimeException ex) {
                throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR, ex);
            }
        }
    }

    public static SegmentDefinition from(IdDescriptor descriptor) {
        if (descriptor.algorithm() != IdAlgorithm.SEGMENT) {
            throw new IdGenerationException(IdErrors.ID_CONFIG_ERROR);
        }
        return new SegmentDefinition(descriptor.namespace(), descriptor.businessKey(),
                descriptor.formatTemplate(), descriptor.sequenceKeyFormat(),
                descriptor.datePattern(), descriptor.sequenceLength());
    }

    private static void validateTemplate(String template, boolean allowSequence) {
        for (int i = 0; i < template.length(); i++) {
            if (template.charAt(i) != '%') continue;
            if (++i >= template.length()) throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR);
            char token = template.charAt(i);
            if (token != 'n' && token != 'p' && token != 'd' && !(allowSequence && token == 's')) {
                throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR);
            }
        }
        if (allowSequence && !template.isBlank() && !template.contains("%s")) {
            throw new IdGenerationException(IdErrors.ID_FORMAT_ERROR);
        }
    }
}
