package com.uitmerch.backend.common.exception;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import static org.assertj.core.api.Assertions.assertThat;

class OptimisticLockHandlerTest {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test void entityVersionConflictIsA409NotA500() {
        var response = handler.handleOptimisticLock(new ObjectOptimisticLockingFailureException(Object.class, UUID.randomUUID()), null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody().success()).isFalse();
        assertThat(response.getBody().message()).contains("changed by someone else");
    }

    @Test void theGenericSpringLockingExceptionIsAlsoAConflict() {
        var response = handler.handleOptimisticLock(new OptimisticLockingFailureException("stale"), null);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }
}
