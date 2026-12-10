package com.shoploc.order.domain.exception;

import java.util.List;
import java.util.UUID;

/** Some articles of the cart are not published any more. All of them are listed so the client can fix the cart. */
public class UnavailableArticlesException extends RuntimeException {

    private final List<UUID> articleIds;

    public UnavailableArticlesException(List<UUID> articleIds) {
        super("Some articles are not available: " + articleIds);
        this.articleIds = List.copyOf(articleIds);
    }

    public List<UUID> getArticleIds() {
        return articleIds;
    }
}
