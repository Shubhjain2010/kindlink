package kindlink;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * KindLink HTTP server entrypoint.
 * Serves the editorial frontend (public/), uploaded item photos (/uploads/images/),
 * and authenticated REST API (/api/*) using JDK 27's built-in HttpServer.
 */
public final class Main {
    private static final Map<String, String> MIME_TYPES = Map.ofEntries(
            Map.entry(".html", "text/html; charset=utf-8"),
            Map.entry(".css", "text/css; charset=utf-8"),
            Map.entry(".js", "application/javascript; charset=utf-8"),
            Map.entry(".json", "application/json; charset=utf-8"),
            Map.entry(".svg", "image/svg+xml"),
            Map.entry(".png", "image/png"),
            Map.entry(".jpg", "image/jpeg"),
            Map.entry(".jpeg", "image/jpeg"),
            Map.entry(".webp", "image/webp"),
            Map.entry(".ico", "image/x-icon"),
            Map.entry(".txt", "text/plain; charset=utf-8")
    );

    public static void main(String[] args) throws Exception {
        int port = 8080;
        String envPort = System.getenv("PORT");
        if (envPort != null && !envPort.isBlank()) {
            port = Integer.parseInt(envPort.trim());
        } else if (args.length > 0) {
            port = Integer.parseInt(args[0].trim());
        }

        Path root = Path.of("").toAbsolutePath().normalize();
        Path publicDir = root.resolve("public").normalize();
        Path dataDir = root.resolve("data").normalize();
        Path imagesDir = dataDir.resolve("uploads").resolve("images").normalize();
        Path docsDir = dataDir.resolve("uploads").resolve("docs").normalize();

        Files.createDirectories(publicDir);
        Files.createDirectories(imagesDir);
        Files.createDirectories(docsDir);

        Security security = new Security(dataDir.resolve("secret.key"));
        Store store = new Store(dataDir.resolve("db.json"), security);
        ApiHandlers api = new ApiHandlers(store, security, imagesDir, docsDir);

        // Bind to 0.0.0.0 so the server is reachable from outside (required for Render/cloud hosting).
        // On localhost this still works fine — just open http://127.0.0.1:PORT in your browser.
        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());

        server.createContext("/api/", exchange -> {
            try {
                api.handle(exchange);
            } catch (Exception e) {
                e.printStackTrace();
                sendJson(exchange, 500, Json.obj("error", "Internal server error: " + e.getMessage()));
            }
        });

        server.createContext("/uploads/images/", exchange -> serveSafeFile(exchange, imagesDir, "/uploads/images/"));

        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            if (path == null || path.equals("/")) {
                serveFile(exchange, publicDir.resolve("index.html"));
                return;
            }
            Path resolved = publicDir.resolve(path.substring(1)).normalize();
            if (resolved.startsWith(publicDir) && Files.isRegularFile(resolved)) {
                serveFile(exchange, resolved);
            } else if (!path.contains(".")) {
                // SPA fallback for client routes
                serveFile(exchange, publicDir.resolve("index.html"));
            } else {
                sendText(exchange, 404, "Not found");
            }
        });

        Runtime.getRuntime().addShutdownHook(new Thread(() -> server.stop(1)));
        server.start();
        System.out.println("KindLink server running at http://127.0.0.1:" + port);
    }

    private static void serveSafeFile(HttpExchange exchange, Path baseDir, String prefix) throws IOException {
        if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            sendText(exchange, 405, "Method Not Allowed");
            return;
        }
        String raw = exchange.getRequestURI().getPath();
        if (raw == null || !raw.startsWith(prefix)) {
            sendText(exchange, 404, "Not Found");
            return;
        }
        String rel = Security.sanitizeFilename(raw.substring(prefix.length()));
        Path target = baseDir.resolve(rel).normalize();
        if (!target.startsWith(baseDir) || !Files.isRegularFile(target)) {
            sendText(exchange, 404, "Not Found");
            return;
        }
        serveFile(exchange, target);
    }

    private static void serveFile(HttpExchange exchange, Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            sendText(exchange, 404, "Not Found");
            return;
        }
        String name = file.getFileName().toString().toLowerCase();
        String mime = "application/octet-stream";
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            mime = MIME_TYPES.getOrDefault(name.substring(dot), mime);
        }
        byte[] bytes = Files.readAllBytes(file);
        exchange.getResponseHeaders().set("Content-Type", mime);
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    static void sendJson(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] bytes = Json.stringify(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }

    static void sendText(HttpExchange exchange, int status, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
