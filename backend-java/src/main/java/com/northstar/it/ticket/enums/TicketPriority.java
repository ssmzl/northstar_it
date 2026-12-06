package com.northstar.it.ticket.enums;

/**
 * 优先级。排序权重用于列表排序与 SLA 计算。
 */
public enum TicketPriority {

    LOW(1),
    MEDIUM(2),
    HIGH(3),
    URGENT(4);

    private final int weight;

    TicketPriority(int weight) {
        this.weight = weight;
    }

    public int getWeight() {
        return weight;
    }
}
