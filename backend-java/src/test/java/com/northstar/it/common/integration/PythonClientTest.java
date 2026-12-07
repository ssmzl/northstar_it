package com.northstar.it.common.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.dto.PythonChatMessage;
import com.northstar.it.common.integration.dto.PythonChatRequest;
import com.northstar.it.common.integration.dto.PythonChatResponse;
import com.northstar.it.common.integration.dto.PythonRagSearchRequest;
import com.northstar.it.common.integration.dto.PythonRagSearchResponse;
import com.northstar.it.common.integration.dto.PythonTriageRequest;
import com.northstar.it.common.integration.dto.PythonTriageResponse;
import com.northstar.it.common.integration.dto.PythonUserContext;
import com.northstar.it.common.integration.dto.SseLine;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 使用 JDK 内置 HttpServer 验证真实 HTTP 调用：成功解析、业务错误、HTTP 错误、读取超时与 SSE 解析。
 */
class PythonClientTest {

    private static final String CHAT_SUCCESS = """
            {"code":0,"message":"ok","data":{"content":"请先重启 VPN 客户端","citations":[
            {"documentId":21,"documentTitle":"企业 VPN 使用","chunkIndex":3,"score":0.82}],
            "modelName":"mock","latencyMs":120,"degraded":false,
            "tokenUsage":{"prompt":100,"completion":20},
            "steps":[{"nodeName":"intent","nodeType":"LLM","seq":1,"status":"SUCCESS",
            "durationMs":30,"tokenUsage":10}]},"traceId":"t-1"}
            """;

    private HttpServer server;
    private PythonClient client;
    private PythonProperties properties;

    private final AtomicReference<String> lastMethod = new AtomicReference<>();
    private final AtomicReference<String> lastPath = new AtomicReference<>();
    private final AtomicReference<String> lastQuery = new AtomicReference<>();
    private final AtomicReference<String> lastBody = new AtomicReference<>();

    private volatile int responseStatus = 200;
    private volatile String responseBody = "{\"code\":0,\"message\":\"ok\",\"data\":null}";
    private volatile long responseDelayMillis = 0;
    private volatile String sseBody = "";

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", new RecordingHandler());
        server.start();

