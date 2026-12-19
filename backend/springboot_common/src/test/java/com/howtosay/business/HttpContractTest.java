package com.howtosay.business;

import com.howtosay.business.common.error.ErrorCodeEnum;
import com.howtosay.business.common.utils.TextUtils;
import com.howtosay.business.common.web.ClientAddress;
import com.howtosay.business.modules.account.controller.AccountController;
import com.howtosay.business.modules.room.controller.RoomApi;
import com.howtosay.business.modules.round.controller.RoundApi;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.annotation.RequestMapping;
import org.yaml.snakeyaml.Yaml;

import static org.assertj.core.api.Assertions.assertThat;

class HttpContractTest {
    @Test
    void everyOpenApiOperationHasOneJavaSignature() throws Exception {
        var expected = new TreeMap<String, String>();
        var actual = new TreeMap<String, String>();
        try (var source = Files.newInputStream(Path.of("../../docs/infra/openapi.yaml"))) {
            Map<String, Object> spec = new Yaml().load(source);
            var paths = (Map<?, ?>) spec.get("paths");
            paths.forEach((path, methods) -> ((Map<?, ?>) methods).forEach((method, details) -> {
                if (details instanceof Map<?, ?> op && op.containsKey("operationId")) {
                    expected.put(method.toString().toUpperCase(Locale.ROOT) + " " + path, op.get("operationId").toString());
                }
            }));
        }
        for (var type : List.of(AccountController.class, RoomApi.class, RoundApi.class)) {
            var base = type.getAnnotation(RequestMapping.class).value()[0];
            for (var method : type.getDeclaredMethods()) {
                var mapping = AnnotatedElementUtils.findMergedAnnotation(method, RequestMapping.class);
                if (mapping == null) continue;
                var path = base + (mapping.value().length == 0 ? "" : mapping.value()[0]);
                assertThat(actual.put(mapping.method()[0] + " " + path, method.getName())).isNull();
            }
        }
        assertThat(actual).isEqualTo(expected);
    }

    @Test
    void onlyLoopbackProxyCanSupplyOneSource() {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.7");
        request.addHeader("X-HTS-Source", "10.0.0.9");
        assertThat(ClientAddress.source(request)).isEqualTo("10.0.0.7");
        request.setRemoteAddr("127.0.0.1");
        assertThat(ClientAddress.source(request)).isEqualTo("10.0.0.9");
        request.addHeader("X-HTS-Source", "10.0.0.8");
        assertThat(ClientAddress.source(request)).isEqualTo("127.0.0.1");
    }

    @Test
    void whitespaceIsTrimmedWithoutChangingInterior() {
        assertThat(TextUtils.trim("\u00a0 🌙  A　")).isEqualTo("🌙  A");
    }

    @Test
    void errorCodesMatchOpenApiSchema() throws Exception {
        try (var source = Files.newInputStream(Path.of("../../docs/infra/openapi.yaml"))) {
            Map<String, Object> spec = new Yaml().load(source);
            var components = (Map<?, ?>) spec.get("components");
            var schemas = (Map<?, ?>) components.get("schemas");
            var error = (Map<?, ?>) schemas.get("Error");
            var properties = (Map<?, ?>) error.get("properties");
            var code = (Map<?, ?>) properties.get("code");
            var expected = ((List<?>) code.get("enum")).stream().map(Object::toString).toList();
            var actual = Arrays.stream(ErrorCodeEnum.values()).map(Enum::name).toList();
            assertThat(actual).containsExactlyInAnyOrderElementsOf(expected);
        }
    }
}
