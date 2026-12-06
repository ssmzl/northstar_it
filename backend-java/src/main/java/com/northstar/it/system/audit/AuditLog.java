package com.northstar.it.system.audit;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 关键操作审计标记。只记录动作与资源，不记录请求体，避免泄露密码、令牌等敏感信息。
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface AuditLog {

    /**
     * 动作编码，如 LOGIN、TICKET_ASSIGN。
     */
    String action();

    /**
     * 资源类型，如 TICKET、USER。
     */
    String resourceType() default "";
}
