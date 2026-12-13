package com.shoploc.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;
import com.shoploc.order.domain.exception.InsufficientStockException;
import com.shoploc.order.domain.exception.UnavailableArticlesException;
import org.junit.jupiter.api.Test;

class ValueObjectsTest {

    private static final UUID ID = UUID.randomUUID();

    @Test
    void customerStoreAndArticleNeedTheirValues() {
        assertThatThrownBy(() -> new Customer(null, "Client")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Customer(ID, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Store(null, "Bakery")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Store(ID, null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Article(null, "Bread", 1, true, true)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Article(ID, null, 1, true, true)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Article(ID, "Bread", -1, true, true)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void exceptionsKeepACopyOfTheArticleList() {
        List<UUID> ids = new java.util.ArrayList<>(List.of(ID));

        UnavailableArticlesException unavailable = new UnavailableArticlesException(ids);
        InsufficientStockException insufficient = new InsufficientStockException(ids);
        ids.clear();

        assertThat(unavailable.getArticleIds()).containsExactly(ID);
        assertThat(insufficient.getArticleIds()).containsExactly(ID);
    }
}
