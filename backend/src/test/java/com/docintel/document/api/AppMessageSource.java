package com.docintel.document.api;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Properties;
import java.util.function.Consumer;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.MessageSourceAutoConfiguration;
import org.springframework.boot.test.context.assertj.AssertableApplicationContext;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/**
 * El {@code MessageSource} de la aplicación sin arrancarla: un {@link ApplicationContextRunner} con
 * {@link MessageSourceAutoConfiguration} y las propiedades de {@code application.properties}, y lectura de las tablas
 * de mensajes como UTF-8.
 */
final class AppMessageSource {

    private AppMessageSource() {}

    /** Propiedades de {@code src/main/resources/application.properties}. */
    static Properties applicationProperties() {
        return load("application.properties");
    }

    /** Una tabla de mensajes ({@code messages.properties} o {@code messages_en.properties}) leída como UTF-8. */
    static Properties load(String resource) {
        Properties properties = new Properties();
        try (InputStream in = AppMessageSource.class.getClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalArgumentException("no existe el recurso " + resource);
            }
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return properties;
    }

    /** Runner con la autoconfiguración del {@code MessageSource} y las propiedades de la aplicación. */
    static ApplicationContextRunner runner() {
        Properties properties = applicationProperties();
        String[] pairs = properties.stringPropertyNames().stream()
                .map(name -> name + "=" + properties.getProperty(name))
                .toArray(String[]::new);
        return new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(MessageSourceAutoConfiguration.class))
                .withPropertyValues(pairs);
    }

    /** Ejecuta {@code check} con el idioma por defecto de la JVM en inglés y lo restaura al terminar. */
    static void withEnglishJvm(Runnable check) {
        Locale previous = Locale.getDefault();
        Locale.setDefault(Locale.ENGLISH);
        try {
            check.run();
        } finally {
            Locale.setDefault(previous);
        }
    }

    /** Ejecuta {@code check} con el contexto del runner. */
    static void run(Consumer<AssertableApplicationContext> check) {
        runner().run(check::accept);
    }
}
