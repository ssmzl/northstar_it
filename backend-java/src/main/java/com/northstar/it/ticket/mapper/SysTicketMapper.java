package com.northstar.it.ticket.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.northstar.it.ticket.entity.SysTicket;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SysTicketMapper extends BaseMapper<SysTicket> {

    /**
     * 查询指定前缀与月份的最大序号，用于 Redis 缓存未命中时初始化自增序列。
     * 这里不过滤逻辑删除，避免编号被复用导致唯一约束冲突。
     */
    @Select("""
            SELECT MAX(CAST(SUBSTRING(ticket_no, -4) AS UNSIGNED))
            FROM sys_ticket
            WHERE ticket_no LIKE CONCAT(#{prefix}, '-', #{month}, '-%')
            """)
    Integer selectMaxSeq(@Param("prefix") String prefix, @Param("month") String month);

    @Select("""
            <script>
            SELECT assignee_id, COUNT(*) AS total FROM sys_ticket
            WHERE deleted = 0 AND assignee_id IN
            <foreach collection='userIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>
            AND status NOT IN ('CLOSED', 'CANCELLED')
            GROUP BY assignee_id
            </script>
            """)
    List<AssigneeTicketCount> countActiveByAssignee(@Param("userIds") Collection<Long> userIds);
}
