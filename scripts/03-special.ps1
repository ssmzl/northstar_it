# 专项回归：工单附件、analytics:export、死信重放、工作台 SLA 口径
. "$PSScriptRoot\common.ps1"

Write-Host '===== 专项回归 ====='
$admin = Get-Login 'admin'
$emp = Get-Login 'chensy'
$eng = Get-Login 'zhouqm'
$empId = (Invoke-Sql "select id from sys_user where username='chensy'").Trim()

# ---------- 工单附件 ----------
$t = Invoke-Api -Method POST -Path '/tickets' -Token $emp.accessToken -Body @{
    title       = 'E2E 附件回归：打印机无法连接'
    description = '办公区打印机无法连接，重启打印服务无效，需要协助排查驱动与网络配置。'
    type        = 'INCIDENT'
    priority    = 'LOW'
}
$tid = $t.Json.data.id

$txtPath = Join-Path $script:TmpDir 'ns-attach.txt'
$txtContent = "northstar e2e attachment`nsecond line"
[System.IO.File]::WriteAllText($txtPath, $txtContent, (New-Object System.Text.UTF8Encoding($false)))
$a1 = Upload-Multipart -Url "$($script:JavaBase)/tickets/$tid/attachments" -Token $emp.accessToken -FilePath $txtPath
$aid = $a1.Json.data.id
Write-Check 'P1 上传合法附件（员工本人）' ($a1.Status -eq 201 -and $a1.Json.code -eq 0 -and $aid) `
    "attachmentId=$aid size=$($a1.Json.data.fileSize) canDelete=$($a1.Json.data.canDelete)"

$downloadPath = Join-Path $script:TmpDir 'ns-attach-download.txt'
$d = Download-File -Url "$($script:JavaBase)/tickets/attachments/$aid/download" -Token $emp.accessToken -OutFile $downloadPath
$downloaded = [System.IO.File]::ReadAllText($downloadPath)
Write-Check 'P2 下载附件内容一致' ($d.Status -eq 200 -and $downloaded -eq $txtContent -and $d.Headers -match 'attachment') `
    "status=$($d.Status) disposition=$($d.Headers -match 'attachment')"

# 非法扩展名
$exe = Join-Path $script:TmpDir 'ns-attach.exe'
[System.IO.File]::WriteAllBytes($exe, [byte[]](0x4D, 0x5A, 0x90, 0x00))
$r = Upload-Multipart -Url "$($script:JavaBase)/tickets/$tid/attachments" -Token $emp.accessToken -FilePath $exe
Write-Check 'P3 拒绝非法扩展名 .exe' ($r.Status -eq 400 -and $r.Json.code -eq 40001) "status=$($r.Status) code=$($r.Json.code) message=$($r.Json.message)"

# 伪造 PDF（扩展名与魔数不一致）
$fakePdf = Join-Path $script:TmpDir 'ns-fake.pdf'
[System.IO.File]::WriteAllText($fakePdf, 'this is not a real pdf content', (New-Object System.Text.UTF8Encoding($false)))
$r = Upload-Multipart -Url "$($script:JavaBase)/tickets/$tid/attachments" -Token $emp.accessToken -FilePath $fakePdf
Write-Check 'P4 拒绝伪造 PDF（魔数校验）' ($r.Status -eq 400 -and $r.Json.code -eq 40001) "status=$($r.Status) message=$($r.Json.message)"

# 超过业务上限 10MB（11MB）
$bigPath = Join-Path $script:TmpDir 'ns-big11.pdf'
$stream = [System.IO.File]::Create($bigPath)
$header = [System.Text.Encoding]::ASCII.GetBytes('%PDF-1.7')
$stream.Write($header, 0, $header.Length)
$chunk = New-Object byte[] (1024 * 1024)
for ($i = 0; $i -lt 11; $i++) { $stream.Write($chunk, 0, $chunk.Length) }
$stream.Dispose()
$r = Upload-Multipart -Url "$($script:JavaBase)/tickets/$tid/attachments" -Token $emp.accessToken -FilePath $bigPath
Write-Check 'P5 拒绝超过 10MB 业务上限的附件' ($r.Status -eq 400 -and $r.Json.code -eq 40001) "status=$($r.Status) code=$($r.Json.code) message=$($r.Json.message)"

