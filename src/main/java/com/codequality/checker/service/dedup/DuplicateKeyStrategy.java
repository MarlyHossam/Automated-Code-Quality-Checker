package com.codequality.checker.service.dedup;

import com.codequality.checker.model.Defect;

/**
 * Decides which findings describe the same underlying issue: two findings are duplicates when their keys are
 * equal. Register a different {@code @Primary} bean to change the rule without touching the deduplicator.
 */
@FunctionalInterface
public interface DuplicateKeyStrategy {
    Object keyFor(Defect defect);
}
