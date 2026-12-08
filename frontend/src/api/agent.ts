import { get, post, put } from '@/api/http'
import type {
  PageResult,
  RunDetailVO,
  RunListItemVO,
  RunQuery,
  RunStepVO,
  RunTriggerPayload,
  RunTriggerVO,
  WorkflowCreatePayload,
  WorkflowDetailVO,
  WorkflowUpdatePayload,
  WorkflowVO,
} from '@/api/types'

/** 工作流列表 */
export function fetchWorkflows(): Promise<WorkflowVO[]> {
  return get<WorkflowVO[]>('/agent/workflows')
}

/** 工作流详情：含图结构 */
export function fetchWorkflow(id: number): Promise<WorkflowDetailVO> {
  return get<WorkflowDetailVO>(`/agent/workflows/${id}`)
}

/** 创建工作流（由内置模板生成图结构） */
export function createWorkflow(payload: WorkflowCreatePayload): Promise<WorkflowVO> {
  return post<WorkflowVO>('/agent/workflows', payload)
}

/** 修改工作流基础信息 */
export function updateWorkflow(id: number, payload: WorkflowUpdatePayload): Promise<void> {
  return put<void>(`/agent/workflows/${id}`, payload)
}

/** 发布或停用工作流：status 取值 PUBLISHED / DISABLED */
export function changeWorkflowStatus(id: number, status: string): Promise<void> {
  return put<void>(`/agent/workflows/${id}/status`, { status })
}

/** 触发运行：异步执行，返回运行编号供轮询 */
export function triggerRun(id: number, payload: RunTriggerPayload = {}): Promise<RunTriggerVO> {
  return post<RunTriggerVO>(`/agent/workflows/${id}/run`, payload)
}

/** 运行记录分页 */
export function fetchRuns(query: RunQuery): Promise<PageResult<RunListItemVO>> {
  return get<PageResult<RunListItemVO>>('/agent/runs', query)
}

/** 运行详情 */
export function fetchRun(runNo: string): Promise<RunDetailVO> {
  return get<RunDetailVO>(`/agent/runs/${runNo}`)
}

/** 运行节点明细 */
export function fetchRunSteps(runNo: string): Promise<RunStepVO[]> {
  return get<RunStepVO[]>(`/agent/runs/${runNo}/steps`)
}