# 超过 Spring multipart 上限 20MB（21MB），经 Nginx 上传
$hugePath = Join-Path $script:TmpDir 'ns-huge21.pdf'
$stream = [System.IO.File]::Create($hugePath)
$stream.Write($header, 0, $header.Length)
for ($i = 0; $i -lt 21; $i++) { $stream.Write($chunk, 0, $chunk.Length) }
$stream.Dispose()
$r = Upload-Multipart -Url "$($script:WebBase)/api/v1/tickets/$tid/attachments" -Token $emp.accessToken -FilePath $hugePath -TimeoutSec 300
Write-Check 'P6 拒绝超过 multipart 上限的 21MB 附件（经 Nginx）' ($r.Status -eq 400 -and $r.Json.code -eq 40001) `
    "status=$($r.Status) code=$($r.Json.code) message=$($r.Json.message)"

# 数量上限：补齐到 5 个后再传第 6 个
for ($i = 2; $i -le 5; $i++) {
    $p = Join-Path $script:TmpDir "ns-count-$i.txt"
    [System.IO.File]::WriteAllText($p, "count test $i", (New-Object System.Text.UTF8Encoding($false)))
    $null = Upload-Multipart -Url "$($script:JavaBase)/tickets/$tid/attachments" -Token $emp.accessToken -FilePath $p
}
$p6 = Join-Path $script:TmpDir 'ns-count-6.txt'
[System.IO.File]::WriteAllText($p6, 'count test 6', (New-Object System.Text.UTF8Encoding($false)))
$r = Upload-Multipart -Url "$($script:JavaBase)/tickets/$tid/attachments" -Token $emp.accessToken -FilePath $p6
Write-Check 'P7 拒绝第 6 个附件（单工单上限 5）' ($r.Status -eq 422 -and $r.Json.code -eq 42201) "status=$($r.Status) message=$($r.Json.message)"

# 终态禁止上传：撤销工单后上传
$t2 = Invoke-Api -Method POST -Path '/tickets' -Token $emp.accessToken -Body @{
    title       = 'E2E 附件回归：终态工单'
    description = '该工单用于验证终态后禁止再上传附件，测试完成后保持撤销状态。'
    type        = 'SERVICE_REQUEST'
}
$t2id = $t2.Json.data.id
$cancel = Invoke-Api -Method POST -Path "/tickets/$t2id/cancel" -Token $emp.accessToken -Body @{ reason = 'E2E 测试撤销' }
$r = Upload-Multipart -Url "$($script:JavaBase)/tickets/$t2id/attachments" -Token $emp.accessToken -FilePath $txtPath
Write-Check 'P8 终态工单禁止上传附件' ($cancel.Json.code -eq 0 -and $r.Status -eq 403 -and $r.Json.code -eq 40301) `
    "cancelStatus=$($cancel.Json.data.status) uploadStatus=$($r.Status) message=$($r.Json.message)"

# 非上传人删除（工程师 zhouqm 可读待分派工单，但不是上传人）
$r = Invoke-Api -Method DELETE -Path "/tickets/attachments/$aid" -Token $eng.accessToken
Write-Check 'P9 非上传人删除附件被拒绝' ($r.Status -eq 403) "status=$($r.Status) code=$($r.Json.code) message=$($r.Json.message)"

# 上传人删除 → 再删除 404 → 下载 404
$del = Invoke-Api -Method DELETE -Path "/tickets/attachments/$aid" -Token $emp.accessToken
$delAgain = Invoke-Api -Method DELETE -Path "/tickets/attachments/$aid" -Token $emp.accessToken
$downloadAfter = Download-File -Url "$($script:JavaBase)/tickets/attachments/$aid/download" -Token $emp.accessToken -OutFile (Join-Path $script:TmpDir 'ns-after-delete.txt')
Write-Check 'P10 上传人删除附件且删除后不可再访问' ($del.Json.code -eq 0 -and $delAgain.Status -eq 404 -and $downloadAfter.Status -eq 404) `
    "delete=$($del.Json.code) deleteAgain=$($delAgain.Status) downloadAfter=$($downloadAfter.Status)"

# ---------- analytics:export ----------
$overview = Invoke-Api -Path '/analytics/overview?range=30d' -Token $admin.accessToken
$csvPath = Join-Path $script:TmpDir 'ns-export.csv'
$e = Download-File -Url "$($script:JavaBase)/analytics/export?range=30d" -Token $admin.accessToken -OutFile $csvPath
$csvText = [System.IO.File]::ReadAllText($csvPath, [System.Text.Encoding]::UTF8)
$csvBytes = [System.IO.File]::ReadAllBytes($csvPath)
$hasBom = ($csvBytes.Length -ge 3 -and $csvBytes[0] -eq 0xEF -and $csvBytes[1] -eq 0xBB -and $csvBytes[2] -eq 0xBF)
$totalRow = @($csvText -split "`r`n" | Where-Object { $_ -like '概览,工单总数,*' })[0]
$csvTotal = if ($totalRow) { [int]($totalRow -split ',')[2] } else { -1 }
Write-Check 'P11 导出 CSV 结构与数值一致' ($e.Status -eq 200 -and $hasBom -and $csvTotal -eq $overview.Json.data.totalTickets) `
    "status=$($e.Status) bom=$hasBom csvTotal=$csvTotal overviewTotal=$($overview.Json.data.totalTickets) disposition=$($e.Headers -match 'filename')"

