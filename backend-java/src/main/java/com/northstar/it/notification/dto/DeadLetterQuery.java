package com.northstar.it.notification.dto;

/**
 * 死信消息查询条件：status 为空表示全部，keyword 匹配 messageId / eventType / routingKey。
 */
public class DeadLetterQuery {

    private String status;
    private String keyword;
    private long pageNum = 1;
    private long pageSize = 20;

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getKeyword() {
        return keyword;
    }

    public void setKeyword(String keyword) {
        this.keyword = keyword;
    }

    public long getPageNum() {
        return pageNum;
    }

    public void setPageNum(long pageNum) {
        this.pageNum = pageNum;
    }

    public long getPageSize() {
        return pageSize;
    }

    public void setPageSize(long pageSize) {
        this.pageSize = pageSize;
    }
}
