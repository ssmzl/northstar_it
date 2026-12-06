package com.northstar.it.common.security;

/**
 * 数据可见范围，取值与 {@code sys_role.data_scope} 一致；多角色取最宽范围。
 */
public enum DataScope {

    ALL(3),
    DEPT(2),
    SELF(1);

    private final int rank;

    DataScope(int rank) {
        this.rank = rank;
    }

    public int getRank() {
        return rank;
    }

    public static DataScope widest(DataScope left, DataScope right) {
        if (left == null) {
            return right;
        }
        if (right == null) {
            return left;
        }
        return left.rank >= right.rank ? left : right;
    }
}
