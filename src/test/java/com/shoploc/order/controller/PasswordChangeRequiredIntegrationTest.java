package com.shoploc.order.controller;

import static com.shoploc.order.support.TestTokens.bearer;
import static com.shoploc.order.support.TestTokens.restrictedBearer;
import static com.shoploc.order.support.TestTokens.token;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import com.shoploc.order.client.StoreServiceClient;
import com.shoploc.order.testcontainers.TestcontainersConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Restricted token of the first login (claim pwd_change_required: true, issued by user-service, GLOP-164):
 * every protected route of order-service answers 403 PASSWORD_CHANGE_REQUIRED, in the same
 * application/problem+json format as user-service. The same token without the claim works as before,
 * and the public routes stay open without a token. Lille instance; the Paris case is in ParisInstanceIntegrationTest.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class PasswordChangeRequiredIntegrationTest {

    private static final String LILLE = "lille";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @MockitoBean
    private StoreServiceClient storeService;

    private UUID customerId;

    @BeforeEach
    void setUp() {
        jdbc.execute("TRUNCATE TABLE order_status_history, order_line, customer_order, order_checkout, cart_item, cart CASCADE");
        customerId = UUID.randomUUID();
    }

    private static void expectPasswordChangeRequired(ResultActions result) throws Exception {
        result.andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
    }

    @Test
    void aRestrictedTokenCannotReadTheCart() throws Exception {
        expectPasswordChangeRequired(mvc.perform(get("/api/cart")
                .header("Authorization", restrictedBearer(customerId, LILLE, "CUSTOMER"))));
    }

    @Test
    void aRestrictedTokenCannotAddToTheCartNorCreateAnOrder() throws Exception {
        expectPasswordChangeRequired(mvc.perform(post("/api/cart/items").contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"storeId":"%s","articleId":"%s","quantity":1}""".formatted(UUID.randomUUID(), UUID.randomUUID()))
                .header("Authorization", restrictedBearer(customerId, LILLE, "CUSTOMER"))));
        expectPasswordChangeRequired(mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON)
                .content("{}")
                .header("Authorization", restrictedBearer(customerId, LILLE, "CUSTOMER"))));

        // Refused before reaching the controllers: nothing written, store-service never called
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cart_item", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM customer_order", Integer.class)).isZero();
        verifyNoInteractions(storeService);
    }

    @Test
    void theRestrictedTokenOfAnAssociationGetsPasswordChangeRequiredNotAPlainForbidden() throws Exception {
        // The account of the first login is an ASSOCIATION: the claim is checked before the role rules
        expectPasswordChangeRequired(mvc.perform(get("/api/cart")
                .header("Authorization", restrictedBearer(UUID.randomUUID(), LILLE, "ASSOCIATION"))));
    }

    @Test
    void theSameTokenWithoutTheClaimKeepsTheCurrentBehaviour() throws Exception {
        mvc.perform(get("/api/cart").header("Authorization", bearer(customerId, LILLE, "CUSTOMER")))
                .andExpect(status().isOk());
        // Once the password is changed, user-service may also send the claim set to false
        mvc.perform(get("/api/cart")
                        .header("Authorization", "Bearer " + token(customerId, LILLE, "CUSTOMER", null, false)))
                .andExpect(status().isOk());
        // An ASSOCIATION without the claim still gets the usual 403 FORBIDDEN on a CUSTOMER route
        mvc.perform(get("/api/cart").header("Authorization", bearer(UUID.randomUUID(), LILLE, "ASSOCIATION")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void publicRoutesStayOpenWithoutAToken() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
    }

    @Test
    void withoutATokenAProtectedRouteStillAnswers401() throws Exception {
        mvc.perform(get("/api/cart"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }
}
