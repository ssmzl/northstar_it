package com.northstar.it.ai.service;

import java.io.IOException;

/**
 * SSE 事件输出抽象：生产实现包装 {@code SseEmitter}，单元测试用记录型实现验证事件顺序。
 */
public interface SseSink {

    void send(String event, String data) throws IOException;

    void complete();
}
