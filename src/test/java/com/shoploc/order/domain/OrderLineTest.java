package com.shoploc.order.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrderLineTest {

    private static final UUID ARTICLE_ID = UUID.randomUUID();

    @Test
    void copiesNamePriceAndStockFlagFromTheArticle() {
        Article article = new Article(ARTICLE_ID, "Croissant", 120, true, true);

        OrderLine line = OrderLine.of(article, 3);

        assertThat(line.articleId()).isEqualTo(ARTICLE_ID);
        assertThat(line.label()).isEqualTo("Croissant");
        assertThat(line.unitPriceCents()).isEqualTo(120);
        assertThat(line.quantity()).isEqualTo(3);
        assertThat(line.stockManaged()).isTrue();
        assertThat(line.lineTotalCents()).isEqualTo(360);
    }

    @Test
    void aServiceIsNotStockManaged() {
        OrderLine line = OrderLine.of(new Article(ARTICLE_ID, "Gift wrapping", 0, false, true), 1);

        assertThat(line.stockManaged()).isFalse();
        assertThat(line.lineTotalCents()).isZero();
    }

    @Test
    void refusesInvalidValues() {
        assertThatThrownBy(() -> new OrderLine(ARTICLE_ID, "Bread", -1, 1, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OrderLine(ARTICLE_ID, "Bread", 100, 0, true))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OrderLine(null, "Bread", 100, 1, true))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new OrderLine(ARTICLE_ID, null, 100, 1, true))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void refusesATotalThatOverflows() {
        OrderLine line = new OrderLine(ARTICLE_ID, "Gold", Long.MAX_VALUE, 2, true);

        assertThatThrownBy(line::lineTotalCents).isInstanceOf(ArithmeticException.class);
    }
}
