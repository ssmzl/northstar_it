package com.northstar.it.system.user.vo;

/**
 * 重置密码结果：初始密码只返回一次，不落库明文。
 */
public class PasswordResetVO {

    private final String password;

    public PasswordResetVO(String password) {
        this.password = password;
    }

    public String getPassword() {
        return password;
    }
}
