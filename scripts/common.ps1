# Northstar E2E 公用函数（仅本地验证使用，使用说明见 scripts/README.md）
$ErrorActionPreference = 'Stop'

$script:JavaBase = 'http://localhost:8080/api/v1'
$script:WebBase = 'http://localhost:5173'
$script:AgentBase = 'http://localhost:8000'
$script:TmpDir = Join-Path $env:TEMP 'northstar-e2e'
if (-not (Test-Path $script:TmpDir)) { New-Item -ItemType Directory -Path $script:TmpDir | Out-Null }

# 读取仓库 .env（只在本机使用，不打印敏感值）
$script:EnvMap = @{}
$envFile = 'D:\a_java\Northstar\.env'
Get-Content $envFile | Where-Object { $_ -match '^\s*[^#\s].*=' } | ForEach-Object {
    $pair = $_ -split '=', 2
    $script:EnvMap[$pair[0].Trim()] = $pair[1].Trim()
}
$script:MysqlUser = $script:EnvMap['MYSQL_USER']
$script:MysqlPwd = $script:EnvMap['MYSQL_PASSWORD']
$script:MqUser = $script:EnvMap['RABBITMQ_DEFAULT_USER']
$script:MqPass = $script:EnvMap['RABBITMQ_DEFAULT_PASS']

$script:Results = New-Object System.Collections.ArrayList

function Write-Check {
    param([string]$Name, [bool]$Ok, [string]$Detail = '')
    $tag = if ($Ok) { 'PASS' } else { 'FAIL' }
    [void]$script:Results.Add([pscustomobject]@{ Name = $Name; Status = $tag; Detail = $Detail })
    Write-Host ('[{0}] {1} | {2}' -f $tag, $Name, $Detail)
}

function New-TempFile([string]$suffix = '.json') {
    return Join-Path $script:TmpDir ([guid]::NewGuid().ToString('N') + $suffix)
}

function Invoke-Api {
    param(
        [string]$Method = 'GET',
        [string]$Path,
        [string]$Token,
        $Body,
        [int]$TimeoutSec = 120,
        [string]$BaseUrl = $script:JavaBase
    )
    $out = New-TempFile
    $arguments = @('-s', '-o', $out, '-w', '%{http_code}', '-X', $Method, ($BaseUrl + $Path), '--max-time', "$TimeoutSec")
    if ($Token) { $arguments += @('-H', "Authorization: Bearer $Token") }
    if ($null -ne $Body) {
        $json = if ($Body -is [string]) { $Body } else { $Body | ConvertTo-Json -Depth 10 -Compress }
        $bodyFile = New-TempFile
        [System.IO.File]::WriteAllText($bodyFile, $json, (New-Object System.Text.UTF8Encoding($false)))
        $arguments += @('-H', 'Content-Type: application/json; charset=utf-8', '--data-binary', "@$bodyFile")
    }
    $code = & curl.exe @arguments
    $text = ''
    if (Test-Path $out) { $text = [System.IO.File]::ReadAllText($out, [System.Text.Encoding]::UTF8) }
    if ($out) { Remove-Item -LiteralPath $out -ErrorAction SilentlyContinue }
    if ($bodyFile) { Remove-Item -LiteralPath $bodyFile -ErrorAction SilentlyContinue }
    $parsed = $null
    try { $parsed = $text | ConvertFrom-Json } catch { }
    return [pscustomobject]@{ Status = [int]$code; Text = $text; Json = $parsed }
}

function Get-Login {
    param([string]$Username, [string]$Password = 'Northstar@2026')
    $resp = Invoke-Api -Method POST -Path '/auth/login' -Body @{ username = $Username; password = $Password }
    if ($resp.Status -ne 200 -or $resp.Json.code -ne 0) {
        throw "登录失败 $Username status=$($resp.Status) body=$($resp.Text)"
    }
    return $resp.Json.data
}

function Invoke-Sql {
    param([string]$Sql)
    $previous = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        # 用 MYSQL_PWD 传密码，避免 -p 触发 stderr 警告干扰 PowerShell 的错误处理
        $out = & docker exec -e "MYSQL_PWD=$($script:MysqlPwd)" northstar-mysql mysql "-u$($script:MysqlUser)" --default-character-set=utf8mb4 -N -B northstar_it -e $Sql 2>$null
        return ($out -join "`n")
    } finally {
        $ErrorActionPreference = $previous
    }
}

