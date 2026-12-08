package com.uitmerch.backend.background;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.*;

public interface BackgroundJobRepository extends JpaRepository<BackgroundJob, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM BackgroundJob j WHERE j.state IN ('PENDING', 'PROCESSING') AND j.nextAttemptAt <= :now "
        + "AND (:allowEmbeddings = true OR j.kind <> 'EMBEDDING') ORDER BY j.createdAt, j.id")
    List<BackgroundJob> findDue(@Param("now") Instant now, @Param("allowEmbeddings") boolean allowEmbeddings, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM BackgroundJob j WHERE j.id = :id")
    Optional<BackgroundJob> findLockedById(@Param("id") UUID id);

    boolean existsByDedupeKey(String dedupeKey);

    @Modifying
    @Query("DELETE FROM BackgroundJob j WHERE j.state = 'DONE' AND j.createdAt < :cutoff")
    void deleteDoneBefore(@Param("cutoff") java.time.LocalDateTime cutoff);

    @Modifying
    @Query("DELETE FROM BackgroundJob j WHERE j.state = 'DEAD' AND j.createdAt < :cutoff")
    void deleteDeadBefore(@Param("cutoff") java.time.LocalDateTime cutoff);
}
