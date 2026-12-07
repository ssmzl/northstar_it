package com.northstar.it.agent.service;

import com.northstar.it.agent.dto.WorkflowCreateRequest;
import com.northstar.it.agent.dto.WorkflowStatusRequest;
import com.northstar.it.agent.dto.WorkflowUpdateRequest;
import com.northstar.it.agent.vo.WorkflowDetailVO;
import com.northstar.it.agent.vo.WorkflowVO;
import java.util.List;

/**
 * 工作流定义管理：首版只支持从内置模板创建，图结构不可在线编辑。
 */
public interface AgentWorkflowService {

    List<WorkflowVO> list();

    WorkflowDetailVO detail(Long id);

    WorkflowVO create(WorkflowCreateRequest request);

    void update(Long id, WorkflowUpdateRequest request);

    void changeStatus(Long id, WorkflowStatusRequest request);
}
