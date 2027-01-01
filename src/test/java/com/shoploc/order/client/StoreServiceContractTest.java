package com.shoploc.order.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import com.shoploc.order.config.ShoplocProperties;
import com.shoploc.order.exception.InsufficientStockException;
import com.shoploc.order.exception.StoreServiceUnavailableException;
import com.shoploc.order.exception.UnavailableArticlesException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/** Replays responses exported from store-service's real MVC/security stack, not hand-written stubs. */
class StoreServiceContractTest {

    private static final JsonMapper JSON = new JsonMapper();
    private static final String BASE = "http://store-service";
    private static final String KEY = "test-internal-key-test-internal-key-test";
    private static final UUID STORE = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID ARTICLE = UUID.fromString("20000000-0000-0000-0000-000000000001");
    private static final UUID ORDER = UUID.fromString("30000000-0000-0000-0000-000000000001");

    private static JsonNode baseline() throws IOException {
        try (var input = StoreServiceContractTest.class.getResourceAsStream("/contracts/store-service.json")) {
            assertThat(input).as("checked-in provider contract").isNotNull();
            return JSON.readTree(input);
        }
    }

    private static JsonNode provider() throws IOException {
        String path = System.getProperty("storeServiceContract");
        return path == null ? baseline() : JSON.readTree(Files.readString(Path.of(path)));
    }

    @TestFactory
    Stream<DynamicTest> consumeProviderResponses() throws IOException {
        return provider().get("exchanges").valueStream().map(exchange ->
                DynamicTest.dynamicTest(exchange.get("name").asString(), () -> consumeProviderResponse(exchange)));
    }

    private void consumeProviderResponse(JsonNode exchange) {
        RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        var properties = new ShoplocProperties("lille", new ShoplocProperties.Jwt(KEY),
                new ShoplocProperties.Orders(30),
                new ShoplocProperties.StoreService(BASE, Duration.ofSeconds(2), KEY));
        var client = new StoreServiceClient(builder.build(), properties);
        String path = exchange.get("path").asString();
        var expectation = server.expect(requestTo(BASE + path))
                .andExpect(method(HttpMethod.valueOf(exchange.get("method").asString())))
                .andExpect(headerDoesNotExist("Authorization"));
        if (path.startsWith("/internal/")) {
            expectation.andExpect(header("X-Internal-Api-Key", KEY));
        } else {
            expectation.andExpect(headerDoesNotExist("X-Internal-Api-Key"));
        }
        if (!exchange.get("requestBody").isNull()) {
            expectation.andExpect(content().contentType(MediaType.APPLICATION_JSON));
            expectation.andExpect(content().json(exchange.get("requestBody").asString(), true));
        } else if (exchange.get("method").asString().equals("POST")) {
            expectation.andExpect(content().string(""));
        }
        expectation.andRespond(withStatus(HttpStatusCode.valueOf(exchange.get("status").asInt()))
                .contentType(MediaType.parseMediaType(exchange.get("contentType").asString()))
                .body(exchange.get("responseBody").toString()));

        switch (exchange.get("name").asString()) {
            case "store" -> assertThat(client.findActiveStore(STORE)).contains(new CatalogStore(STORE, "Bakery"));
            case "store-not-found" -> assertThat(client.findActiveStore(STORE)).isEmpty();
            case "catalogue" -> assertThat(client.findPublishedArticles(STORE))
                    .containsExactly(new CatalogArticle(ARTICLE, "Bread", 250L, true, true));
            case "reserve-created", "reserve-replayed" ->
                    assertThatCode(() -> client.reserveStock(ORDER, lines())).doesNotThrowAnyException();
            case "insufficient-stock" -> assertThatThrownBy(() -> client.reserveStock(ORDER, lines()))
                    .isInstanceOfSatisfying(InsufficientStockException.class,
                            error -> assertThat(error.getArticleIds()).containsExactly(ARTICLE));
            case "article-not-found" -> assertThatThrownBy(() -> client.reserveStock(ORDER, lines()))
                    .isInstanceOfSatisfying(UnavailableArticlesException.class,
                            error -> assertThat(error.getArticleIds()).containsExactly(ARTICLE));
            case "invalid-request" -> assertThatThrownBy(() -> client.reserveStock(ORDER,
                            List.of(new StockLine(ARTICLE, 0))))
                    .isInstanceOf(StoreServiceUnavailableException.class);
            case "release", "release-not-found" ->
                    assertThatCode(() -> client.releaseStock(ORDER)).doesNotThrowAnyException();
            case "release-conflict" -> assertThatThrownBy(() -> client.releaseStock(ORDER))
                    .isInstanceOf(StoreServiceUnavailableException.class);
            default -> throw new AssertionError("Unknown provider exchange: " + exchange.get("name"));
        }
        server.verify();
    }

