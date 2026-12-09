# Phase 6 端到端主链路：容器内 Java / Python / RabbitMQ / Qdrant / 前端
. "$PSScriptRoot\common.ps1"

Write-Host '===== 主链路回归（容器）====='

# ---------- 1. 三端可达性 ----------
$java = Invoke-Api -Path '/health'
Write-Check 'M1 Java 健康检查' ($java.Status -eq 200 -and $java.Json.code -eq 0) "status=$($java.Status)"

$agent = & curl.exe -s "$($script:AgentBase)/health" | ConvertFrom-Json
Write-Check 'M2 Agent 健康检查' ($agent.code -eq 0 -and $agent.data.status -eq 'ok') `
    "status=$($agent.data.status) llm=$($agent.data.llmProvider) llmConfigured=$($agent.data.modelConfigured) embeddingConfigured=$($agent.data.embeddingModelConfigured) qdrant=$($agent.data.qdrantReachable)"

$webCode = & curl.exe -s -o NUL -w '%{http_code}' "$($script:WebBase)/"
Write-Check 'M3 前端页面可访问' ($webCode -eq '200') "status=$webCode"

$proxy = Invoke-Api -Path '/health' -BaseUrl "$($script:WebBase)/api/v1"
Write-Check 'M4 Nginx /api 反向代理' ($proxy.Status -eq 200 -and $proxy.Json.code -eq 0) "status=$($proxy.Status)"

# ---------- 2. 鉴权与权限快照 ----------
$admin = Get-Login 'admin'
$emp = Get-Login 'chensy'
$engineer = Get-Login 'zhouqm'

$me = Invoke-Api -Path '/auth/me' -Token $admin.accessToken
$perms = @($me.Json.data.permissions)
Write-Check 'M5 管理员权限快照' ($me.Json.code -eq 0 -and $perms -contains 'analytics:export' -and $perms -contains 'system:mq:manage' -and $perms -contains 'ticket:attachment') `
    "permissions=$($perms.Count)"

$refresh = Invoke-Api -Method POST -Path '/auth/refresh' -Body @{ refreshToken = $admin.refreshToken }
Write-Check 'M6 刷新访问令牌' ($refresh.Json.code -eq 0 -and $refresh.Json.data.accessToken) "expiresIn=$($refresh.Json.data.expiresIn)"
# 访问令牌刷新后旧的访问令牌仍在其有效期内，后续继续使用原令牌
$adminToken = $admin.accessToken

# ---------- 3. 工单 + MQ + AI 建议 ----------
$create = Invoke-Api -Method POST -Path '/tickets' -Token $emp.accessToken -Body @{
    title       = 'E2E 联调：办公网无法访问内网报销系统'
    description = '从今天上午开始，办公网访问内网报销系统提示连接超时，其他同事也出现同样问题，重启电脑无效。'
    type        = 'INCIDENT'
    priority    = 'MEDIUM'
}
$ticketId = $create.Json.data.id
Write-Check 'M7 员工创建工单' ($create.Status -eq 201 -and $create.Json.code -eq 0 -and $ticketId) `
    "ticketNo=$($create.Json.data.ticketNo) status=$($create.Json.data.status)"

$suggestion = $null
for ($i = 0; $i -lt 40; $i++) {
    Start-Sleep -Seconds 3
    $list = Invoke-Api -Path "/tickets/$ticketId/ai/suggestions" -Token $admin.accessToken
    if ($list.Json.code -eq 0 -and @($list.Json.data).Count -gt 0) {
        $suggestion = @($list.Json.data)[0]
        break
    }
}
Write-Check 'M8 工单创建触发 AI 建议（MQ→Python→真实模型）' ($null -ne $suggestion) `
    "type=$($suggestion.type) confidence=$($suggestion.confidence) content=$($suggestion.content | ConvertTo-Json -Compress)"

$adoptOk = $false
if ($suggestion) {
    $adopt = Invoke-Api -Method POST -Path "/tickets/$ticketId/ai/suggestions/$($suggestion.id)/adopt" -Token $admin.accessToken
    $detail = Invoke-Api -Path "/tickets/$ticketId" -Token $admin.accessToken
    $adoptOk = ($adopt.Json.code -eq 0 -and $adopt.Json.data.adopted -eq $true)
    Write-Check 'M9 采纳 AI 建议写回工单' $adoptOk "adopted=$($adopt.Json.data.adopted) ticketType=$($detail.Json.data.type) priority=$($detail.Json.data.priority) issueCategory=$($detail.Json.data.issueCategory)"
}

# ---------- 4. 知识库：上传 → 真实 Embedding → Qdrant ----------
$fixture = 'D:\a_java\Northstar\agent-python\tests\fixtures\knowledge_vpn.md'
$upload = Upload-Multipart -Url "$($script:JavaBase)/knowledge/documents" -Token $admin.accessToken -FilePath $fixture `
    -ExtraFields @{ title = 'E2E 企业 VPN 连接与故障排查' }
$docId = $upload.Json.data.id
Write-Check 'M10 上传知识文档' ($upload.Status -eq 202 -and $upload.Json.code -eq 0 -and $docId) `
    "docId=$docId parseStatus=$($upload.Json.data.parseStatus)"

