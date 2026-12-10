package com.shoploc.order.domain;

import java.time.Instant;
import java.util.Objects;
import com.shoploc.order.domain.exception.InvalidPickupSlotException;

/** The time window in which the customer collects the order. The start is always before the end. */
public record PickupSlot(Instant start, Instant end) {

    public PickupSlot {
        Objects.requireNonNull(start, "slot start is required");
        Objects.requireNonNull(end, "slot end is required");
        if (!start.isBefore(end)) {
            throw new InvalidPickupSlotException("The pickup slot must start before it ends");
        }
    }

    /** True when the slot starts at or after the given instant. */
    public boolean startsNotBefore(Instant earliestStart) {
        return !start.isBefore(earliestStart);
    }
}
