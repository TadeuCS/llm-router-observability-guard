package com.tadeu.llmrouter.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

/** Minimal validator of JSON bodies against backend/openapi.yaml: required keys, no extra keys, types, enums. */
public final class OpenApiContract {

    private static final JsonNode ROOT = load();

    private OpenApiContract() {}

    private static JsonNode load() {
        try {
            return new ObjectMapper(new YAMLFactory()).readTree(new File("openapi.yaml"));
        } catch (IOException e) {
            throw new IllegalStateException("openapi.yaml not found from " + new File(".").getAbsolutePath(), e);
        }
    }

    public static JsonNode root() {
        return ROOT;
    }

    public static void assertResponse(String path, String method, int status, String body) throws IOException {
        JsonNode response = ROOT.at("/paths/" + path.replace("/", "~1") + "/" + method + "/responses/" + status);
        assertThat(response.isMissingNode()).as("%s %s %d is documented", method, path, status).isFalse();
        JsonNode schema = resolve(response).at("/content/application~1json/schema");
        assertThat(schema.isMissingNode()).isFalse();
        assertSchema(new ObjectMapper().readTree(body), schema, "$");
    }

    private static JsonNode resolve(JsonNode node) {
        while (node.has("$ref")) {
            node = ROOT.at(node.get("$ref").asText().substring(1));
            assertThat(node.isMissingNode()).isFalse();
        }
        return node;
    }

    private static void assertSchema(JsonNode value, JsonNode rawSchema, String at) {
        JsonNode schema = resolve(rawSchema);
        if (value.isNull()) {
            assertThat(schema.path("nullable").asBoolean()).as("%s is nullable", at).isTrue();
            return;
        }
        if (schema.has("enum")) {
            List<String> allowed = new ArrayList<>();
            schema.get("enum").forEach(e -> allowed.add(e.asText()));
            assertThat(allowed).as("%s enum", at).contains(value.asText());
        }
        switch (schema.path("type").asText("")) {
            case "object" -> assertObject(value, schema, at);
            case "array" -> {
                assertThat(value.isArray()).as("%s is array", at).isTrue();
                value.forEach(item -> assertSchema(item, schema.get("items"), at + "[]"));
            }
            case "string" -> assertThat(value.isTextual()).as("%s is string", at).isTrue();
            case "integer" -> assertThat(value.isIntegralNumber()).as("%s is integer (was %s)", at, value).isTrue();
            case "number" -> assertThat(value.isNumber()).as("%s is number", at).isTrue();
            case "boolean" -> assertThat(value.isBoolean()).as("%s is boolean", at).isTrue();
            default -> { }
        }
        if (schema.has("maxLength")) {
            assertThat(value.asText().length()).as("%s maxLength", at).isLessThanOrEqualTo(schema.get("maxLength").asInt());
        }
    }

    private static void assertObject(JsonNode value, JsonNode schema, String at) {
        assertThat(value.isObject()).as("%s is object", at).isTrue();
        JsonNode props = schema.path("properties");
        schema.path("required").forEach(r -> assertThat(value.has(r.asText())).as("%s.%s present", at, r.asText()).isTrue());
        Iterator<String> names = value.fieldNames();
        while (names.hasNext()) {
            String name = names.next();
            if (props.has(name)) {
                assertSchema(value.get(name), props.get(name), at + "." + name);
            } else if (schema.has("additionalProperties")) {
                assertSchema(value.get(name), schema.get("additionalProperties"), at + "." + name);
            } else {
                fail("%s.%s is not in the contract", at, name);
            }
        }
    }
}
