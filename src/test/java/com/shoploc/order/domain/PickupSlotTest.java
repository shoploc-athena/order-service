package com.shoploc.order.domain;

import static com.shoploc.order.domain.DomainFixtures.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shoploc.order.domain.exception.InvalidPickupSlotException;
import org.junit.jupiter.api.Test;

class PickupSlotTest {

    @Test
    void acceptsASlotThatStartsBeforeItEnds() {
        PickupSlot slot = new PickupSlot(NOW, NOW.plusSeconds(60));

        assertThat(slot.start()).isEqualTo(NOW);
        assertThat(slot.end()).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void refusesASlotThatEndsBeforeItStarts() {
        assertThatThrownBy(() -> new PickupSlot(NOW.plusSeconds(60), NOW))
                .isInstanceOf(InvalidPickupSlotException.class)
                .hasMessageContaining("start before it ends");
    }

    @Test
    void refusesAnEmptySlot() {
        assertThatThrownBy(() -> new PickupSlot(NOW, NOW)).isInstanceOf(InvalidPickupSlotException.class);
    }

    @Test
    void refusesMissingBounds() {
        assertThatThrownBy(() -> new PickupSlot(null, NOW)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PickupSlot(NOW, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void tellsWhetherItStartsNotBeforeAnInstant() {
        PickupSlot slot = new PickupSlot(NOW, NOW.plusSeconds(60));

        assertThat(slot.startsNotBefore(NOW)).isTrue();
        assertThat(slot.startsNotBefore(NOW.minusSeconds(1))).isTrue();
        assertThat(slot.startsNotBefore(NOW.plusSeconds(1))).isFalse();
    }
}
