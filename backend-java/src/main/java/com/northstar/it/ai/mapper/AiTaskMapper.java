package com.northstar.it.ai.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.northstar.it.ai.entity.AiTask;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AiTaskMapper extends BaseMapper<AiTask> {

    /**
     * 查询某天任务编号的最大序号，用于 Redis 缓存未命中时初始化自增序列。
     */
    @Select("""
            SELECT MAX(CAST(SUBSTRING(task_no, -6) AS UNSIGNED))
            FROM ai_task
            WHERE task_no LIKE CONCAT('TASK-', #{day}, '-%')
            """)
    Integer selectMaxSeq(@Param("day") String day);
}
