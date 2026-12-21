package com.storeplanning.invplan.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** 真实 HTTP 客户端（带 Cookie、CSRF），模拟浏览器访问。 */
public class HttpTestClient {
    private static final ObjectMapper OM = new ObjectMapper();
    private final String base;
    private final CookieManager cookies = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
    private final HttpClient http;

    public record Res(int status, JsonNode json, byte[] bytes, java.net.http.HttpHeaders headers) {
        public String code() {
            return json == null || json.get("code") == null ? null : json.get("code").asText();
        }
    }

    public HttpTestClient(int port) {
        this.base = "http://localhost:" + port;
        this.http = HttpClient.newBuilder().cookieHandler(cookies).build();
    }

    public String cookie(String name) {
        return cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals(name)).map(HttpCookie::getValue)
                .findFirst().orElse(null);
    }

    public void setCookie(String name, String value) {
        HttpCookie c = new HttpCookie(name, value);
        c.setPath("/");
        c.setVersion(0);
        cookies.getCookieStore().add(URI.create(base), c);
    }

    public void removeCookie(String name) {
        cookies.getCookieStore().getCookies().stream().filter(c -> c.getName().equals(name)).toList()
                .forEach(c -> cookies.getCookieStore().remove(URI.create(base), c));
    }

    public Res get(String path) {
        return send(HttpRequest.newBuilder(URI.create(base + path)).GET(), Map.of());
    }

    public Res get(String path, Map<String, String> headers) {
        return send(HttpRequest.newBuilder(URI.create(base + path)).GET(), headers);
    }

    public Res post(String path, Object body) {
        return write("POST", path, body, Map.of());
    }

    public Res put(String path, Object body) {
        return write("PUT", path, body, Map.of());
    }

    public Res write(String method, String path, Object body, Map<String, String> headers) {
        try {
            String json = body instanceof String s ? s : OM.writeValueAsString(body == null ? Map.of() : body);
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                    .method(method, HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .header("Content-Type", "application/json");
            return send(withCsrf(b), headers);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public Res multipart(String path, String fieldName, String fileName, byte[] content) {
        String boundary = "----invplan" + System.nanoTime();
        byte[] head = ("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + fieldName + "\"; filename=\"" + fileName
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] all = new byte[head.length + content.length + tail.length];
        System.arraycopy(head, 0, all, 0, head.length);
        System.arraycopy(content, 0, all, head.length, content.length);
        System.arraycopy(tail, 0, all, head.length + content.length, tail.length);
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path))
                .POST(HttpRequest.BodyPublishers.ofByteArray(all))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary);
        return send(withCsrf(b), Map.of());
    }

    private HttpRequest.Builder withCsrf(HttpRequest.Builder b) {
        if (cookie("XSRF-TOKEN") == null) {
            get("/api/auth/csrf");
        }
        String t = cookie("XSRF-TOKEN");
        return t == null ? b : b.header("X-XSRF-TOKEN", t);
    }

    private Res send(HttpRequest.Builder b, Map<String, String> headers) {
        headers.forEach(b::header);
        try {
            HttpResponse<byte[]> r = http.send(b.build(), HttpResponse.BodyHandlers.ofByteArray());
            JsonNode json = null;
            String ct = r.headers().firstValue("Content-Type").orElse("");
            if (ct.contains("json") && r.body().length > 0) {
                json = OM.readTree(r.body());
            }
            return new Res(r.statusCode(), json, r.body(), r.headers());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public Res login(String loginName, String password) {
        return post("/api/auth/login", Map.of("loginName", loginName, "password", password));
    }
}
