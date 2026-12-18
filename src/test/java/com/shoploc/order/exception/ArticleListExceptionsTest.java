package com.shoploc.order.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ArticleListExceptionsTest {

    @Test
    void exceptionsKeepACopyOfTheArticleList() {
        UUID articleId = UUID.randomUUID();
        List<UUID> ids = new ArrayList<>(List.of(articleId));

        UnavailableArticlesException unavailable = new UnavailableArticlesException(ids);
        InsufficientStockException insufficient = new InsufficientStockException(ids);
        ids.clear();

        assertThat(unavailable.getArticleIds()).containsExactly(articleId);
        assertThat(insufficient.getArticleIds()).containsExactly(articleId);
    }
}
