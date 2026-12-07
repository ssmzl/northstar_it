package com.northstar.it.knowledge.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

/**
 * 知识文档上传配置：{@code root} 为本地存储根目录，{@code maxKnowledgeSize} 为单文件上限。
 */
@Component
@ConfigurationProperties(prefix = "northstar.upload")
public class KnowledgeProperties {

    private String root = "./data/uploads";
    private DataSize maxKnowledgeSize = DataSize.ofMegabytes(20);

    public String getRoot() {
        return root;
    }

    public void setRoot(String root) {
        this.root = root;
    }

    public DataSize getMaxKnowledgeSize() {
        return maxKnowledgeSize;
    }

    public void setMaxKnowledgeSize(DataSize maxKnowledgeSize) {
        this.maxKnowledgeSize = maxKnowledgeSize;
    }
}
