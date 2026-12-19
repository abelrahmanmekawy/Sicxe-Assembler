package anvil.app;

import com.sun.net.httpserver.*;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

import anvil.engine.Assembly;

import static anvil.app.Json.obj;

/** The workbench: a tiny local web server that serves the interface and assembles on request. */
public final class Server {
    private static final Map<String, String> MIME = Map.of(
        "html", "text/html; charset=utf-8", "css", "text/css; charset=utf-8", "js", "text/javascript; charset=utf-8",
        "svg", "image/svg+xml", "woff", "font/woff", "woff2", "font/woff2", "json", "application/json; charset=utf-8",
        "txt", "text/plain; charset=utf-8", "png", "image/png", "ico", "image/x-icon");

    private final HttpServer http;
    private final String preloadName, preloadText;
    private final CountDownLatch stop = new CountDownLatch(1);

    private Server(HttpServer http, String preloadName, String preloadText) {
        this.http = http; this.preloadName = preloadName; this.preloadText = preloadText;
    }

    /** Start a server on the first free port at or after the requested one. */
    public static Server start(int port, String preloadName, String preloadText) throws IOException {
        HttpServer h = null;
        for (int p = port; p < port + 30 && h == null; p++) {
            try { h = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), p), 0); }
            catch (BindException busy) { /* try the next one */ }
        }
        if (h == null) throw new IOException("no free port near " + port);
        Server s = new Server(h, preloadName, preloadText);
        h.createContext("/", s::handle);
        h.setExecutor(Executors.newFixedThreadPool(4, r -> { Thread t = new Thread(r, "anvil-http"); t.setDaemon(true); return t; }));
        h.start();
        return s;
    }

    public int port() { return http.getAddress().getPort(); }
    public String url() { return "http://localhost:" + port() + "/"; }
    public void awaitStop() throws InterruptedException { stop.await(); }
    public void close() { http.stop(0); stop.countDown(); }

    static void serve(int port, String name, String text, boolean browser, boolean window) throws IOException {
        Server s = start(port, name, text);
        System.out.println("Anvil workbench running at " + s.url() + "  (press Ctrl+C to stop)");
        if (browser) Launcher.open(s.url(), window);
        try { s.awaitStop(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    // ------------------------------------------------------------------ routing

    private void handle(HttpExchange ex) throws IOException {
        try {
            String path = ex.getRequestURI().getPath();
            if (path.startsWith("/api/")) api(ex, path);
            else staticFile(ex, path);
        } catch (Exception e) {
            String msg = Json.write(obj("ok", false, "error", String.valueOf(e)));
            send(ex, 500, "application/json; charset=utf-8", msg.getBytes(StandardCharsets.UTF_8));
        } finally {
            ex.close();
        }
    }

    private void api(HttpExchange ex, String path) throws IOException {
        Map<String, String> q = query(ex.getRequestURI().getRawQuery());
        switch (path) {
            case "/api/assemble" -> {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String json = Api.assemble(body, q.getOrDefault("name", "program.asm"), q.getOrDefault("student", "student"),
                    q.getOrDefault("sep", "none"), !"0".equals(q.get("rearrange")));
                json(ex, json);
            }
            case "/api/zip" -> {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                String name = q.getOrDefault("name", "program.asm");
                String stem = name.contains(".") ? name.substring(0, name.lastIndexOf('.')) : name;
                Assembly a = Assembly.of(body, q.getOrDefault("sep", "none"), !"0".equals(q.get("rearrange")));
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                try (ZipOutputStream z = new ZipOutputStream(bytes)) {
                    for (Map.Entry<String, String> e : Main.outputs(a, stem, q.getOrDefault("student", "student")).entrySet()) {
                        z.putNextEntry(new ZipEntry(e.getKey()));
                        z.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                        z.closeEntry();
                    }
                }
                ex.getResponseHeaders().add("Content-Disposition", "attachment; filename=\"" + stem + "_outputs.zip\"");
                send(ex, 200, "application/zip", bytes.toByteArray());
            }
            case "/api/examples" -> {
                List<Object> list = new ArrayList<>();
                for (String line : resourceText("/examples/index.txt").split("\n")) {
                    String[] f = line.split("\\|");
                    if (f.length >= 3) list.add(obj("file", f[0].strip(), "title", f[1].strip(), "about", f[2].strip()));
                }
                json(ex, Json.write(list));
            }
            case "/api/example" -> {
                String f = q.getOrDefault("file", "");
                if (!f.matches("[A-Za-z0-9_.-]+")) { send(ex, 400, "text/plain", "bad name".getBytes()); return; }
                String text = resourceText("/examples/" + f);
                if (text == null) send(ex, 404, "text/plain", "not found".getBytes());
                else send(ex, 200, MIME.get("txt"), text.getBytes(StandardCharsets.UTF_8));
            }
            case "/api/preload" -> json(ex, Json.write(obj("name", preloadName, "text", preloadText)));
            case "/api/quit" -> { json(ex, Json.write(obj("ok", true))); new Thread(() -> { try { Thread.sleep(200); } catch (InterruptedException ignored) { } close(); }).start(); }
            default -> send(ex, 404, "text/plain", "unknown api".getBytes());
        }
    }

    private void staticFile(HttpExchange ex, String path) throws IOException {
        if (path.equals("/")) path = "/index.html";
        if (path.contains("..")) { send(ex, 400, "text/plain", "bad path".getBytes()); return; }
        try (InputStream in = Server.class.getResourceAsStream("/web" + path)) {
            if (in == null) { send(ex, 404, "text/plain", ("not found: " + path).getBytes()); return; }
            String ext = path.substring(path.lastIndexOf('.') + 1);
            ex.getResponseHeaders().add("Cache-Control", ext.equals("woff") ? "max-age=86400" : "no-cache");
            send(ex, 200, MIME.getOrDefault(ext, "application/octet-stream"), in.readAllBytes());
        }
    }

    // ------------------------------------------------------------------ helpers

    static String resourceText(String path) throws IOException {
        try (InputStream in = Server.class.getResourceAsStream(path)) {
            return in == null ? null : new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void json(HttpExchange ex, String body) throws IOException {
        send(ex, 200, MIME.get("json"), body.getBytes(StandardCharsets.UTF_8));
    }

    private static void send(HttpExchange ex, int code, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
        if (body.length > 0) ex.getResponseBody().write(body);
    }

    private static Map<String, String> query(String raw) {
        Map<String, String> m = new HashMap<>();
        if (raw == null) return m;
        for (String part : raw.split("&")) {
            int eq = part.indexOf('=');
            if (eq < 0) continue;
            m.put(URLDecoder.decode(part.substring(0, eq), StandardCharsets.UTF_8), URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return m;
    }
}
