package com.docintel.document.api;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Configuración web de la API. Declara el bean {@value DispatcherServlet#LOCALE_RESOLVER_BEAN_NAME} con el
 * {@link ApiLocaleResolver}, que sustituye al de la autoconfiguración de Spring MVC (declarado con
 * {@code @ConditionalOnMissingBean}), y registra el {@link ReviewRequestConverter}, que lee los cuerpos de la revisión.
 * Implementa {@link WebMvcConfigurer} para que {@code @WebMvcTest} también la
 * cargue.
 */
@Configuration(proxyBeanMethods = false)
public class ApiWebConfiguration implements WebMvcConfigurer {

    @Bean(name = DispatcherServlet.LOCALE_RESOLVER_BEAN_NAME)
    ApiLocaleResolver localeResolver() {
        return new ApiLocaleResolver();
    }

    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
        builder.addCustomConverter(new ReviewRequestConverter());
    }
}
