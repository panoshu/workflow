package com.alpha.core.observability.starter.autoconfigure;

import com.alpha.core.observability.api.BusinessIdValidator;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.util.List;

@ConfigurationProperties(prefix = "alpha.observability.business-id")
public record ObservabilityProperties(
    @DefaultValue("true") boolean enabled,
    @DefaultValue(BusinessIdValidator.HEADER_NAME) String headerName,
    @DefaultValue("true") boolean writeResponseHeader,
    @DefaultValue("/**") List<String> includePatterns,
    @DefaultValue({"/actuator/**", "/error"}) List<String> excludePatterns) {
}
