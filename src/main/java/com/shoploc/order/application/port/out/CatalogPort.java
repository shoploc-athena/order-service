package com.shoploc.order.application.port.out;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.domain.Article;
import com.shoploc.order.domain.Store;

/**
 * Output port: reads stores and published articles from the store-service.
 * Implementations throw {@link StoreServiceUnavailableException} when the store-service cannot answer.
 */
public interface CatalogPort {

    /** The store if it exists and is active, otherwise empty. */
    Optional<Store> findActiveStore(UUID storeId);

    /** The published articles of the store, with their current price. */
    List<Article> findPublishedArticles(UUID storeId);
}