function Publish-Event {
    param([string]$RoutingKey, [string]$Payload)
    $body = @{
        properties = @{}
        routing_key = $RoutingKey
        payload = $Payload
        payload_encoding = 'string'
    } | ConvertTo-Json -Compress
    $file = New-TempFile
    [System.IO.File]::WriteAllText($file, $body, (New-Object System.Text.UTF8Encoding($false)))
    $result = & curl.exe -s -u "$($script:MqUser):$($script:MqPass)" -H 'content-type: application/json' --data-binary "@$file" 'http://localhost:15672/api/exchanges/%2F/northstar.topic/publish'
    Remove-Item $file -ErrorAction SilentlyContinue
    return $result
}

function Upload-Multipart {
    param(
        [string]$Url,
        [string]$Token,
        [string]$FilePath,
        [string]$FieldName = 'file',
        [hashtable]$ExtraFields = @{},
        [int]$TimeoutSec = 180
    )
    $out = New-TempFile
    $arguments = @('-s', '-o', $out, '-w', '%{http_code}', '--max-time', "$TimeoutSec", '-H', "Authorization: Bearer $Token", '-F', "$FieldName=@$FilePath")
    foreach ($key in $ExtraFields.Keys) {
        $arguments += @('-F', "$key=$($ExtraFields[$key])")
    }
    $arguments += $Url
    $code = & curl.exe @arguments
    $text = ''
    if (Test-Path $out) { $text = [System.IO.File]::ReadAllText($out, [System.Text.Encoding]::UTF8) }
    Remove-Item $out -ErrorAction SilentlyContinue
    $parsed = $null
    try { $parsed = $text | ConvertFrom-Json } catch { }
    return [pscustomobject]@{ Status = [int]$code; Text = $text; Json = $parsed }
}

function Download-File {
    param([string]$Url, [string]$Token, [string]$OutFile)
    $dummy = New-TempFile
    $headers = New-TempFile '.txt'
    $code = & curl.exe -s -o $dummy -w '%{http_code}' -D $headers -H "Authorization: Bearer $Token" $Url
    if (Test-Path $dummy) { Move-Item -Force $dummy $OutFile }
    $headerText = ''
    if (Test-Path $headers) { $headerText = [System.IO.File]::ReadAllText($headers, [System.Text.Encoding]::UTF8) }
    Remove-Item $headers -ErrorAction SilentlyContinue
    return [pscustomobject]@{ Status = [int]$code; Headers = $headerText }
}

function Invoke-Sse {
    param([string]$Path, [string]$Token, $Body, [int]$TimeoutSec = 120)
    $out = New-TempFile '.sse'
    $bodyFile = New-TempFile
    $json = if ($Body -is [string]) { $Body } else { $Body | ConvertTo-Json -Depth 10 -Compress }
    [System.IO.File]::WriteAllText($bodyFile, $json, (New-Object System.Text.UTF8Encoding($false)))
    $code = & curl.exe -s -N -o $out -w '%{http_code}' --max-time "$TimeoutSec" -H "Authorization: Bearer $Token" -H 'Accept: text/event-stream' -H 'Content-Type: application/json; charset=utf-8' --data-binary "@$bodyFile" ($script:JavaBase + $Path)
    $text = ''
    if (Test-Path $out) { $text = [System.IO.File]::ReadAllText($out, [System.Text.Encoding]::UTF8) }
    Remove-Item $out, $bodyFile -ErrorAction SilentlyContinue
    return [pscustomobject]@{ Status = [int]$code; Text = $text }
}

function Show-Summary {
    Write-Host ''
    Write-Host '================ 汇总 ================'
    foreach ($item in $script:Results) {
        Write-Host ('{0,-4} {1}' -f $item.Status, $item.Name)
    }
    $failed = @($script:Results | Where-Object { $_.Status -eq 'FAIL' }).Count
    $passed = @($script:Results | Where-Object { $_.Status -eq 'PASS' }).Count
    Write-Host ("通过 {0} 项，失败 {1} 项" -f $passed, $failed)
}