$r = Invoke-Api -Path '/analytics/export?range=abc' -Token $admin.accessToken
Write-Check 'P12 导出非法区间参数' ($r.Status -eq 400 -and $r.Json.code -eq 40001) "status=$($r.Status) code=$($r.Json.code)"

# ---------- 死信重放 ----------
# 合法 JSON、但 ticketNo 超过通知标题字段长度（varchar(200)），消费必然在写库时失败
$badMessageId = 'e2e-bad-' + [guid]::NewGuid().ToString('N').Substring(0, 12)
$longTicketNo = 'INC-E2E-' + ('X' * 300)
$badPayload = (@{
    messageId    = $badMessageId
    eventType    = 'ticket.created'
    eventVersion = 1
    occurredAt   = '2026-12-08T22:00:00+08:00'
    traceId      = 'e2e-bad'
    producer     = 'e2e'
    payload      = @{ applicantId = [long]$empId; ticketId = $tid; ticketNo = $longTicketNo; title = '死信重放测试' }
} | ConvertTo-Json -Depth 6 -Compress)
$publish = Publish-Event -RoutingKey 'ticket.created' -Payload $badPayload

$deadCount = 0
for ($i = 0; $i -lt 30; $i++) {
    Start-Sleep -Seconds 2
    $deadCount = [int](Invoke-Sql "select count(*) from sys_dead_letter_message where message_id='$badMessageId'")
    if ($deadCount -gt 0) { break }
}
$deadRow = (Invoke-Sql "select id,status,routing_key,replay_count from sys_dead_letter_message where message_id='$badMessageId' order by id limit 1") -split "`t"
Write-Check 'P13 业务失败消息重试后进入死信并落库' ($deadCount -gt 0 -and $deadRow[1] -eq 'PENDING') `
    "messageId=$badMessageId rows=$deadCount status=$($deadRow[1]) routingKey=$($deadRow[2])"

$deadId = $deadRow[0]
$page = Invoke-Api -Path "/system/mq/dead-letters?pageSize=10&keyword=$badMessageId" -Token $admin.accessToken
Write-Check 'P14 管理端查看死信' ($page.Json.code -eq 0 -and @($page.Json.data.list).Count -gt 0) `
    "total=$($page.Json.data.total)"

$replay = Invoke-Api -Method POST -Path "/system/mq/dead-letters/$deadId/replay" -Token $admin.accessToken
Write-Check 'P15 死信重放成功标记' ($replay.Json.code -eq 0 -and $replay.Json.data.status -eq 'REPLAYED' -and $replay.Json.data.replayCount -eq 1) `
    "status=$($replay.Json.data.status) replayCount=$($replay.Json.data.replayCount)"

$replay2 = Invoke-Api -Method POST -Path "/system/mq/dead-letters/$deadId/replay" -Token $admin.accessToken
Write-Check 'P16 重复重放被拒绝' ($replay2.Status -eq 422 -and $replay2.Json.code -eq 42201) `
    "status=$($replay2.Status) message=$($replay2.Json.message)"

$afterReplay = 0
for ($i = 0; $i -lt 20; $i++) {
    Start-Sleep -Seconds 2
    $afterReplay = [int](Invoke-Sql "select count(*) from sys_dead_letter_message where message_id='$badMessageId'")
    if ($afterReplay -gt $deadCount) { break }
}
Write-Check 'P17 重放消息被真实重新投递（再次失败产生新死信）' ($afterReplay -gt $deadCount) `
    "before=$deadCount after=$afterReplay"

$newRow = (Invoke-Sql "select id from sys_dead_letter_message where message_id='$badMessageId' and status='PENDING' order by id desc limit 1").Trim()
$ignore = Invoke-Api -Method POST -Path "/system/mq/dead-letters/$newRow/ignore" -Token $admin.accessToken
$ignoreReplay = Invoke-Api -Method POST -Path "/system/mq/dead-letters/$newRow/replay" -Token $admin.accessToken
Write-Check 'P18 忽略后不可重放' ($ignore.Json.data.status -eq 'IGNORED' -and $ignoreReplay.Status -eq 422) `
    "ignore=$($ignore.Json.data.status) replayAfterIgnore=$($ignoreReplay.Status)"

