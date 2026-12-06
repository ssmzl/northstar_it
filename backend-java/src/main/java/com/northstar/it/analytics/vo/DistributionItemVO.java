package com.northstar.it.analytics.vo;

public class DistributionItemVO {

    private final String key;
    private final String label;
    private final long total;

    public DistributionItemVO(String key, String label, long total) {
        this.key = key;
        this.label = label;
        this.total = total;
    }

    public String getKey() {
        return key;
    }

    public String getLabel() {
        return label;
    }

    public long getTotal() {
        return total;
    }
}