        properties = new PythonProperties();
        properties.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/");
        properties.setConnectTimeoutMs(1000);
        properties.setRagTimeoutSeconds(1);
        properties.setChatTimeoutSeconds(5);
        properties.setMetadataTimeoutSeconds(1);
        properties.setAgentTimeoutSeconds(3);
        client = new PythonClient(properties, new com.fasterxml.jackson.databind.ObjectMapper());
    }

    @AfterEach
    void tearDown() {
        server.stop(0);
    }

    @Test
    void chatParsesUnifiedEnvelope() {
        responseBody = CHAT_SUCCESS;

        PythonChatResponse response = client.chat(chatRequest());

        assertThat(response.content()).isEqualTo("请先重启 VPN 客户端");
        assertThat(response.citations()).hasSize(1);
        assertThat(response.citations().get(0).documentId()).isEqualTo(21L);
        assertThat(response.tokenUsage().prompt()).isEqualTo(100);
        assertThat(response.steps()).hasSize(1);
        assertThat(lastPath.get()).isEqualTo("/api/v1/chat");
        assertThat(lastMethod.get()).isEqualTo("POST");
        assertThat(lastBody.get()).contains("\"conversationId\":99").contains("\"mode\":\"CHAT\"");
    }

    @Test
    void chatBusinessErrorMapsToAiUnavailable() {
        responseBody = "{\"code\":50302,\"message\":\"向量库不可用\",\"data\":null,\"traceId\":\"t-2\"}";

        BizException ex = catchThrowableOfType(() -> client.chat(chatRequest()), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        assertThat(ex.getMessage()).contains("向量库不可用");
    }

    @Test
    void ragHttpErrorMapsToDependencyUnavailable() {
        responseStatus = 500;
        responseBody = "{\"code\":50000,\"message\":\"boom\"}";

        BizException ex = catchThrowableOfType(
                () -> client.searchRag(new PythonRagSearchRequest("VPN", 5, List.of(), 0.3)),
                BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DEPENDENCY_UNAVAILABLE);
        assertThat(ex.getMessage()).doesNotContain("127.0.0.1");
    }

    @Test
    void ragReadTimeoutMapsToDependencyUnavailable() {
        responseDelayMillis = 2000;
        responseBody = "{\"code\":0,\"message\":\"ok\",\"data\":{\"chunks\":[]}}";

        BizException ex = catchThrowableOfType(
                () -> client.searchRag(new PythonRagSearchRequest("VPN", 5, List.of(), 0.3)),
                BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DEPENDENCY_UNAVAILABLE);
        assertThat(ex.getMessage()).doesNotContain("127.0.0.1");
    }

    @Test
    void ragSearchParsesChunks() {
        responseBody = "{\"code\":0,\"data\":{\"chunks\":[{\"documentId\":21,"
                + "\"documentTitle\":\"企业 VPN 使用\",\"chunkIndex\":3,\"score\":0.82,"
                + "\"content\":\"先检查网络\"}]}}";

        PythonRagSearchResponse response =
                client.searchRag(new PythonRagSearchRequest("VPN", 5, List.of(2L), 0.3));

        assertThat(response.chunks()).hasSize(1);
        assertThat(response.chunks().get(0).content()).isEqualTo("先检查网络");
    }

    @Test
    void triageParsesSuggestion() {
        responseBody = "{\"code\":0,\"data\":{\"suggestedType\":\"INCIDENT\","
                + "\"suggestedPriority\":\"HIGH\",\"issueCategory\":\"研发工具\","
                + "\"confidence\":0.87,\"reason\":\"影响提交\",\"modelName\":\"mock\","
                + "\"latencyMs\":900,\"degraded\":false}}";

        PythonTriageResponse response =
                client.triage(new PythonTriageRequest(1001L, "Git 不可用", "无法提交", "INCIDENT", "t-3"));

        assertThat(response.suggestedPriority()).isEqualTo("HIGH");
        assertThat(response.confidence()).isEqualTo(0.87);
        assertThat(lastPath.get()).isEqualTo("/api/v1/triage");
    }

    @Test
    void metadataSyncAndDeleteUseExpectedRequestShape() {
        client.syncDocumentMetadata(21L, true);
        assertThat(lastPath.get()).isEqualTo("/api/v1/documents/21/metadata");
        assertThat(lastBody.get()).isEqualTo("{\"enabled\":true}");

        client.deleteDocumentVectors(21L, 3);
        assertThat(lastPath.get()).isEqualTo("/api/v1/documents/21");
        assertThat(lastMethod.get()).isEqualTo("DELETE");
        assertThat(lastQuery.get()).isEqualTo("version=3");
    }

    @Test
    void agentRunAndIndexAcceptEmptyData() throws IOException {
        client.triggerAgentRun(new com.northstar.it.common.integration.dto.PythonAgentRunRequest(
                "it_chat", java.util.Map.of("question", "VPN"), null, "t-4", "RUN-1", null, 30));
        assertThat(lastPath.get()).isEqualTo("/api/v1/agent/runs");

        java.nio.file.Path file = java.nio.file.Files.createTempFile("northstar-doc", ".md");
        java.nio.file.Files.writeString(file, "# 标题\n内容");
        client.indexDocument(file, new com.northstar.it.common.integration.dto.PythonDocumentMetadata(
                21L, "企业 VPN 使用", "MD", 2L, 1, true, 7L,
                "http://backend-java:8080/internal/v1/x"));
        assertThat(lastPath.get()).isEqualTo("/api/v1/documents/index");
        assertThat(lastBody.get()).contains("name=\"metadata\"").contains("企业 VPN 使用");
        assertThat(lastBody.get()).contains("name=\"file\"; filename=\"northstar-doc");
        java.nio.file.Files.deleteIfExists(file);
    }

    @Test
    void streamChatDeliversSseEventsInOrder() {
        sseBody = "event: message\ndata: {\"delta\":\"你\"}\n\n"
                + "event: citation\ndata: {\"documentId\":21}\n\n"
                + "event: done\ndata: {\"runNo\":\"RUN-1\"}\n\n";
        List<SseLine> events = new CopyOnWriteArrayList<>();

        ChatStreamHandle handle = client.streamChat(chatRequest(), events::add);
        boolean finished = handle.await(Duration.ofSeconds(5));
        handle.close();

        assertThat(finished).isTrue();
        assertThat(events).extracting(SseLine::event).containsExactly("message", "citation", "done");
        assertThat(events.get(0).data()).isEqualTo("{\"delta\":\"你\"}");
        assertThat(lastPath.get()).isEqualTo("/api/v1/chat/stream");
    }

    @Test
    void streamChatNon200MapsToAiUnavailable() {
        responseStatus = 503;
        responseBody = "{\"code\":50302,\"message\":\"模型不可用\"}";

        BizException ex = catchThrowableOfType(
                () -> client.streamChat(chatRequest(), line -> { }), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_UNAVAILABLE);
    }

    @Test
    void sanitizeMessageTruncatesAndFlattens() {
        assertThat(PythonClient.sanitizeMessage(null)).isEqualTo("业务处理失败");
        assertThat(PythonClient.sanitizeMessage("  多行\n错误  ")).isEqualTo("多行 错误");
        assertThat(PythonClient.sanitizeMessage("x".repeat(500))).hasSize(200);
    }

    private PythonChatRequest chatRequest() {
        return new PythonChatRequest(99L, List.of(PythonChatMessage.user("VPN 连不上")),
                new PythonUserContext(7L, "陈思远", "研发部", List.of("EMPLOYEE")),
                null, "CHAT", "t-chat", null);
    }

    private final class RecordingHandler implements HttpHandler {

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            lastMethod.set(exchange.getRequestMethod());
            lastPath.set(exchange.getRequestURI().getPath());
            lastQuery.set(exchange.getRequestURI().getQuery());
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            try {
                if (responseDelayMillis > 0) {
                    Thread.sleep(responseDelayMillis);
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            if (!sseBody.isEmpty()) {
                exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
                exchange.sendResponseHeaders(responseStatus, 0);
                try (OutputStream out = exchange.getResponseBody()) {
                    out.write(sseBody.getBytes(StandardCharsets.UTF_8));
                    out.flush();
                }
                return;
            }
            byte[] payload = responseBody.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(responseStatus, payload.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(payload);
            }
        }
    }
}
