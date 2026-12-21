package com.storeplanning.invplan.schedule;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

/** PowerJob 5.x 控制台接口：以管理员账号登录后创建应用（应用不存在时）。凭据只在内存中使用，不写日志。 */
class PowerJobAdminApi {
    private final String base;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

    PowerJobAdminApi(String address, ObjectMapper mapper) {
        this.base = address.startsWith("http") ? address : "http://" + address;
        this.mapper = mapper;
    }

    private JsonNode post(String path, Object body, String jwt) throws IOException, InterruptedException {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(20))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body == null ? "{}" : mapper.writeValueAsString(body), StandardCharsets.UTF_8));
        if (jwt != null) {
            b.header("Power_jwt", jwt);
        }
        HttpResponse<String> r = http.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (r.statusCode() != 200) {
            throw new IOException("PowerJob 接口 " + path + " 返回 " + r.statusCode());
        }
        JsonNode j = mapper.readTree(r.body());
        if (!j.path("success").asBoolean(false)) {
            throw new IOException("PowerJob 接口 " + path + " 未成功");
        }
        return j.path("data");
    }

    /** 登录并创建应用。 */
    void createApp(String adminUser, String adminPassword, String appName, String appPassword) throws IOException, InterruptedException {
        Map<String, Object> login = new LinkedHashMap<>();
        login.put("loginType", "PWJB");
        login.put("originParams", mapper.writeValueAsString(Map.of("username", adminUser, "password", adminPassword)));
        String jwt = post("/auth/thirdPartyLoginDirect", login, null).path("jwtToken").asText(null);
        if (jwt == null) {
            throw new IOException("PowerJob 登录未返回令牌");
        }
        JsonNode namespaces = post("/namespace/listAll", null, jwt);
        long namespaceId = -1;
        for (JsonNode n : namespaces) {
            if (namespaceId < 0 || "default_namespace".equals(n.path("code").asText())) {
                namespaceId = n.path("id").asLong();
            }
        }
        if (namespaceId < 0) {
            JsonNode created = post("/namespace/save", Map.of("code", "invplan", "name", "库存计划"), jwt);
            namespaceId = created.path("id").asLong();
        }
        Map<String, Object> app = new LinkedHashMap<>();
        app.put("appName", appName);
        app.put("password", appPassword);
        app.put("title", "库存计划系统");
        app.put("namespaceId", namespaceId);
        post("/appInfo/save", app, jwt);
    }
}
