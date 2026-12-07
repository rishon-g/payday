package com.payday.common;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addFormatters(FormatterRegistry registry) {
        // lets controllers take "2027-03" as a YearMonth path or query param
        registry.addConverter(String.class, YearMonth.class, new YearMonthConverter());
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        // vite dev server for the admin ui
        registry.addMapping("/api/**").allowedOrigins("http://localhost:5173").allowedMethods("*");
    }

    static class YearMonthConverter implements Converter<String, YearMonth> {
        @Override
        public YearMonth convert(String source) {
            try {
                return YearMonth.parse(source.trim());
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("period must look like 2027-03");
            }
        }
    }
}
