package com.northstar.it.agent.service;

import com.northstar.it.agent.dto.RunQuery;
import com.northstar.it.agent.dto.RunTriggerRequest;
import com.northstar.it.agent.vo.RunDetailVO;
import com.northstar.it.agent.vo.RunListItemVO;
import com.northstar.it.agent.vo.RunStepVO;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.integration.dto.PythonChatStep;
import java.util.List;
import java.util.Map;

/**
 * 工作流运行记录服务。
 *
 * <p>两个入口的状态语义不同，调用方不可混用：</p>
 * <ul>
 *   <li>{@link #startRun} 供同步场景（AI 对话）使用：立即创建 RUNNING 运行，调用方在完成后
 *       调用 {@link #completeRun} 回写结果。</li>
 *   <li>{@link #trigger} 供异步场景（用户手动触发）使用：创建 PENDING 运行并提交 Python，
 *       结果由 Python 通过内部 API 回写。</li>
 * </ul>
 */
public interface AgentRunService {

    /**
     * 创建一条 RUNNING 运行记录，返回运行编号；工作流不存在或未发布抛出 42201。
     */
    String startRun(String workflowCode, String triggerType, Long triggerUserId, String bizType,
            Long bizId, Map<String, Object> input);

    /**
     * 按 runNo 幂等回写运行结果：已是终态则忽略；节点记录只写入一次。
     */
    void completeRun(String runNo, String status, Map<String, Object> output, String errorMessage,
            Long durationMs, List<PythonChatStep> steps);

    /**
     * 异步触发已发布工作流，返回运行编号；Python 调用失败置 FAILED 并抛出 50301。
     */
    String trigger(Long workflowId, RunTriggerRequest request);

    PageResult<RunListItemVO> page(RunQuery query);

    RunDetailVO detail(String runNo);

    List<RunStepVO> steps(String runNo);
}
