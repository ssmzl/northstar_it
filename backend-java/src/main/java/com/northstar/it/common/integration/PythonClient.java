package com.northstar.it.common.integration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.dto.PythonAgentRunRequest;
import com.northstar.it.common.integration.dto.PythonChatRequest;
import com.northstar.it.common.integration.dto.PythonChatResponse;
import com.northstar.it.common.integration.dto.PythonDocumentMetadata;
import com.northstar.it.common.integration.dto.PythonRagSearchRequest;
import com.northstar.it.common.integration.dto.PythonRagSearchResponse;
import com.northstar.it.common.integration.dto.PythonTriageRequest;
import com.northstar.it.common.integration.dto.PythonTriageResponse;
import com.northstar.it.common.integration.dto.SseLine;
import com.northstar.it.common.web.TraceContext;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Python Agent 服务客户端：业务接口走 RestClient（每次调用独立读取超时），
 * 流式问答走 JDK HttpClient 逐行读取 SSE。所有失败统一转换为 BizException，不泄露内部地址与密钥。
 */
@Component
public class PythonClient {

    private static final Logger log = LoggerFactory.getLogger(PythonClient.class);

    private static final String TRACE_HEADER = TraceContext.HEADER;
    private static final String DOCUMENTS_INDEX_PATH = "/api/v1/documents/index";
    private static final String DOCUMENTS_PATH = "/api/v1/documents/";
    private static final String RAG_SEARCH_PATH = "/api/v1/rag/search";
    private static final String TRIAGE_PATH = "/api/v1/triage";
    private static final String CHAT_PATH = "/api/v1/chat";
    private static final String CHAT_STREAM_PATH = "/api/v1/chat/stream";
    private static final String AGENT_RUNS_PATH = "/api/v1/agent/runs";
    private static final int MAX_MESSAGE_LENGTH = 200;

