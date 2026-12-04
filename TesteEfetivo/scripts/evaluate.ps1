param(
    [Parameter(Mandatory=$true)][string]$EnvFile,
    [string]$ChatModel,
    [string]$EmbeddingModel,
    [string]$Manifest = 'evaluation/synthetic.json',
    [switch]$ConfirmExternalCalls
)
$ErrorActionPreference = 'Stop'
if (-not $ConfirmExternalCalls) { throw 'This evaluation sends document text to the provider and may incur costs. Pass -ConfirmExternalCalls explicitly.' }
. "$PSScriptRoot\env.ps1"
Import-ProjectEnv -EnvFile $EnvFile
if ($ChatModel) { $env:LLM_MODEL = $ChatModel }
if ($EmbeddingModel) { $env:EMBEDDING_MODEL = $EmbeddingModel }
$env:RUN_REAL_EVALUATION = 'true'
$env:EVALUATION_MANIFEST = (Resolve-Path -LiteralPath $Manifest).Path
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    & mvn --batch-mode --no-transfer-progress '-Dtest=EvaluationIT' test
    if ($LASTEXITCODE -ne 0) { throw 'Evaluation failed; inspect the private report and test output.' }
} finally {
    Pop-Location
    Remove-Item Env:RUN_REAL_EVALUATION -ErrorAction SilentlyContinue
}
