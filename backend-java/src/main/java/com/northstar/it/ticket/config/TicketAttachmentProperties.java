package com.northstar.it.ticket.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

/**
 * 工单附件配置：{@code root} 为本地存储根目录（与知识文档共用 UPLOAD_ROOT），
 * {@code maxFileSize} 为单文件上限，{@code maxCount} 为单张工单的附件数量上限。
 */
@Component
@ConfigurationProperties(prefix = "northstar.ticket.attachment")
public class TicketAttachmentProperties {

    private String root = "./data/uploads";
    private DataSize maxFileSize = DataSize.ofMegabytes(10);
    private int maxCount = 5;

    public String getRoot() {
        return root;
    }

    public void setRoot(String root) {
        this.root = root;
    }

    public DataSize getMaxFileSize() {
        return maxFileSize;
    }

    public void setMaxFileSize(DataSize maxFileSize) {
        this.maxFileSize = maxFileSize;
    }

    public int getMaxCount() {
        return maxCount;
    }

    public void setMaxCount(int maxCount) {
        this.maxCount = maxCount;
    }
}
