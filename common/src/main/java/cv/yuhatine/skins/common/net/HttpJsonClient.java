package cv.yuhatine.skins.common.net;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Thin asynchronous JSON HTTP client on top of {@link java.net.http.HttpClient}.
 *
 * <p>No redirects are followed (a redirect chain could escape host validation),
 * connections are pooled by the JDK client, and every request carries explicit
 * timeouts. Bodies are size-limited to avoid unbounded memory use.</p>
 */
public final class HttpJsonClient {

    public record Response(int status, String body, Map<String, List<String>> headers) {

        public String header(String name) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)
                        && !entry.getValue().isEmpty()) {
                    return entry.getValue().get(0);
                }
            }
            return null;
        }

        public JsonObject json() {
            if (body == null || body.isBlank()) {
                return new JsonObject();
            }
            return JsonParser.parseString(body).getAsJsonObject();
        }

        public boolean isOk() {
            return status >= 200 && status < 300;
        }
    }

    public record Header(String name, String value) {
    }

    public record Request(int status, String body) {
    }

    private static final int MAX_BODY_CHARS = 512 * 1024;

    private final java.net.http.HttpClient client;
    private final Duration connectTimeout;

    public HttpJsonClient(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
        this.client = java.net.http.HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .followRedirects(java.net.http.HttpClient.Redirect.NEVER)
                .build();
    }

    public CompletableFuture<Response> get(String url, Duration requestTimeout, List<Header> headers) {
        java.net.http.HttpRequest request = base(url, requestTimeout, headers).GET().build();
        return send(request);
    }

    public CompletableFuture<Response> postJson(String url, String json, Duration requestTimeout, List<Header> headers) {
        java.net.http.HttpRequest request = base(url, requestTimeout, headers)
                .header("Content-Type", "application/json")
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(json))
                .build();
        return send(request);
    }

    private java.net.http.HttpRequest.Builder base(String url, Duration requestTimeout, List<Header> headers) {
        java.net.http.HttpRequest.Builder builder = java.net.http.HttpRequest.newBuilder()
                .uri(java.net.URI.create(url))
                .timeout(requestTimeout);
        if (headers != null) {
            for (Header header : headers) {
                builder.header(header.name(), header.value());
            }
        }
        return builder;
    }

    private CompletableFuture<Response> send(java.net.http.HttpRequest request) {
        return client.sendAsync(request, java.net.http.HttpResponse.BodyHandlers.ofString())
                .thenApply(response -> {
                    String body = response.body();
                    if (body != null && body.length() > MAX_BODY_CHARS) {
                        body = body.substring(0, MAX_BODY_CHARS);
                    }
                    return new Response(response.statusCode(), body, response.headers().map());
                })
                .exceptionallyCompose(error -> {
                    CompletableFuture<Response> failed = new CompletableFuture<>();
                    failed.completeExceptionally(error);
                    return failed;
                });
    }

    public static List<Header> headers(String... nameValuePairs) {
        List<Header> headers = new ArrayList<>();
        for (int i = 0; i + 1 < nameValuePairs.length; i += 2) {
            headers.add(new Header(nameValuePairs[i], nameValuePairs[i + 1]));
        }
        return headers;
    }
}
