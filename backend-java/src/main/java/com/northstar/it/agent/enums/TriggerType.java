package com.northstar.it.agent.enums;

/**
 * 运行触发来源：USER 用户手动触发，TICKET 工单事件，MQ 异步消息，API 内部调用。
 */
public enum TriggerType {

    USER,
    TICKET,
    MQ,
    API
}