    private final PythonProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public PythonClient(PythonProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                // Python 侧 uvicorn 不支持 h2c 升级，固定 HTTP/1.1 避免升级请求被丢弃
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(Math.max(1, properties.getConnectTimeoutMs())))
                .build();
    }

    /**
     * 上传文档并触发解析/切片/向量入库；实际结果通过 Java 内部回调写入。
     */
    public void indexDocument(Path file, PythonDocumentMetadata metadata) {
        if (file == null || !Files.isReadable(file)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "待索引文件不可读");
        }
        String metadataJson = writeJson(PythonOperation.DOCUMENT_INDEX, metadata);
        String body = exchange(PythonOperation.DOCUMENT_INDEX, () -> {
            MultipartBodyBuilder parts = new MultipartBodyBuilder();
            parts.part("file", new FileSystemResource(file));
            parts.part("metadata", metadataJson);
            return client(properties.getIndexTimeoutSeconds())
                    .post()
                    .uri(uri(DOCUMENTS_INDEX_PATH))
                    .header(TRACE_HEADER, traceId())
                    .body(parts.build())
                    .retrieve()
                    .body(String.class);
        });
        readData(PythonOperation.DOCUMENT_INDEX, body, null);
    }

    /**
     * 删除某文档的向量；version 为空时由 Python 删除该文档全部版本。
     */
    public void deleteDocumentVectors(long documentId, Integer version) {
        String path = DOCUMENTS_PATH + documentId + (version == null ? "" : "?version=" + version);
        String body = exchange(PythonOperation.DOCUMENT_DELETE, () -> client(properties.getMetadataTimeoutSeconds())
                .delete()
                .uri(uri(path))
                .header(TRACE_HEADER, traceId())
                .retrieve()
                .body(String.class));
        readData(PythonOperation.DOCUMENT_DELETE, body, null);
    }

    /**
     * 同步文档启停状态到向量库 payload。
     */
    public void syncDocumentMetadata(long documentId, boolean enabled) {
        String path = DOCUMENTS_PATH + documentId + "/metadata";
        String body = exchange(PythonOperation.DOCUMENT_METADATA, () -> client(properties.getMetadataTimeoutSeconds())
                .post()
                .uri(uri(path))
                .header(TRACE_HEADER, traceId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(writeJson(PythonOperation.DOCUMENT_METADATA, Map.of("enabled", enabled)))
                .retrieve()
                .body(String.class));
        readData(PythonOperation.DOCUMENT_METADATA, body, null);
    }

    public PythonRagSearchResponse searchRag(PythonRagSearchRequest request) {
        return postJson(PythonOperation.RAG_SEARCH, RAG_SEARCH_PATH, request,
                properties.getRagTimeoutSeconds(), PythonRagSearchResponse.class);
    }

    public PythonTriageResponse triage(PythonTriageRequest request) {
        return postJson(PythonOperation.TRIAGE, TRIAGE_PATH, request,
                properties.getChatTimeoutSeconds(), PythonTriageResponse.class);
    }

    public PythonChatResponse chat(PythonChatRequest request) {
        return postJson(PythonOperation.CHAT, CHAT_PATH, request,
                properties.getChatTimeoutSeconds(), PythonChatResponse.class);
    }

    public void triggerAgentRun(PythonAgentRunRequest request) {
        postJson(PythonOperation.AGENT_RUN, AGENT_RUNS_PATH, request,
                properties.getAgentTimeoutSeconds(), null);
    }

    /**
     * 流式问答：先同步等到响应头（失败立即抛出可映射的业务异常），再在后台线程逐行回调 SSE 事件。
     */
    public ChatStreamHandle streamChat(PythonChatRequest request, Consumer<SseLine> onEvent) {
        HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(baseUrl() + CHAT_STREAM_PATH))
                .timeout(Duration.ofSeconds(Math.max(1, properties.getChatTimeoutSeconds())))
                .header("Content-Type", MediaType.APPLICATION_JSON_VALUE)
                .header(TRACE_HEADER, traceId())
                .POST(HttpRequest.BodyPublishers.ofString(writeJson(PythonOperation.CHAT, request)))
                .build();
        int waitSeconds = Math.max(1, properties.getChatTimeoutSeconds());
        HttpResponse<Stream<String>> response;
        try {
            response = httpClient.sendAsync(httpRequest, HttpResponse.BodyHandlers.ofLines())
                    .get((long) waitSeconds + 1, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.warn("Python 流式对话被中断");
            throw new BizException(ErrorCode.AI_UNAVAILABLE, "AI 服务调用被中断");
        } catch (TimeoutException | ExecutionException ex) {
            log.warn("Python 流式对话连接失败 error={}", ex.getClass().getSimpleName());
            throw new BizException(ErrorCode.AI_UNAVAILABLE, "AI 服务响应超时或连接失败");
        }
        if (response.statusCode() != 200) {
            response.body().close();
            log.warn("Python 流式对话返回异常状态 status={}", response.statusCode());
            throw new BizException(ErrorCode.AI_UNAVAILABLE, "AI 服务暂不可用");
        }
        return new ChatStreamHandle(response.body(), onEvent);
    }

    private <T> T postJson(PythonOperation operation, String path, Object request, int timeoutSeconds,
            Class<T> dataType) {
        String payload = writeJson(operation, request);
        String body = exchange(operation, () -> client(timeoutSeconds)
                .post()
                .uri(uri(path))
                .header(TRACE_HEADER, traceId())
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload)
                .retrieve()
                .body(String.class));
        return readData(operation, body, dataType);
    }

    private RestClient client(int readTimeoutSeconds) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(httpClient);
        factory.setReadTimeout(Duration.ofSeconds(Math.max(1, readTimeoutSeconds)));
        return RestClient.builder()
                .requestFactory(factory)
                .baseUrl(baseUrl())
                .build();
    }

    private URI uri(String path) {
        return URI.create(baseUrl() + path);
    }

    private String baseUrl() {
        String url = properties.getBaseUrl();
        if (!StringUtils.hasText(url)) {
            return "http://localhost:8000";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private String traceId() {
        String traceId = TraceContext.currentTraceId();
        return StringUtils.hasText(traceId) ? traceId : TraceContext.generate();
    }

    private String exchange(PythonOperation operation, Supplier<String> call) {
        try {
            return call.get();
        } catch (RestClientResponseException ex) {
            log.warn("Python 调用失败 action={} status={}", operation.getAction(),
                    ex.getStatusCode().value());
            throw new BizException(operation.getFailureCode(), operation.getAction() + "失败：依赖服务返回错误");
        } catch (ResourceAccessException ex) {
            log.warn("Python 调用超时或连接失败 action={} error={}", operation.getAction(),
                    ex.getClass().getSimpleName());
            throw new BizException(operation.getFailureCode(), operation.getAction() + "失败：依赖服务不可用");
        } catch (RestClientException ex) {
            log.warn("Python 调用异常 action={} error={}", operation.getAction(),
                    ex.getClass().getSimpleName());
            throw new BizException(operation.getFailureCode(), operation.getAction() + "失败：依赖服务不可用");
        }
    }

    private String writeJson(PythonOperation operation, Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            log.warn("Python 请求序列化失败 action={}", operation.getAction());
            throw new BizException(ErrorCode.INTERNAL_ERROR, "请求序列化失败");
        }
    }

    /**
     * 解析 Python 统一响应 {code, message, data, traceId}；code != 0 视为业务失败。
     */
    private <T> T readData(PythonOperation operation, String body, Class<T> dataType) {
        if (!StringUtils.hasText(body)) {
            throw new BizException(operation.getFailureCode(), operation.getAction() + "失败：依赖服务未返回内容");
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(body);
        } catch (JsonProcessingException ex) {
            log.warn("Python 响应解析失败 action={}", operation.getAction());
            throw new BizException(operation.getFailureCode(), operation.getAction() + "失败：依赖服务响应无法解析");
        }
        int code = root.path("code").asInt(-1);
        if (code != ErrorCode.SUCCESS.getCode()) {
            throw new BizException(operation.getFailureCode(),
                    operation.getAction() + "失败：" + sanitizeMessage(root.path("message").asText("")));
        }
        JsonNode data = root.path("data");
        if (dataType == null || data.isMissingNode() || data.isNull()) {
            return null;
        }
        try {
            return objectMapper.convertValue(data, dataType);
        } catch (IllegalArgumentException ex) {
            log.warn("Python 响应结构不符合预期 action={}", operation.getAction());
            throw new BizException(operation.getFailureCode(), operation.getAction() + "失败：依赖服务响应格式异常");
        }
    }

    /**
     * 外部返回的错误文案只做截断与去空白，不含内部地址或密钥。
     */
    static String sanitizeMessage(String message) {
        String text = message == null ? "" : message.replaceAll("[\\r\\n]", " ").trim();
        if (text.isEmpty()) {
            return "业务处理失败";
        }
        return text.length() > MAX_MESSAGE_LENGTH ? text.substring(0, MAX_MESSAGE_LENGTH) : text;
    }
}