    private static List<StockLine> lines() {
        return List.of(new StockLine(ARTICLE, 2));
    }

    @Test
    void providerOpenApiRemainsCompatibleWithConsumedContract() throws IOException {
        assertCompatible(baseline().get("openapi"), provider().get("openapi"));
        assertThat(provider().get("exchanges").valueStream().map(value -> value.get("name").asString()).toList())
                .containsAll(baseline().get("exchanges").valueStream().map(value -> value.get("name").asString()).toList());
    }

    @Test
    void removingAPriceFieldFailsTheControl() throws IOException {
        JsonNode expected = baseline().get("openapi");
        JsonNode changed = expected.deepCopy();
        ((ObjectNode) changed.at("/components/schemas/CatalogArticle/properties")).remove("priceCents");
        assertThatThrownBy(() -> assertCompatible(expected, changed)).isInstanceOf(AssertionError.class);
    }

    @Test
    void addingAnUnusedResponseFieldIsCompatible() throws IOException {
        JsonNode expected = baseline().get("openapi");
        JsonNode changed = expected.deepCopy();
        ((ObjectNode) changed.at("/components/schemas/CatalogArticle/properties"))
                .putObject("unused").put("type", "string");
        ((ObjectNode) changed.at("/paths/~1api~1products/get")).withArray("parameters")
                .addObject().put("name", "optional").put("in", "query").put("required", false)
                .putObject("schema").put("type", "string");
        assertThatCode(() -> assertCompatible(expected, changed)).doesNotThrowAnyException();
    }

    @Test
    void changingTheQuantityTypeOrAddingARequiredRequestFieldFailsTheControl() throws IOException {
        JsonNode expected = baseline().get("openapi");
        JsonNode quantityChange = expected.deepCopy();
        ((ObjectNode) quantityChange.at("/components/schemas/ReservationLine/properties/quantity")).put("type", "string");
        assertThatThrownBy(() -> assertCompatible(expected, quantityChange)).isInstanceOf(AssertionError.class);

        JsonNode changed = expected.deepCopy();
        ((ObjectNode) changed.at("/components/schemas/ReserveRequest")).putArray("required")
                .add("orderId").add("lines").add("newMandatoryField");
        assertThatThrownBy(() -> assertCompatible(expected, changed)).isInstanceOf(AssertionError.class);
    }

    @Test
    void removingAConsumedMethodOrAddingGlobalJwtAuthenticationFailsTheControl() throws IOException {
        JsonNode expected = baseline().get("openapi");
        JsonNode methodChange = expected.deepCopy();
        ((ObjectNode) methodChange.at("/paths/~1internal~1stock-reservations")).remove("post");
        assertThatThrownBy(() -> assertCompatible(expected, methodChange)).isInstanceOf(AssertionError.class);

        JsonNode securityChange = expected.deepCopy();
        ((ObjectNode) securityChange).putArray("security").addObject().putArray("bearerAuth");
        assertThatThrownBy(() -> assertCompatible(expected, securityChange)).isInstanceOf(AssertionError.class);
    }

