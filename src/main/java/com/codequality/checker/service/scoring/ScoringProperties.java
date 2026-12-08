package com.codequality.checker.service.scoring;

import com.codequality.checker.model.Severity;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Severity weights for the quality score, bound from {@code quality.score.weights.*} in application.properties.
 */
@Validated
@ConfigurationProperties("quality.score")
public record ScoringProperties(@Valid @DefaultValue Weights weights) {

    public record Weights(@DefaultValue("10") @PositiveOrZero @Max(100) int high,
                          @DefaultValue("4") @PositiveOrZero @Max(100) int medium,
                          @DefaultValue("1") @PositiveOrZero @Max(100) int low) {

        public int of(Severity severity) {
            return switch (severity) {
                case HIGH -> high;
                case MEDIUM -> medium;
                case LOW -> low;
            };
        }
    }

    public static ScoringProperties defaults() {
        return new ScoringProperties(new Weights(10, 4, 1));
    }
}
