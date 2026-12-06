package com.northstar.it.analytics.vo;

public class TrendPointVO {

    private final String bucket;
    private final long total;

    public TrendPointVO(String bucket, long total) {
        this.bucket = bucket;
        this.total = total;
    }

    public String getBucket() {
        return bucket;
    }

    public long getTotal() {
        return total;
    }
}
