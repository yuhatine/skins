package cv.yuhatine.skins.common.net;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** Minimal local HTTP server for deterministic client tests. */
final class StubHttpServer implements AutoCloseable {

    record Request(String method, String path, String body, Map<String, List<String>> headers) {
        String header(String name) {
            for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(name)
                        && !entry.getValue().isEmpty()) {
                    return entry.getValue().get(0);
                }
            }
            return null;
        }
    }

    private final HttpServer server;
    private final List<Request> requests = new CopyOnWriteArrayList<>();
    private final Map<String, Handler> handlers = new ConcurrentHashMap<>();

    @FunctionalInterface
    interface Handler {
        Response handle(Request request) throws Exception;
    }

    record Response(int status, String body, Map<String, String> headers) {
        static Response json(int status, String body) {
            return new Response(status, body, Map.of("Content-Type", "application/json"));
        }
    }

    StubHttpServer() throws IOException {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(4, task -> {
            Thread thread = new Thread(task, "stub-http");
            thread.setDaemon(true);
            return thread;
        }));
        installContext();
        this.server.start();
    }

    void on(String path, Handler handler) {
        handlers.put(path, handler);
    }

    String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    List<Request> requests() {
        return requests;
    }

    int requestCount(String pathContains) {
        int count = 0;
        for (Request request : requests) {
            if (request.path().contains(pathContains)) {
                count++;
            }
        }
        return count;
    }

    private void installContext() {
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            Request request = new Request(exchange.getRequestMethod(), path,
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8),
                    exchange.getRequestHeaders());
            requests.add(request);
            Handler handler = handlers.get(path);
            if (handler == null) {
                respond(exchange, Response.json(404, "{\"error\":\"not found\"}"));
                return;
            }
            try {
                respond(exchange, handler.handle(request));
            } catch (Exception error) {
                respond(exchange, Response.json(500, "{\"error\":\"" + error.getMessage() + "\"}"));
            }
        });
    }

    private static void respond(HttpExchange exchange, Response response) throws IOException {
        byte[] body = response.body() == null ? new byte[0] : response.body().getBytes(StandardCharsets.UTF_8);
        response.headers().forEach((key, value) -> exchange.getResponseHeaders().set(key, value));
        exchange.sendResponseHeaders(response.status(), body.length == 0 ? -1 : body.length);
        if (body.length > 0) {
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        }
        exchange.close();
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
