param([Parameter(Mandatory=$true)][string]$EnvFile, [string]$ChatModel, [string]$EmbeddingModel, [switch]$SkipBuild)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\env.ps1"
Import-ProjectEnv -EnvFile $EnvFile
if ($ChatModel) { $env:LLM_MODEL = $ChatModel }
if ($EmbeddingModel) { $env:EMBEDDING_MODEL = $EmbeddingModel }
Push-Location (Split-Path $PSScriptRoot -Parent)
try {
    if (-not (Get-Command java -ErrorAction SilentlyContinue)) { throw 'Install JDK 21 and add java to PATH.' }
    if (-not $SkipBuild) {
        if (-not (Get-Command mvn -ErrorAction SilentlyContinue)) { throw 'Install Maven 3.9+ and add mvn to PATH.' }
        & mvn --batch-mode --no-transfer-progress verify
        if ($LASTEXITCODE -ne 0) { throw 'Build failed.' }
    }
    & java -jar target/document-intelligence-0.1.0.jar
    if ($LASTEXITCODE -ne 0) { throw 'Application stopped with an error.' }
} finally { Pop-Location }
