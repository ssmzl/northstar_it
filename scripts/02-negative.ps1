# 异常路径：鉴权、越权、参数校验、检索无结果
. "$PSScriptRoot\common.ps1"

Write-Host '===== 异常路径回归 ====='

$admin = Get-Login 'admin'
$emp = Get-Login 'chensy'

# N1 未携带令牌
$r = Invoke-Api -Path '/tickets'
Write-Check 'N1 未携带令牌访问受保护接口' ($r.Status -eq 401 -and $r.Json.code -eq 40101) "status=$($r.Status) code=$($r.Json.code)"

# N2 非法令牌
$r = Invoke-Api -Path '/tickets' -Token 'invalid.token.value'
Write-Check 'N2 非法令牌被拒绝' ($r.Status -eq 401) "status=$($r.Status) code=$($r.Json.code)"

# N3 旧刷新令牌重放（刷新令牌轮换）
$fresh = Get-Login 'admin'
$first = Invoke-Api -Method POST -Path '/auth/refresh' -Body @{ refreshToken = $fresh.refreshToken }
$replay = Invoke-Api -Method POST -Path '/auth/refresh' -Body @{ refreshToken = $fresh.refreshToken }
Write-Check 'N3 旧刷新令牌重放被拒绝' ($first.Json.code -eq 0 -and $replay.Status -eq 401) `
    "firstCode=$($first.Json.code) replayStatus=$($replay.Status) replayCode=$($replay.Json.code)"

# N4 员工访问他人（管理员创建）的工单
$adminTicket = Invoke-Api -Method POST -Path '/tickets' -Token $admin.accessToken -Body @{
    title       = 'E2E 越权验证：管理员创建的工单'
    description = '该工单仅用于验证普通员工无法通过主键访问非本人数据，测试结束后可忽略。'
    type        = 'SERVICE_REQUEST'
}
$cross = Invoke-Api -Path "/tickets/$($adminTicket.Json.data.id)" -Token $emp.accessToken
Write-Check 'N4 员工访问非本人工单' ($cross.Status -eq 403 -and $cross.Json.code -eq 40302) `
    "status=$($cross.Status) code=$($cross.Json.code) message=$($cross.Json.message)"

# N5 死信管理越权
$r = Invoke-Api -Path '/system/mq/dead-letters' -Token $emp.accessToken
Write-Check 'N5 员工访问死信管理' ($r.Status -eq 403 -and $r.Json.code -eq 40301) "status=$($r.Status) code=$($r.Json.code)"

# N6 导出越权
$r = Invoke-Api -Path '/analytics/export' -Token $emp.accessToken
Write-Check 'N6 员工导出分析数据' ($r.Status -eq 403 -and $r.Json.code -eq 40301) "status=$($r.Status) code=$($r.Json.code)"

# N7 组织管理越权
$r = Invoke-Api -Path '/system/users?pageNum=1&pageSize=5' -Token $emp.accessToken
Write-Check 'N7 员工访问用户管理' ($r.Status -eq 403) "status=$($r.Status) code=$($r.Json.code)"

# N8 非法文件类型（.exe）
$exe = Join-Path $script:TmpDir 'ns-invalid.exe'
[System.IO.File]::WriteAllBytes($exe, [byte[]](0x4D, 0x5A, 0x90, 0x00))
$r = Upload-Multipart -Url "$($script:JavaBase)/knowledge/documents" -Token $admin.accessToken -FilePath $exe -ExtraFields @{ title = 'E2E 非法文件类型' }
Write-Check 'N8 知识库拒绝 .exe' ($r.Status -eq 400 -and $r.Json.code -eq 40001) "status=$($r.Status) code=$($r.Json.code) message=$($r.Json.message)"

# N9 检索无结果（提高阈值到 0.99，确保无命中）
$r = Invoke-Api -Method POST -Path '/knowledge/search' -Token $admin.accessToken -Body @{
    query          = '量子咖啡机的保修政策和星际物流时效'
    topK           = 5
    scoreThreshold = 0.99
}
Write-Check 'N9 高阈值检索返回空列表' ($r.Json.code -eq 0 -and @($r.Json.data.list).Count -eq 0) `
    "status=$($r.Status) hits=$(@($r.Json.data.list).Count)"

# N10 访问不存在的工单
$r = Invoke-Api -Path '/tickets/99999999' -Token $admin.accessToken
Write-Check 'N10 访问不存在工单' ($r.Status -eq 404 -and $r.Json.code -eq 40401) "status=$($r.Status) code=$($r.Json.code)"

# N11 非法 SLA 筛选值
$r = Invoke-Api -Path '/tickets?slaStatus=WHATEVER' -Token $admin.accessToken
Write-Check 'N11 非法 slaStatus 参数' ($r.Status -eq 400 -and $r.Json.code -eq 40001) "status=$($r.Status) code=$($r.Json.code)"

# N12 工单参数校验
$r = Invoke-Api -Method POST -Path '/tickets' -Token $emp.accessToken -Body @{ title = '短'; description = '短'; type = 'INCIDENT' }
Write-Check 'N12 工单参数校验失败' ($r.Status -eq 400 -and $r.Json.code -eq 40001) "status=$($r.Status) code=$($r.Json.code)"

# N13 未携带内部令牌调用内部 API（Python → Java 的边界）
$r = Invoke-Api -Path '/internal/v1/users/1/brief' -BaseUrl 'http://localhost:8080'
Write-Check 'N13 内部 API 缺少令牌' ($r.Status -eq 401 -and $r.Json.code -eq 40101) "status=$($r.Status) code=$($r.Json.code)"

Show-Summary
