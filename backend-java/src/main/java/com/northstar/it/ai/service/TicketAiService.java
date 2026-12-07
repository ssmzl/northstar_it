package com.northstar.it.ai.service;

import com.northstar.it.ai.entity.AiTask;
import com.northstar.it.ai.vo.AiTaskVO;
import com.northstar.it.ai.vo.SuggestionVO;
import java.util.List;

/**
 * 工单 AI 分析：手动触发异步分诊、建议查询与采纳。
 * 建议只是建议，采纳前不得修改工单；可见性复用 {@code TicketService.getVisibleTicket}。
 */
public interface TicketAiService {

    /**
     * 提交异步分析：1 小时内已有未采纳分类建议时复用其任务，否则新建任务并发布 {@code ticket.ai.requested}。
     */
    AiTaskVO analyze(Long ticketId);

    /**
     * 按创建时间倒序返回工单建议。
     */
    List<SuggestionVO> suggestions(Long ticketId);

    /**
     * 采纳建议：CLASSIFY 更新优先级与问题分类，DIAGNOSIS 写内部评论；重复采纳 42201。
     */
    SuggestionVO adopt(Long ticketId, Long suggestionId);

    /**
     * 执行分诊任务（供 MQ 消费者调用）：调用 Python /triage 并写入 CLASSIFY 建议。
     */
    void executeTriage(AiTask task);

    /**
     * 查询 1 小时内未采纳的 CLASSIFY 建议对应任务 ID，没有则返回 null。
     */
    Long findRecentUnadoptedClassifyTaskId(Long ticketId);
}
