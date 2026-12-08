package com.codequality.checker.persistence;

import com.codequality.checker.dto.AnalysisSummary;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface AnalysisRecordRepository extends JpaRepository<AnalysisRecord, UUID> {

    /** Newest first, reading only the summary columns. */
    @Query("""
            select new com.codequality.checker.dto.AnalysisSummary(r.id, r.fileName, r.analyzedAt, r.status,
                   r.score, r.totalDefects, r.highCount, r.mediumCount, r.lowCount)
            from AnalysisRecord r order by r.analyzedAt desc, r.id""")
    List<AnalysisSummary> findSummaries(Pageable page);

    @Query("""
            select new com.codequality.checker.dto.AnalysisSummary(r.id, r.fileName, r.analyzedAt, r.status,
                   r.score, r.totalDefects, r.highCount, r.mediumCount, r.lowCount)
            from AnalysisRecord r where r.id = :id""")
    Optional<AnalysisSummary> findSummary(UUID id);

    /** Identifiers ordered newest first; a page starting after the limit gives the records to delete. */
    @Query("select r.id from AnalysisRecord r order by r.analyzedAt desc, r.id")
    List<UUID> findIdsNewestFirst(Pageable page);
}
