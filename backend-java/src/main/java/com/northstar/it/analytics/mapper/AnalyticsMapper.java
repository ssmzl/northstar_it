package com.northstar.it.analytics.mapper;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 只读统计查询：AI 相关指标在 Phase 3 无数据时返回 0，不使用演示值。
 */
@Mapper
public interface AnalyticsMapper {

    @Select("""
            SELECT COUNT(*) FROM ai_suggestion
            WHERE created_at >= #{from} AND created_at < #{to}
            """)
    long countAiSuggestions(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Select("""
            SELECT COUNT(*) FROM ai_suggestion
            WHERE adopted = 1 AND created_at >= #{from} AND created_at < #{to}
            """)
    long countAdoptedAiSuggestions(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Select("""
            SELECT COUNT(*) FROM ai_task
            WHERE created_at >= #{from} AND created_at < #{to}
            """)
    long countAiTasks(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Select("""
            SELECT COUNT(*) FROM ai_task
            WHERE status = 'SUCCESS' AND created_at >= #{from} AND created_at < #{to}
            """)
    long countSuccessfulAiTasks(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Select("""
            SELECT COUNT(*) FROM agent_workflow_run
            WHERE created_at >= #{from} AND created_at < #{to}
            """)
    long countAgentRuns(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    @Select("""
            SELECT COUNT(*) FROM agent_workflow_run
            WHERE status = 'SUCCESS' AND created_at >= #{from} AND created_at < #{to}
            """)
    long countSuccessfulAgentRuns(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
