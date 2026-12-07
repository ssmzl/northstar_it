package com.northstar.it.agent.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.northstar.it.agent.entity.AgentWorkflowRun;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AgentWorkflowRunMapper extends BaseMapper<AgentWorkflowRun> {

    /**
     * 查询指定日期的最大序号，用于 Redis 缓存未命中时初始化自增序列。
     * 这里不过滤任何条件，避免编号被复用导致唯一约束冲突。
     */
    @Select("""
            SELECT MAX(CAST(SUBSTRING(run_no, -4) AS UNSIGNED))
            FROM agent_workflow_run
            WHERE run_no LIKE CONCAT('RUN-', #{day}, '-%')
            """)
    Integer selectMaxSeq(@Param("day") String day);

    /**
     * 超时扫描候选：RUNNING（以 started_at 为准）与 PENDING（以 created_at 为准）的运行，
     * 超时阈值交给 Java 按工作流配置判定。
     */
    @Select("""
            SELECT r.id AS run_id, r.run_no, r.status, r.started_at, r.created_at, w.timeout_seconds
            FROM agent_workflow_run r
            JOIN agent_workflow w ON w.id = r.workflow_id
            WHERE (r.status = 'RUNNING' AND r.started_at IS NOT NULL)
               OR (r.status = 'PENDING' AND r.created_at IS NOT NULL)
            """)
    List<AgentRunTimeoutCandidate> selectTimeoutCandidates();
}
