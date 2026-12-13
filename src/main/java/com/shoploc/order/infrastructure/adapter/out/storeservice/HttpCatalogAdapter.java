package com.shoploc.order.infrastructure.adapter.out.storeservice;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.shoploc.order.application.port.out.CatalogPort;
import com.shoploc.order.application.port.out.StoreServiceUnavailableException;
import com.shoploc.order.domain.Article;
import com.shoploc.order.domain.Store;
import com.shoploc.order.infrastructure.adapter.out.storeservice.StoreServiceJson.ProductBody;
import com.shoploc.order.infrastructure.adapter.out.storeservice.StoreServiceJson.ProductPage;
import com.shoploc.order.infrastructure.adapter.out.storeservice.StoreServiceJson.StoreBody;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/** Outbound adapter: reads stores and published articles through the public API of store-service. */
@Component
public class HttpCatalogAdapter implements CatalogPort {

    /** Biggest page allowed by store-service. */
    static final int PAGE_SIZE = 100;
    private static final String PRODUCT = "PRODUCT";

    private final RestClient storeService;

    public HttpCatalogAdapter(RestClient storeServiceRestClient) {
        this.storeService = storeServiceRestClient;
    }

    @Override
    public Optional<Store> findActiveStore(UUID storeId) {
        try {
            StoreBody store = storeService.get().uri("/api/stores/{id}", storeId).retrieve().body(StoreBody.class);
            if (store == null) {
                throw new StoreServiceUnavailableException("Empty store answer for " + storeId, null);
            }
            return Optional.of(new Store(store.id(), store.name()));
        } catch (HttpClientErrorException.NotFound e) {
            return Optional.empty();
        } catch (RestClientException e) {
            throw new StoreServiceUnavailableException("Cannot read store " + storeId, e);
        }
    }

    /** Reads all pages: it stops at the first page that is not full. */
    @Override
    public List<Article> findPublishedArticles(UUID storeId) {
        List<Article> articles = new ArrayList<>();
        int page = 0;
        List<ProductBody> content;
        do {
            content = readPage(storeId, page);
            content.forEach(product -> articles.add(toArticle(product)));
            page++;
        } while (content.size() == PAGE_SIZE);
        return articles;
    }

    private List<ProductBody> readPage(UUID storeId, int page) {
        try {
            ProductPage body = storeService.get()
                    .uri("/api/products?storeId={storeId}&page={page}&size={size}", storeId, page, PAGE_SIZE)
                    .retrieve()
                    .body(ProductPage.class);
            return body == null || body.content() == null ? List.of() : body.content();
        } catch (RestClientException e) {
            throw new StoreServiceUnavailableException("Cannot read the articles of store " + storeId, e);
        }
    }

    /** A missing inStock is read as out of stock: the cart never offers an article it cannot confirm. */
    private static Article toArticle(ProductBody product) {
        long price = product.priceCents() == null ? 0 : product.priceCents();
        return new Article(product.id(), product.name(), price, PRODUCT.equals(product.type()),
                Boolean.TRUE.equals(product.inStock()));
    }
}
