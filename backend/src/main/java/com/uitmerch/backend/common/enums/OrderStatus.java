package com.uitmerch.backend.common.enums;

/**
 * Campus-pickup order lifecycle. Terminal states: COMPLETED, CANCELLED.
 * PENDING → CONFIRMED → READY → COMPLETED
 *                              ↘ CANCELLED (customer: PENDING only; organizer: PENDING or CONFIRMED)
 */
public enum OrderStatus {
    PENDING,    // placed, awaiting organizer confirmation
    CONFIRMED,  // organizer confirmed
    READY,      // pickup schedule created — customer can come collect
    COMPLETED,  // organizer checked in the order code
    CANCELLED;  // terminal — stock restored

    /** True once an order can no longer change: nothing else may be waiting on it. */
    public boolean isTerminal() {
        return this == COMPLETED || this == CANCELLED;
    }
}
