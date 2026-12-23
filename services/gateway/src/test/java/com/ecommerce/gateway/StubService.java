package com.ecommerce.gateway;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Serviço falso em HTTP de verdade: registra o que chegou e responde o que o teste mandar. */
final class StubService {

    record Hit(String method, String path, String query, Headers headers, String body) {
        String header(String name) {
            return headers.getFirst(name);
        }
    }

    record Reply(int status, String body, List<String[]> headers, long delayMillis) {
        static Reply of(int status) {
            return new Reply(status, "{\"ok\":true}", List.of(), 0);
        }

        Reply after(long millis) {
            return new Reply(status, body, headers, millis);
        }

        Reply with(String name, String value) {
            var all = new java.util.ArrayList<>(headers);
            all.add(new String[] {name, value});
            return new Reply(status, body, all, delayMillis);
        }
    }

    interface Behaviour {
        Reply reply(Hit hit);
    }

    final List<Hit> hits = new CopyOnWriteArrayList<>();
    volatile Behaviour behaviour = hit -> Reply.of(200);
    volatile Reply readiness = Reply.of(200);
    /** Resposta de /actuator/health/platform. */
    volatile Reply platform = Reply.of(404);
    private final ExecutorService executor = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task);
        thread.setDaemon(true);
        return thread;
    });
    private final int port;
    private HttpServer server;

    StubService() {
        server = listen(0);
        port = server.getAddress().getPort();
    }

    String url() {
        return "http://127.0.0.1:" + port;
    }

    void reset() {
        start();
        hits.clear();
        behaviour = hit -> Reply.of(200);
        readiness = Reply.of(200);
        platform = Reply.of(404);
    }

    void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
    }

    void start() {
        if (server == null) {
            server = listen(port);
        }
    }

    private HttpServer listen(int onPort) {
        try {
            HttpServer created = HttpServer.create(new InetSocketAddress("127.0.0.1", onPort), 0);
            created.createContext("/", this::handle);
            created.setExecutor(executor);
            created.start();
            return created;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            Headers headers = new Headers();
            headers.putAll(exchange.getRequestHeaders());
            Hit hit = new Hit(exchange.getRequestMethod(), exchange.getRequestURI().getRawPath(),
                    exchange.getRequestURI().getRawQuery(), headers,
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            Reply reply;
            if (hit.path().equals("/actuator/health/readiness")) {
                reply = readiness;
            } else if (hit.path().equals("/actuator/health/platform")) {
                reply = platform;
            } else {
                hits.add(hit);
                reply = behaviour.reply(hit);
            }
            if (reply.delayMillis() > 0) {
                Thread.sleep(reply.delayMillis());
            }
            reply.headers().forEach(header -> exchange.getResponseHeaders().add(header[0], header[1]));
            byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
            boolean head = hit.method().equals("HEAD");
            exchange.sendResponseHeaders(reply.status(), head || body.length == 0 ? -1 : body.length);
            if (!head) {
                exchange.getResponseBody().write(body);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
