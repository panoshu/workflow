package com.alpha.core.web.starter.autoconfigure;

import com.alpha.core.web.starter.GlobalExceptionHandler;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.context.annotation.Import;

/**
 * WebAutoConfiguration
 *
 * @author <a href="mailto: admin@panoshu.top">panoshu</a>
 * @since 2026/11/24 16:33
 */

@AutoConfiguration
@Import({
    TracingAutoConfiguration.class,
    GlobalExceptionHandler.class
})
public class WebAutoConfiguration {
}