    private static void assertCompatible(JsonNode expected, JsonNode actual) {
        for (String path : List.of("/api/products", "/api/stores/{id}",
                "/internal/stock-reservations", "/internal/stock-reservations/{orderId}/release")) {
            String method = path.startsWith("/internal") ? "post" : "get";
            String pointer = "/paths/" + path.replace("~", "~0").replace("/", "~1") + "/" + method;
            JsonNode oldOperation = expected.at(pointer);
            JsonNode newOperation = actual.at(pointer);
            assertThat(newOperation.isMissingNode()).as("%s %s", method, path).isFalse();
            assertThat(newOperation.get("responses").propertyNames()).as("responses for %s", path)
                    .containsAll(oldOperation.get("responses").propertyNames());
            assertThat(security(actual, newOperation)).as("authentication for %s", path)
                    .isEqualTo(security(expected, oldOperation));
            assertThat(newOperation.at("/requestBody/required").asBoolean())
                    .as("new required body for %s", path)
                    .isEqualTo(oldOperation.at("/requestBody/required").asBoolean());
            if (oldOperation.has("parameters") || newOperation.has("parameters")) {
                for (JsonNode parameter : oldOperation.path("parameters")) {
                    JsonNode current = newOperation.path("parameters").valueStream()
                            .filter(value -> value.path("name").equals(parameter.path("name"))
                                    && value.path("in").equals(parameter.path("in")))
                            .findFirst().orElseThrow(() -> new AssertionError("Missing parameter: " + parameter));
                    assertThat(current.get("required")).isEqualTo(parameter.get("required"));
                    compareSchema(expected, actual, parameter.get("schema"), current.path("schema"), null, true);
                }
                for (JsonNode parameter : newOperation.path("parameters")) {
                    if (parameter.path("required").asBoolean()) {
                        assertThat(oldOperation.path("parameters").valueStream()
                                .anyMatch(value -> value.path("name").equals(parameter.path("name"))
                                        && value.path("in").equals(parameter.path("in"))))
                                .as("new required parameter %s", parameter.path("name")).isTrue();
                    }
                }
            }
            if (path.equals("/internal/stock-reservations")) {
                assertThat(newOperation.at("/requestBody/required")).isEqualTo(oldOperation.at("/requestBody/required"));
                compareSchema(expected, actual,
                        oldOperation.at("/requestBody/content/application~1json/schema"),
                        newOperation.at("/requestBody/content/application~1json/schema"), null, true);
            }
            if (method.equals("get")) {
                compareSchema(expected, actual,
                        responseSchema(oldOperation), responseSchema(newOperation),
                        path.equals("/api/products") ? Set.of("content") : Set.of("id", "name"), false);
            }
        }
        for (String attribute : List.of("type", "in", "name")) {
            assertThat(actual.at("/components/securitySchemes/internalApiKey/" + attribute))
                    .isEqualTo(expected.at("/components/securitySchemes/internalApiKey/" + attribute));
        }
    }

    private static JsonNode responseSchema(JsonNode operation) {
        JsonNode json = operation.at("/responses/200/content/application~1json/schema");
        return json.isMissingNode() ? operation.at("/responses/200/content/*~1*/schema") : json;
    }

    private static JsonNode security(JsonNode document, JsonNode operation) {
        return operation.has("security") ? operation.get("security") : document.get("security");
    }

    private static void compareSchema(JsonNode oldDoc, JsonNode newDoc, JsonNode oldSchema, JsonNode newSchema,
                                      Set<String> consumed, boolean request) {
        oldSchema = resolve(oldDoc, oldSchema);
        newSchema = resolve(newDoc, newSchema);
        assertThat(newSchema.isMissingNode()).as("schema exists").isFalse();
        for (String attribute : List.of("type", "format")) {
            assertThat(newSchema.get(attribute)).as("schema %s", attribute).isEqualTo(oldSchema.get(attribute));
        }
        if (oldSchema.has("enum")) {
            assertThat(newSchema.get("enum")).as("consumed enum").isEqualTo(oldSchema.get("enum"));
        }
        if (request) {
            if (newSchema.has("required")) {
                assertThat(oldSchema.path("required").valueStream().map(JsonNode::asString).toList())
                        .as("new required request fields")
                        .containsAll(newSchema.get("required").valueStream().map(JsonNode::asString).toList());
            }
            for (String constraint : List.of("minimum", "exclusiveMinimum", "maximum", "minItems", "maxItems")) {
                assertThat(newSchema.get(constraint)).as("request constraint %s", constraint)
                        .isEqualTo(oldSchema.get(constraint));
            }
        }
        if (oldSchema.has("items")) {
            compareSchema(oldDoc, newDoc, oldSchema.get("items"), newSchema.path("items"),
                    request ? null : Set.of("id", "name", "priceCents", "type", "inStock"), request);
        }
        if (oldSchema.has("properties")) {
            Iterable<String> fields = consumed == null ? oldSchema.get("properties").propertyNames() : consumed;
            for (String field : fields) {
                assertThat(newSchema.path("properties").has(field)).as("consumed field %s", field).isTrue();
                compareSchema(oldDoc, newDoc, oldSchema.at("/properties/" + field),
                        newSchema.at("/properties/" + field), null, request);
            }
        }
    }

    private static JsonNode resolve(JsonNode doc, JsonNode schema) {
        return schema.has("$ref") ? doc.at(schema.get("$ref").asString().substring(1)) : schema;
    }
}
