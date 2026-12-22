package com.subhamviky.settlement;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.validation.Validator;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.DefaultParameterNameDiscoverer;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ValueConstants;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * The published API contract (api/openapi.json, api/examples.json), which the showcase's API
 * request builder reads. The document is written by hand (the service adds no OpenAPI library),
 * so this test holds it to the code: the operations are the handler mappings Spring registers
 * for this service's controllers; each operation's headers, path and query parameters are the
 * handler's; each body schema is the DTO record's components and Bean Validation constraints.
 * Each example's parameters are the operation's, and its body binds to the DTO and passes the
 * service's validator. No handler runs.
 */
@SpringBootTest
class ApiContractTests {

    private static final Path API = Path.of("api");
    private static final DefaultParameterNameDiscoverer NAMES = new DefaultParameterNameDiscoverer();

    @Autowired @Qualifier("requestMappingHandlerMapping") private RequestMappingHandlerMapping mappings;
    @Autowired private ObjectMapper json;
    @Autowired private Validator validator;

    private JsonNode read(String file) throws Exception {
        return json.readTree(Files.readString(API.resolve(file)));
    }

    /** "post /api/v1/settlements" -> its handler, for this service's own controllers. */
    private Map<String, HandlerMethod> operations() {
        Map<String, HandlerMethod> out = new TreeMap<>();
        for (Map.Entry<RequestMappingInfo, HandlerMethod> e : mappings.getHandlerMethods().entrySet()) {
            if (!e.getValue().getBeanType().getPackageName().startsWith("com.subhamviky.settlement")) {
                continue;
            }
            for (var method : e.getKey().getMethodsCondition().getMethods()) {
                for (String path : e.getKey().getPathPatternsCondition().getPatternValues()) {
                    out.put(method.name().toLowerCase(Locale.ROOT) + " " + path, e.getValue());
                }
            }
        }
        return out;
    }

    /** in:name (headers lower-cased) -> required, and the body type, from the handler's parameters. */
    private record Signature(Map<String, Boolean> params, Class<?> body) { }

    private Signature signature(HandlerMethod handler) {
        Map<String, Boolean> params = new TreeMap<>();
        Class<?> body = null;
        for (MethodParameter p : handler.getMethodParameters()) {
            p.initParameterNameDiscovery(NAMES);
            RequestHeader header = p.getParameterAnnotation(RequestHeader.class);
            PathVariable path = p.getParameterAnnotation(PathVariable.class);
            RequestParam query = p.getParameterAnnotation(RequestParam.class);
            if (header != null) {
                params.put("header:" + header.value().toLowerCase(Locale.ROOT), header.required());
            } else if (path != null) {
                params.put("path:" + (path.value().isEmpty() ? p.getParameterName() : path.value()), true);
            } else if (query != null) {
                String name = query.value().isEmpty() ? p.getParameterName() : query.value();
                params.put("query:" + name, query.required() && ValueConstants.DEFAULT_NONE.equals(query.defaultValue()));
            } else if (p.hasParameterAnnotation(RequestBody.class)) {
                body = p.getParameterType();
            }
        }
        return new Signature(params, body);
    }

    private Map<String, Boolean> documented(JsonNode op) {
        Map<String, Boolean> params = new TreeMap<>();
        for (JsonNode p : op.path("parameters")) {
            String name = p.get("name").asText();
            params.put(p.get("in").asText() + ":" + (p.get("in").asText().equals("header")
                    ? name.toLowerCase(Locale.ROOT) : name), p.path("required").asBoolean(false));
        }
        return params;
    }

    private JsonNode schemaOf(JsonNode doc, JsonNode op) {
        String ref = op.path("requestBody").path("content").path("application/json").path("schema").path("$ref").asText();
        return doc.path("components").path("schemas").path(ref.substring(ref.lastIndexOf('/') + 1));
    }

    @Test
    void theDocumentedOperationsAreTheHandlerMappings() throws Exception {
        JsonNode doc = read("openapi.json");
        Set<String> documented = new TreeSet<>();
        doc.get("paths").fields().forEachRemaining(p -> p.getValue().fieldNames()
                .forEachRemaining(m -> documented.add(m + " " + p.getKey())));
        assertThat(operations().keySet()).isEqualTo(documented);
    }

    @Test
    void eachOperationHasTheHandlersParametersAndBody() throws Exception {
        JsonNode doc = read("openapi.json");
        for (Map.Entry<String, HandlerMethod> e : operations().entrySet()) {
            String[] key = e.getKey().split(" ", 2);
            JsonNode op = doc.get("paths").get(key[1]).get(key[0]);
            Signature sig = signature(e.getValue());
            assertThat(documented(op)).as(e.getKey()).isEqualTo(sig.params());
            assertThat(op.has("requestBody")).as(e.getKey() + " body").isEqualTo(sig.body() != null);
            if (sig.body() != null) {
                assertThat(schemaOf(doc, op).path("x-original-name").isMissingNode()).isTrue();
                assertThat(op.at("/requestBody/content/application~1json/schema/$ref").asText())
                        .as(e.getKey()).endsWith("/" + sig.body().getSimpleName());
            }
        }
    }

