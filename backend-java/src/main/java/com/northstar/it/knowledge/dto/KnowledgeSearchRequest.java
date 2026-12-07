package com.northstar.it.knowledge.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 知识检索调试请求：只代理 Python 检索，不在 Java 侧做本地兜底检索。
 */
public class KnowledgeSearchRequest {

    @NotBlank(message = "检索内容不能为空")
    @Size(max = 500, message = "检索内容不能超过 500 字")
    private String query;

    @Min(value = 1, message = "topK 最小为 1")
    @Max(value = 20, message = "topK 最大为 20")
    private Integer topK = 5;

    private List<Long> categoryIds;

    @DecimalMin(value = "0.0", message = "scoreThreshold 不能小于 0")
    @DecimalMax(value = "1.0", message = "scoreThreshold 不能大于 1")
    private Double scoreThreshold;

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;
    }

    public Integer getTopK() {
        return topK;
    }

    public void setTopK(Integer topK) {
        this.topK = topK;
    }

    public List<Long> getCategoryIds() {
        return categoryIds;
    }

    public void setCategoryIds(List<Long> categoryIds) {
        this.categoryIds = categoryIds;
    }

    public Double getScoreThreshold() {
        return scoreThreshold;
    }

    public void setScoreThreshold(Double scoreThreshold) {
        this.scoreThreshold = scoreThreshold;
    }
}
