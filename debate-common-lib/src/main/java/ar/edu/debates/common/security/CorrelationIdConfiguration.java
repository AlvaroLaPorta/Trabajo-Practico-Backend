package ar.edu.debates.common.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;
import org.springframework.http.client.ClientHttpRequestInterceptor;

@Configuration
public class CorrelationIdConfiguration {
    @Bean
    FilterRegistrationBean<CorrelationIdFilter> correlationIdFilterRegistration() {
        var registration = new FilterRegistrationBean<>(new CorrelationIdFilter());
        registration.setName("correlationIdFilter");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    ClientHttpRequestInterceptor correlationIdClientHttpRequestInterceptor() {
        return (request, body, execution) -> {
            String correlationId = org.slf4j.MDC.get(CorrelationId.MDC_KEY);
            if (correlationId != null) {
                request.getHeaders().set(CorrelationId.HEADER_NAME, correlationId);
            }
            return execution.execute(request, body);
        };
    }
}
