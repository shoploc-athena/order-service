package com.shoploc.order.client;

import java.util.UUID;

/** One product of an order to reserve: services have no stock and are never sent. */
public record StockLine(UUID articleId, int quantity) {
}
