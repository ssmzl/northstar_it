# Checklist

## 基础层与鉴权

- [x] `api/types.ts` 中的类型与后端 VO/DTO 字段逐项一致（时间字段为 `string`），无 `any` 滥用
- [x] `api/http.ts` 对非 0 业务码抛出带 `code/traceId` 的 `ApiError`，页面能拿到后端原始 `message`
- [x] 访问令牌过期时只触发一次 `POST /auth/refresh`，成功后自动重放原请求；刷新失败清空会话并跳登录页
- [x] 未登录访问任意业务路由会跳转 `/login`，登录后回到原路径
- [x] 菜单与路由按 `/auth/me` 返回的 `permissions` 过滤；无权限直接访问被重定向并提示
- [x] `EnumTag` 对未知枚举值原样展示，不出现空白
- [x] Element Plus 图标全局注册，模板使用组件形式；无硬编码色值（统一 `var(--token)`）

## 工作台与通知

- [x] 工作台指标全部来自 `GET /dashboard/summary`，`null` 字段不渲染数字也不按 0 展示
- [x] 指标卡点击跳转工单列表并携带正确筛选参数
- [x] 最近工单为空时展示空状态，可跳转创建
- [x] 顶栏未读角标来自 `GET /notifications/unread-count`，0 时不显示
- [x] 通知面板展示最新未读，支持全部已读；`bizType=TICKET` 点击后标记已读并跳转 `/tickets/{bizId}`

## 工单

- [x] 列表筛选（关键字/状态/类型/优先级/SLA/处理人/时间）与分页、排序均生效，筛选条件与 URL query 同步
- [x] 创建工单前端校验标题 10–200、描述 10–5000，成功后提示工单号并刷新列表
- [x] 详情动作按钮完全由 `allowedActions` 驱动，未返回的动作不出现
- [x] 所有动作提交携带 `expectedVersion`；`40901` 时提示并重新加载详情
- [x] 内部评论开关仅对拥有 `ticket:comment:internal` 的用户显示，无权限时请求固定 `includeInternal=false`
- [x] 评论区可发表、分页加载、删除本人评论
- [x] 操作历史按时间展示动作、状态变化、操作人与备注
- [x] AI 分析按钮按 `ticket:ai:analyze` 显示，触发后 2 秒轮询建议且 30 秒超时，离开页面清理定时器
- [x] 采纳建议按钮按 `ticket:ai:adopt` 显示，采纳后详情/历史/建议同步刷新
- [x] 工单 AI 建议的 `content` 按结构化对象渲染（suggestedType/suggestedPriority/issueCategory/reason）

## 知识库

- [x] 分类树支持增删改（按 `knowledge:category:manage`），删除受限时展示后端原因
- [x] 上传前校验扩展名（pdf/docx/txt/md）与 20MB 大小限制，非法文件不发请求
- [x] 上传 202 后轮询详情直至 `PARSED/FAILED`（≤60 秒），展示切片数或解析错误
- [x] 启停失败时开关回滚并提示；重新解析与删除均有二次确认并刷新列表
- [x] 检索调试返回标题/切片序号/分数/片段，无命中显示空状态
- [x] 后端 multipart 上限已与 20MB 对齐，>1MB 文件不再在进入业务校验前失败

## AI 助手

- [x] 使用 `fetch` + `ReadableStream` 消费 SSE，能携带 `Authorization` 头（未使用 EventSource）
- [x] 流式增量渲染 `message`，`citation` 展示引用来源，`done` 后刷新消息并更新会话信息
- [x] `error` 事件展示错误并恢复输入；不会静默停止
- [x] 停止/切换会话/离开页面通过 `AbortController` 中断，控制台无未捕获异常
- [x] `degraded=true` 时明确提示降级原因，文案不把建议表述为已执行操作
- [x] 会话列表可新建、切换、删除（确认），`hasMore` 时能加载更早消息

## Agent 工作流

- [x] 工作流列表/详情展示 code、状态、版本、超时、重试与 `graphSpec`
- [x] 运行按钮按 `agent:run:execute` 显示；输入 JSON 非法时提交前被拦截
- [x] 触发返回 202 后提示 `runNo` 并刷新运行列表
- [x] 运行记录支持工作流/状态/业务 ID/时间筛选与分页
- [x] 运行详情展示状态、耗时、`traceId`、错误摘要、输入输出 JSON；节点按 `seq` 升序且含耗时与 token
- [x] 创建/编辑/发布停用按钮按 `agent:workflow:manage` 显示，非法状态流转展示后端原因

## 服务分析

- [x] 7d/30d/90d 切换时概览、趋势、分布、SLA、AI 指标全部重新请求
- [x] 趋势支持 day/week 粒度；分布支持 status/type/priority/department
- [x] `slaRate` 等比例为 `null` 时显示 `—`，未显示 0% 或编造值
- [x] 空数组时展示空状态，不渲染空坐标轴
- [x] ECharts 实例在卸载时 `dispose`，窗口缩放自适应

## 组织与权限

- [x] 用户列表/筛选/分页可用，创建与编辑表单校验与后端规则一致（密码 8–32 含字母数字）
- [x] 启用/禁用、分配角色、删除均有确认，成功后刷新列表
- [x] 重置密码后展示一次性初始密码并提示仅显示一次
- [x] 部门树按层级展示，可新增子部门、编辑、删除，删除受限时展示原因
- [x] 角色可创建/编辑/删除（内置不可删），权限树勾选与半选一并提交，保存后刷新
- [x] 无对应权限码的用户不显示对应写操作

## 系统设置

- [x] 配置按 `valueType` 渲染正确控件，保存只提交变更项
- [x] 保存失败时保留编辑内容并展示后端原因；成功后重新加载配置
- [x] 审计日志按动作/资源类型/操作人/时间筛选，时间参数格式为 `yyyy-MM-dd HH:mm:ss`
- [x] 审计详情格式化展示 `detail`、`traceId`、IP、成败与错误信息

## 工程质量与验收

- [x] `npm run type-check` 通过
- [x] `npm run build` 通过
- [x] 所有页面具备加载态、空态、错误重试；删除/关闭/权限变更等关键操作有二次确认
- [x] 页面无硬编码统计假数据，演示数据未被写入种子或伪造
- [x] 真实联调：admin / zhouqm / chensy 三种角色完成登录、工单流转、知识上传与检索、AI 流式问答、Agent 运行、分析图表、组织权限与系统设置操作
- [x] 浏览器控制台无报错（含 SSE 中断、轮询超时场景）
- [x] `docs/decisions/0005-phase5-frontend.md` 与 `README.md` 已同步页面范围、启动方式、验证记录与遗留问题
