# 模型异常路径：检索无结果降级 / 模型超时不可用 / 恢复
param([ValidateSet('nohit', 'model-failure', 'agent-down', 'recovery')][string]$Phase = 'nohit')
. "$PSScriptRoot\common.ps1"

$admin = Get-Login 'admin'

switch ($Phase) {
    'nohit' {
        Write-Host '===== 检索无结果降级（Agent 已加载 SCORE_THRESHOLD=0.99）====='
        $conv = Invoke-Api -Method POST -Path '/ai/conversations' -Token $admin.accessToken -Body @{ title = 'E2E 无命中'; mode = 'AUTO' }
        $chat = Invoke-Api -Method POST -Path "/ai/conversations/$($conv.Json.data.id)/messages" -Token $admin.accessToken -Body @{ content = 'VPN 连接不上应该怎么排查？' } -TimeoutSec 180
        Write-Check 'X1 无检索结果时降级回答' ($chat.Json.code -eq 0 -and $chat.Json.data.degraded -eq $true -and @($chat.Json.data.citations).Count -eq 0) `
            "degraded=$($chat.Json.data.degraded) citations=$(@($chat.Json.data.citations).Count) model=$($chat.Json.data.modelName)"

        $conv2 = Invoke-Api -Method POST -Path '/ai/conversations' -Token $admin.accessToken -Body @{ title = 'E2E 无命中 SSE'; mode = 'AUTO' }
        $sse = Invoke-Sse -Path "/ai/conversations/$($conv2.Json.data.id)/messages/stream" -Token $admin.accessToken -Body @{ content = 'VPN 连接不上应该怎么排查？' } -TimeoutSec 180
        Write-Check 'X2 无检索结果时 SSE 仍能完整结束' ($sse.Status -eq 200 -and $sse.Text -match 'event:done' -and $sse.Text -notmatch 'event:error') `
            ("done={0} error={1}" -f ($sse.Text -match 'event:done'), ($sse.Text -match 'event:error'))
    }
    'model-failure' {
        Write-Host '===== 模型调用失败 / 超时（Agent LLM_BASE_URL 指向黑洞）====='
        $conv = Invoke-Api -Method POST -Path '/ai/conversations' -Token $admin.accessToken -Body @{ title = 'E2E 模型不可用'; mode = 'AUTO' }
        $convId = $conv.Json.data.id
        $chat = Invoke-Api -Method POST -Path "/ai/conversations/$convId/messages" -Token $admin.accessToken -Body @{ content = 'VPN 连接不上应该怎么排查？' } -TimeoutSec 180
        Write-Check 'X3 模型失败时降级回答且标记 degraded' ($chat.Status -eq 200 -and $chat.Json.code -eq 0 -and $chat.Json.data.degraded -eq $true) `
            "status=$($chat.Status) degraded=$($chat.Json.data.degraded) model=$($chat.Json.data.modelName)"

        $modelName = (Invoke-Sql "select model_name from ai_message where conversation_id=$convId and role='ASSISTANT' order by id desc limit 1").Trim()
        Write-Check 'X4 降级回答不冒用真实模型名' ($modelName -eq 'mock') "storedModelName=$modelName"

        $sse = Invoke-Sse -Path "/ai/conversations/$convId/messages/stream" -Token $admin.accessToken -Body @{ content = '再简单说一次 VPN 排查要点' } -TimeoutSec 180
        $doneIndex = $sse.Text.IndexOf('event:done')
        $errorIndex = $sse.Text.IndexOf('event:error')
        Write-Check 'X5 模型失败时 SSE 仍正常结束' ($sse.Status -eq 200 -and $doneIndex -ge 0 -and $errorIndex -lt 0) `
            "status=$($sse.Status) doneAt=$doneIndex errorAt=$errorIndex"

        $t = Invoke-Api -Method POST -Path '/tickets' -Token $admin.accessToken -Body @{
            title       = 'E2E 模型不可用：AI 分诊任务'
            description = '用于验证模型不可用时工单 AI 分析回退到规则建议，且不影响工单主流程。'
            type        = 'INCIDENT'
        }
        $tid = $t.Json.data.id
        $analyze = Invoke-Api -Method POST -Path "/tickets/$tid/ai/analyze" -Token $admin.accessToken
        $taskId = $analyze.Json.data.taskId
        $taskStatus = ''
        for ($i = 0; $i -lt 30; $i++) {
            Start-Sleep -Seconds 3
            $taskStatus = (Invoke-Sql "select status from ai_task where id=$taskId").Trim()
            if ($taskStatus -eq 'FAILED' -or $taskStatus -eq 'SUCCESS') { break }
        }
        $suggestion = Invoke-Api -Path "/tickets/$tid/ai/suggestions" -Token $admin.accessToken
        $reason = ''
        if (@($suggestion.Json.data).Count -gt 0) { $reason = @($suggestion.Json.data)[0].content.reason }
        Write-Check 'X6 模型不可用时工单分诊回退规则建议' ($analyze.Status -eq 202 -and $taskStatus -eq 'SUCCESS' -and $reason -like '规则建议*') `
            "analyze=$($analyze.Status) taskId=$taskId taskStatus=$taskStatus reason=$reason"
    }
    'agent-down' {
        Write-Host '===== Agent 服务不可用（容器已停止）====='
        $conv = Invoke-Api -Method POST -Path '/ai/conversations' -Token $admin.accessToken -Body @{ title = 'E2E Agent 不可用'; mode = 'AUTO' }
        $convId = $conv.Json.data.id
        $chat = Invoke-Api -Method POST -Path "/ai/conversations/$convId/messages" -Token $admin.accessToken -Body @{ content = 'VPN 连接不上应该怎么排查？' } -TimeoutSec 120
        $assistantCount = (Invoke-Sql "select count(*) from ai_message where conversation_id=$convId and role='ASSISTANT'").Trim()
        Write-Check 'X7 Agent 不可用时返回 50301' ($chat.Status -eq 503 -and $chat.Json.code -eq 50301) `
            "status=$($chat.Status) code=$($chat.Json.code) message=$($chat.Json.message)"
        Write-Check 'X8 Agent 不可用时不写入 assistant 消息' ($assistantCount -eq '0') "assistantMessages=$assistantCount"
    }
    'recovery' {
        Write-Host '===== 恢复正常配置后的可用性 ====='
        $agent = & curl.exe -s "$($script:AgentBase)/health" | ConvertFrom-Json
        $conv = Invoke-Api -Method POST -Path '/ai/conversations' -Token $admin.accessToken -Body @{ title = 'E2E 恢复验证'; mode = 'AUTO' }
        $chat = Invoke-Api -Method POST -Path "/ai/conversations/$($conv.Json.data.id)/messages" -Token $admin.accessToken -Body @{ content = 'VPN 连接不上应该怎么排查？' } -TimeoutSec 180
        Write-Check 'X9 恢复后问答可用且带引用' ($agent.data.status -eq 'ok' -and $chat.Json.code -eq 0 -and $chat.Json.data.degraded -eq $false -and @($chat.Json.data.citations).Count -gt 0) `
            "agent=$($agent.data.status) degraded=$($chat.Json.data.degraded) citations=$(@($chat.Json.data.citations).Count)"

        $search = Invoke-Api -Method POST -Path '/knowledge/search' -Token $admin.accessToken -Body @{ query = 'VPN 连接不上'; topK = 5 }
        Write-Check 'X10 恢复后检索命中正常' (@($search.Json.data.list).Count -gt 0) "hits=$(@($search.Json.data.list).Count)"
    }
}

Show-Summary