    @Test
    void eachBodySchemaIsItsRecordAndItsConstraints() throws Exception {
        JsonNode doc = read("openapi.json");
        Set<Class<?>> bodies = new HashSet<>();
        operations().values().forEach(h -> {
            Class<?> body = signature(h).body();
            if (body != null) {
                bodies.add(body);
            }
        });
        assertThat(bodies).isNotEmpty();
        for (Class<?> type : bodies) {
            JsonNode schema = doc.get("components").get("schemas").get(type.getSimpleName());
            assertThat(schema).as(type.getSimpleName()).isNotNull();
            Set<String> fromPath = new HashSet<>();
            schema.path("x-from-path").forEach(n -> fromPath.add(n.asText()));
            Set<String> required = new TreeSet<>();
            Set<String> properties = new TreeSet<>();
            for (RecordComponent c : type.getRecordComponents()) {
                if (fromPath.contains(c.getName())) {
                    continue;
                }
                properties.add(c.getName());
                JsonNode p = schema.get("properties").get(c.getName());
                // Bean Validation annotations do not target record components; Java puts them on the field.
                java.lang.reflect.Field f = type.getDeclaredField(c.getName());
                assertThat(p).as(type.getSimpleName() + "." + c.getName()).isNotNull();
                String where = type.getSimpleName() + "." + c.getName();
                if (f.isAnnotationPresent(NotNull.class) || f.isAnnotationPresent(NotBlank.class)) {
                    required.add(c.getName());
                }
                if (f.isAnnotationPresent(NotBlank.class)) {
                    assertThat(p.path("minLength").asInt()).as(where).isEqualTo(1);
                }
                if (c.getType() == BigDecimal.class) {
                    assertThat(p.path("type").asText()).as(where).isEqualTo("number");
                } else if (c.getType().isEnum()) {
                    Set<String> values = new TreeSet<>();
                    for (Object v : c.getType().getEnumConstants()) {
                        values.add(((Enum<?>) v).name());
                    }
                    Set<String> listed = new TreeSet<>();
                    p.path("enum").forEach(v -> listed.add(v.asText()));
                    assertThat(listed).as(where).isEqualTo(values);
                } else {
                    assertThat(p.path("type").asText()).as(where).isEqualTo("string");
                }
                Pattern pattern = f.getAnnotation(Pattern.class);
                assertThat(p.path("pattern").asText(null)).as(where)
                        .isEqualTo(pattern == null ? null : "^" + pattern.regexp() + "$");
                Size size = f.getAnnotation(Size.class);
                assertThat(p.has("maxLength") ? p.get("maxLength").asInt() : null).as(where)
                        .isEqualTo(size == null ? null : size.max());
                DecimalMin min = f.getAnnotation(DecimalMin.class);
                assertThat(p.has("minimum") ? p.get("minimum").decimalValue() : null).as(where)
                        .isEqualTo(min == null ? null : new BigDecimal(min.value()));
                Digits digits = f.getAnnotation(Digits.class);
                assertThat(p.has("x-digits") ? p.get("x-digits").get("integer").asInt() + "." + p.get("x-digits").get("fraction").asInt() : null)
                        .as(where).isEqualTo(digits == null ? null : digits.integer() + "." + digits.fraction());
            }
            Set<String> listedProps = new TreeSet<>();
            schema.get("properties").fieldNames().forEachRemaining(listedProps::add);
            Set<String> listedRequired = new TreeSet<>();
            schema.path("required").forEach(n -> listedRequired.add(n.asText()));
            assertThat(listedProps).as(type.getSimpleName()).isEqualTo(properties);
            assertThat(listedRequired).as(type.getSimpleName()).isEqualTo(required);
        }
    }

    @Test
    void eachExampleIsARequestTheHandlerAccepts() throws Exception {
        JsonNode doc = read("openapi.json");
        Map<String, HandlerMethod> ops = operations();
        Set<String> ids = new HashSet<>();
        Set<String> withExample = new HashSet<>();
        for (JsonNode ex : read("examples.json").get("examples")) {
            String id = ex.get("id").asText();
            assertThat(ids.add(id)).as("unique id " + id).isTrue();
            assertThat(ex.path("title").asText()).isNotBlank();
            assertThat(ex.path("summary").asText()).isNotBlank();
            String[] operation = ex.get("operation").asText().split(" ", 2);
            String key = operation[0].toLowerCase(Locale.ROOT) + " " + operation[1];
            withExample.add(key);
            HandlerMethod handler = ops.get(key);
            assertThat(handler).as(id).isNotNull();
            Signature sig = signature(handler);
            Map<String, Boolean> given = new HashMap<>();
            ex.path("headers").fieldNames().forEachRemaining(h -> given.put("header:" + h.toLowerCase(Locale.ROOT), true));
            ex.path("path").fieldNames().forEachRemaining(p -> given.put("path:" + p, true));
            ex.path("query").fieldNames().forEachRemaining(q -> given.put("query:" + q, true));
            assertThat(sig.params().keySet()).as(id).containsAll(given.keySet());
            sig.params().forEach((name, required) -> {
                if (required) {
                    assertThat(given).as(id + " needs " + name).containsKey(name);
                }
            });
            if (ex.has("path") && ex.get("path").has("id") && documented(doc.get("paths").get(operation[1])
                    .get(operation[0].toLowerCase(Locale.ROOT))).containsKey("path:id")
                    && "uuid".equals(doc.get("paths").get(operation[1]).get(operation[0].toLowerCase(Locale.ROOT))
                    .path("parameters").findValuesAsText("format").stream().findFirst().orElse(""))) {
                UUID.fromString(ex.get("path").get("id").asText());
            }
            assertThat(ex.has("body")).as(id + " body").isEqualTo(sig.body() != null);
            if (sig.body() != null) {
                Object bound = json.treeToValue(ex.get("body"), sig.body());
                assertThat(validator.validate(bound)).as(id).isEmpty();
            }
        }
        Set<String> bodies = new HashSet<>();
        ops.forEach((k, h) -> {
            if (signature(h).body() != null) {
                bodies.add(k);
            }
        });
        assertThat(withExample).containsAll(bodies);
    }
}
