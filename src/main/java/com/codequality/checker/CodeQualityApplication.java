package com.codequality.checker;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class CodeQualityApplication {
    public static void main(String[] args) {
        SpringApplication.run(CodeQualityApplication.class, args);
    }
}