$forbidden = Invoke-Api -Method POST -Path "/system/mq/dead-letters/$deadId/replay" -Token $emp.accessToken
$notFound = Invoke-Api -Method POST -Path '/system/mq/dead-letters/99999999/replay' -Token $admin.accessToken
Write-Check 'P19 死信接口越权与不存在校验' ($forbidden.Status -eq 403 -and $notFound.Status -eq 404) `
    "forbidden=$($forbidden.Status) notFound=$($notFound.Status)"

# ---------- 重复消息幂等 ----------
$dupMessageId = 'e2e-dup-' + [guid]::NewGuid().ToString('N').Substring(0, 12)
$beforeNotif = [int](Invoke-Sql "select count(*) from sys_notification where recipient_id=$empId and biz_id=$tid and type='TICKET_CREATED'")
$envelope = @{
    messageId    = $dupMessageId
    eventType    = 'ticket.created'
    eventVersion = 1
    occurredAt   = '2026-12-08T22:00:00+08:00'
    traceId      = 'e2e-dup'
    producer     = 'e2e'
    payload      = @{ applicantId = [long]$empId; ticketId = $tid; ticketNo = $t.Json.data.ticketNo; title = $t.Json.data.title }
} | ConvertTo-Json -Depth 6 -Compress
$null = Publish-Event -RoutingKey 'ticket.created' -Payload $envelope
$null = Publish-Event -RoutingKey 'ticket.created' -Payload $envelope
Start-Sleep -Seconds 8
$consumeRows = Invoke-Sql "select count(*) from sys_mq_consume_log where message_id='$dupMessageId' and consumer_group='northstar-ticket-created'"
$afterNotif = [int](Invoke-Sql "select count(*) from sys_notification where recipient_id=$empId and biz_id=$tid and type='TICKET_CREATED'")
Write-Check 'P20 重复消息只消费一次' ($consumeRows.Trim() -eq '1' -and ($afterNotif - $beforeNotif) -eq 1) `
    "messageId=$dupMessageId consumeLog=$($consumeRows.Trim()) notifDelta=$($afterNotif - $beforeNotif)"

# ---------- 工作台 SLA 口径 ----------
function Get-SlaPair([string]$token) {
    $dash = Invoke-Api -Path '/dashboard/summary' -Token $token
    $list = Invoke-Api -Path '/tickets?slaStatus=ATTENTION&pageSize=1' -Token $token
    return [pscustomobject]@{ Card = $dash.Json.data.slaAtRisk; List = $list.Json.data.total }
}
$adminPair = Get-SlaPair $admin.accessToken
$engPair = Get-SlaPair $eng.accessToken
Write-Check 'P21 管理员工作台 SLA 卡片与列表条数一致' ($adminPair.Card -eq $adminPair.List) "card=$($adminPair.Card) list=$($adminPair.List)"
Write-Check 'P22 工程师工作台 SLA 卡片与列表条数一致' ($engPair.Card -eq $engPair.List) "card=$($engPair.Card) list=$($engPair.List)"

# 构造一条已超时工单，验证卡片同步 +1 且列表仍一致
$slaTicket = Invoke-Api -Method POST -Path '/tickets' -Token $emp.accessToken -Body @{
    title       = 'E2E SLA 回归：核心系统登录超时'
    description = '用于验证 SLA 临期/超时统计口径，会在测试中把创建时间调整为 3 天前。'
    type        = 'INCIDENT'
    priority    = 'URGENT'
}
$slaId = $slaTicket.Json.data.id
$null = Invoke-Sql "update sys_ticket set created_at=date_sub(now(), interval 3 day), first_response_due_at=date_sub(now(), interval 3 day), resolve_due_at=date_sub(now(), interval 2 day) where id=$slaId"
Start-Sleep -Seconds 1
$adminPair2 = Get-SlaPair $admin.accessToken
$breached = Invoke-Api -Path '/tickets?slaStatus=BREACHED&pageSize=1' -Token $admin.accessToken
Write-Check 'P23 超时工单进入 SLA 口径且卡片与列表同步' `
    ($adminPair2.Card -eq ($adminPair.Card + 1) -and $adminPair2.List -eq $adminPair2.Card -and $breached.Json.data.total -ge 1) `
    "before=$($adminPair.Card) after=$($adminPair2.Card) list=$($adminPair2.List) breached=$($breached.Json.data.total)"

Write-Host ''
Write-Host ("关键上下文：attachTicketId=$tid terminalTicketId=$t2id slaTicketId=$slaId deadLetterId=$deadId")
Show-Summary