$docStatus = ''
$chunkCount = 0
for ($i = 0; $i -lt 40; $i++) {
    Start-Sleep -Seconds 3
    $doc = Invoke-Api -Path "/knowledge/documents/$docId" -Token $admin.accessToken
    $docStatus = $doc.Json.data.parseStatus
    $chunkCount = $doc.Json.data.chunkCount
    if ($docStatus -eq 'PARSED' -or $docStatus -eq 'FAILED') { break }
}
Write-Check 'M11 文档解析与向量入库' ($docStatus -eq 'PARSED' -and $chunkCount -gt 0) `
    "parseStatus=$docStatus chunkCount=$chunkCount parseError=$($doc.Json.data.parseError)"

$search = Invoke-Api -Method POST -Path '/knowledge/search' -Token $admin.accessToken -Body @{ query = 'VPN 连接不上怎么排查'; topK = 5 }
$hits = @($search.Json.data.list)
Write-Check 'M12 知识检索命中（真实 Embedding）' ($search.Json.code -eq 0 -and $hits.Count -gt 0) `
    "hits=$($hits.Count) topScore=$($hits[0].score)"

# ---------- 5. AI 助手：同步 + SSE ----------
$conv = Invoke-Api -Method POST -Path '/ai/conversations' -Token $admin.accessToken -Body @{ title = 'E2E 联调会话'; mode = 'AUTO' }
$convId = $conv.Json.data.id
$chat = Invoke-Api -Method POST -Path "/ai/conversations/$convId/messages" -Token $admin.accessToken -Body @{ content = 'VPN 连接不上应该怎么排查？' } -TimeoutSec 180
Write-Check 'M13 AI 同步问答（真实模型 + 引用）' ($chat.Json.code -eq 0 -and @($chat.Json.data.citations).Count -gt 0 -and $chat.Json.data.degraded -eq $false) `
    "model=$($chat.Json.data.modelName) citations=$(@($chat.Json.data.citations).Count) degraded=$($chat.Json.data.degraded) latencyMs=$($chat.Json.data.latencyMs)"

$sse = Invoke-Sse -Path "/ai/conversations/$convId/messages/stream" -Token $admin.accessToken -Body @{ content = '再简单总结一下 VPN 排查要点' } -TimeoutSec 180
$hasMessage = $sse.Text -match 'event:message'
$hasDone = $sse.Text -match 'event:done'
$hasError = $sse.Text -match 'event:error'
Write-Check 'M14 SSE 流式问答事件顺序' ($sse.Status -eq 200 -and $hasMessage -and $hasDone -and -not $hasError) `
    ("message={0} done={1} error={2} bytes={3}" -f $hasMessage, $hasDone, $hasError, $sse.Text.Length)

# ---------- 6. Agent 工作流 ----------
$workflows = Invoke-Api -Path '/agent/workflows' -Token $admin.accessToken
$itChat = @($workflows.Json.data | Where-Object { $_.code -eq 'it_chat' })[0]
$run = Invoke-Api -Method POST -Path "/agent/workflows/$($itChat.id)/run" -Token $admin.accessToken -Body @{ input = @{ question = 'VPN 连不上怎么办' }; bizType = 'E2E' }
$runNo = $run.Json.data.runNo
Write-Check 'M15 触发 Agent 工作流' ($run.Status -eq 202 -and $runNo) "runNo=$runNo"

$runStatus = ''
$steps = 0
for ($i = 0; $i -lt 40; $i++) {
    Start-Sleep -Seconds 3
    $runDetail = Invoke-Api -Path "/agent/runs/$runNo" -Token $admin.accessToken
    $runStatus = $runDetail.Json.data.status
    if ($runStatus -eq 'SUCCESS' -or $runStatus -eq 'FAILED' -or $runStatus -eq 'TIMEOUT') { break }
}
$stepList = Invoke-Api -Path "/agent/runs/$runNo/steps" -Token $admin.accessToken
$steps = @($stepList.Json.data).Count
Write-Check 'M16 Agent 运行完成并记录节点' ($runStatus -eq 'SUCCESS' -and $steps -ge 4) `
    "status=$runStatus steps=$steps"

# ---------- 7. 通知 ----------
$unread = Invoke-Api -Path '/notifications/unread-count' -Token $emp.accessToken
$notif = Invoke-Api -Path '/notifications?pageSize=5' -Token $emp.accessToken
Write-Check 'M17 站内通知（工单创建事件）' ($notif.Json.code -eq 0 -and @($notif.Json.data.list).Count -gt 0) `
    "unread=$($unread.Json.data.count) latest=$(@($notif.Json.data.list)[0].title)"

# ---------- 8. 分析导出（经 Nginx） ----------
$exportFile = New-TempFile '.csv'
$export = Download-File -Url "$($script:WebBase)/api/v1/analytics/export?range=30d" -Token $admin.accessToken -OutFile $exportFile
$csvBytes = [System.IO.File]::ReadAllBytes($exportFile)
$hasBom = ($csvBytes.Length -ge 3 -and $csvBytes[0] -eq 0xEF -and $csvBytes[1] -eq 0xBB -and $csvBytes[2] -eq 0xBF)
$csvText = [System.IO.File]::ReadAllText($exportFile, [System.Text.Encoding]::UTF8)
$hasCrlf = $csvText.Contains("`r`n")
$lineCount = ($csvText -split "`r`n").Count
Write-Check 'M18 analytics:export CSV（Nginx 代理）' ($export.Status -eq 200 -and $hasBom -and $hasCrlf -and $lineCount -gt 5) `
    "status=$($export.Status) bom=$hasBom crlf=$hasCrlf lines=$lineCount bytes=$($csvBytes.Length)"

Write-Host ''
Write-Host ("关键上下文：ticketId={0} docId={1} convId={2} runNo={3} suggestionId={4}" -f $ticketId, $docId, $convId, $runNo, $suggestion.id)
Set-Content -Path (Join-Path $script:TmpDir 'context.json') -Value (@{
        ticketId     = $ticketId
        docId        = $docId
        convId       = $convId
        runNo        = $runNo
        suggestionId = $suggestion.id
        adminToken   = $admin.accessToken
        empToken     = $emp.accessToken
        engineerToken = $engineer.accessToken
    } | ConvertTo-Json) -Encoding UTF8

Show-Summary
