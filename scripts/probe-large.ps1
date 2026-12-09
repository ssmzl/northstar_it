. "$PSScriptRoot\common.ps1"

$admin = Get-Login 'admin'
$t = Invoke-Api -Method POST -Path '/tickets' -Token $admin.accessToken -Body @{
    title       = 'probe large attachment size'
    description = 'probe whether oversized multipart returns a clear business error code'
    type        = 'INCIDENT'
}
$tid = $t.Json.data.id
Write-Host "ticketId=$tid"

$huge = Join-Path $script:TmpDir 'probe-21mb.pdf'
$header = [System.Text.Encoding]::ASCII.GetBytes('%PDF-1.7')
$chunk = New-Object byte[] (1024 * 1024)
$stream = [System.IO.File]::Create($huge)
$stream.Write($header, 0, $header.Length)
for ($i = 0; $i -lt 21; $i++) { $stream.Write($chunk, 0, $chunk.Length) }
$stream.Dispose()

$r = Upload-Multipart -Url "$($script:JavaBase)/tickets/$tid/attachments" -Token $admin.accessToken -FilePath $huge -TimeoutSec 300
Write-Host "status=$($r.Status) code=$($r.Json.code) message=$($r.Json.message) raw=$($r.Text)"
