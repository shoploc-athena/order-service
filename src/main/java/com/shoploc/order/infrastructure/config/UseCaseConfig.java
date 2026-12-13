package com.shoploc.order.infrastructure.config;

import java.time.Clock;
import java.time.Duration;
import com.shoploc.order.application.port.in.CartUseCase;
import com.shoploc.order.application.port.in.CreateOrderUseCase;
import com.shoploc.order.application.port.out.CartPort;
import com.shoploc.order.application.port.out.CatalogPort;
import com.shoploc.order.application.port.out.OrderRepository;
import com.shoploc.order.application.port.out.StockReservationPort;
import com.shoploc.order.application.port.out.TransactionPort;
import com.shoploc.order.application.service.CartService;
import com.shoploc.order.application.service.CreateOrderService;
import com.shoploc.order.application.service.OrderSettings;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Plugs the adapters into the use cases. The application layer has no Spring annotation,
 * so this is the only place where Spring knows about it.
 */
@Configuration
@EnableConfigurationProperties(ShoplocProperties.class)
public class UseCaseConfig {

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public CreateOrderUseCase createOrderUseCase(CartPort carts, CatalogPort catalog,
                                                 StockReservationPort stockReservation, OrderRepository orders,
                                                 TransactionPort transaction, Clock clock,
                                                 ShoplocProperties properties) {
        OrderSettings settings = new OrderSettings(
                Duration.ofMinutes(properties.orders().minLeadMinutes()),
                properties.payments().onlineEnabled());
        return new CreateOrderService(carts, catalog, stockReservation, orders, transaction, clock, settings);
    }

    @Bean
    public CartUseCase cartUseCase(CartPort carts, CatalogPort catalog) {
        return new CartService(carts, catalog);
    }
}
