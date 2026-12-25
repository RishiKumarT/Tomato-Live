package com.tomatolive;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.function.Function;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public class AiStub {

    public static final List<String> PROVIDERS = List.of("groq", "gemini");
    public static final Reply DOWN = new Reply(503, "{}");

    private static final JsonMapper JSON = JsonMapper.shared();
    private static final Map<String, Function<JsonNode, Reply>> BEHAVIOUR = new ConcurrentHashMap<>();
    private static final List<Request> REQUESTS = new CopyOnWriteArrayList<>();
    private static final HttpServer SERVER = start();

    public record Reply(int status, String body) {
    }

    public record Request(String provider, String authorization, JsonNode body) {
    }

    private AiStub() {
    }

    static String urlOf(String provider) {
        return "http://localhost:" + SERVER.getAddress().getPort() + "/" + provider;
    }

    public static void reset() {
        BEHAVIOUR.clear();
        REQUESTS.clear();
    }

    public static void on(String provider, Function<JsonNode, Reply> behaviour) {
        BEHAVIOUR.put(provider, behaviour);
    }

    public static List<Request> requests() {
        return REQUESTS;
    }

    public static Function<JsonNode, Reply> callsToolsThenSays(String answer) {
        return request -> hasToolResult(request) ? says(answer) : new Reply(200, """
                {"choices": [{"message": {"role": "assistant", "content": null, "reasoning": "thinking", "tool_calls": [
                  {"id": "call_1", "type": "function", "extra_content": {"google": {"thought_signature": "sig-1"}},
                   "function": {"name": "get_order_status", "arguments": "{}"}},
                  {"id": "call_2", "type": "function",
                   "function": {"name": "get_delay_reason", "arguments": "{\\"order_id\\": \\"someone-else\\"}"}}]}}]}""");
    }

    public static Reply says(String answer) {
        return new Reply(200, JSON.writeValueAsString(Map.of("choices", List.of(Map.of("message",
                Map.of("role", "assistant", "content", answer))))));
    }

    private static boolean hasToolResult(JsonNode request) {
        return request.path("messages").valueStream().anyMatch(m -> m.path("role").asString("").equals("tool"));
    }

    private static HttpServer start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.createContext("/", exchange -> {
                String provider = exchange.getRequestURI().getPath().split("/")[1];
                JsonNode body = JSON.readTree(exchange.getRequestBody().readAllBytes());
                REQUESTS.add(new Request(provider, exchange.getRequestHeaders().getFirst("Authorization"), body));
                Reply reply = BEHAVIOUR.getOrDefault(provider, request -> DOWN).apply(body);
                byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(reply.status(), bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
