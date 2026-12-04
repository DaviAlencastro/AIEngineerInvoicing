param([Parameter(Mandatory=$true)][string]$EnvFile, [string]$ChatModel, [string]$EmbeddingModel, [switch]$Chat, [switch]$Embeddings, [switch]$Models)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\env.ps1"
Import-ProjectEnv -EnvFile $EnvFile
if ($ChatModel) { $env:LLM_MODEL = $ChatModel }
if ($EmbeddingModel) { $env:EMBEDDING_MODEL = $EmbeddingModel }
if (-not $env:LLM_BASE_URL -or -not $env:LLM_API_KEY) { throw 'LLM_BASE_URL and LLM_API_KEY are required.' }
$base = $env:LLM_BASE_URL.TrimEnd('/')
$prefix = if ($base -match '/v1$') { '' } else { '/v1' }
$headers = @{ Authorization = "Bearer $env:LLM_API_KEY" }
function Invoke-Probe([string]$Label, [string]$Path, $Body) {
    try {
        if ($null -eq $Body) {
            $r = Invoke-RestMethod -Method Get -Uri "$base$Path" -Headers $headers -TimeoutSec 45
        } else {
            $json = $Body | ConvertTo-Json -Depth 10 -Compress
            $r = Invoke-RestMethod -Method Post -Uri "$base$Path" -Headers $headers -ContentType 'application/json' -Body ([Text.Encoding]::UTF8.GetBytes($json)) -TimeoutSec 45
        }
        if ($Label -eq 'models') {
            Write-Output "models: success; count=$(@($r.data).Count)"
            # Model names are not credentials; only embedding candidates are displayed.
            @($r.data) | Where-Object { $_.id -match 'embed' } | ForEach-Object { Write-Output "embedding candidate: $($_.id)" }
        } elseif ($Label -eq 'embeddings') {
            if (-not $r.data -or -not $r.data[0].embedding) { throw 'Unexpected embedding response.' }
            Write-Output "embeddings: success; dimensions=$(@($r.data[0].embedding).Count)"
        } else {
            if (-not $r.choices -or -not $r.choices[0].message.content) { throw 'Unexpected chat response.' }
            Write-Output 'chat: success'
        }
    } catch {
        $status = 'unavailable'
        if ($_.Exception.Response -and $_.Exception.Response.StatusCode) { $status = [int]$_.Exception.Response.StatusCode }
        Write-Output "${Label}: failed; status=$status (response body and credentials omitted)"
        $script:probeFailed = $true
    }
}
if (-not ($Chat -or $Embeddings -or $Models)) { $Models = $true }
if ($Models) { Invoke-Probe 'models' "$prefix/models" $null }
if ($Chat) {
    $path = if ($env:LLM_CHAT_PATH) { $env:LLM_CHAT_PATH } else { "$prefix/chat/completions" }
    $body = @{ model=$env:LLM_MODEL; messages=@(@{role='user';content='Reply with OK.'}) }
    Invoke-Probe 'chat' $path $body
}
if ($Embeddings) {
    if (-not $env:EMBEDDING_MODEL) { throw 'Set EMBEDDING_MODEL to a model supported by the proxy; no model is guessed.' }
    $path = if ($env:LLM_EMBEDDINGS_PATH) { $env:LLM_EMBEDDINGS_PATH } else { "$prefix/embeddings" }
    Invoke-Probe 'embeddings' $path @{ model=$env:EMBEDDING_MODEL; input=@('Business document connectivity test.'); encoding_format='float' }
}
if ($script:probeFailed) { exit 1 }
