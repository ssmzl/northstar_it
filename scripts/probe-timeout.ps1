. "$PSScriptRoot\common.ps1"
$admin = Get-Login 'admin'
$conv = Invoke-Api -Method POST -Path '/ai/conversations' -Token $admin.accessToken -Body @{ title = 'probe timeout'; mode = 'AUTO' }
$convId = $conv.Json.data.id
$chat = Invoke-Api -Method POST -Path "/ai/conversations/$convId/messages" -Token $admin.accessToken -Body @{ content = 'VPN 连接不上应该怎么排查？' } -TimeoutSec 180
Write-Host "status=$($chat.Status)"
Write-Host $chat.Text
Write-Host '--- db ---'
Write-Host (Invoke-Sql "select role,model_name,latency_ms,left(content,80) from ai_message where conversation_id=$convId order by id")
