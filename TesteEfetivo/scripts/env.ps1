function Import-ProjectEnv {
    param([Parameter(Mandatory=$true)][string]$EnvFile)
    if (-not (Test-Path -LiteralPath $EnvFile -PathType Leaf)) { throw 'Environment file not found.' }
    foreach ($line in Get-Content -LiteralPath $EnvFile -Encoding UTF8) {
        if ($line -match '^\s*(?:export\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*=\s*(.*?)\s*$') {
            $name = $matches[1]; $value = $matches[2]
            if (($value.StartsWith('"') -and $value.EndsWith('"')) -or ($value.StartsWith("'") -and $value.EndsWith("'"))) {
                $value = $value.Substring(1, $value.Length - 2)
            } else { $value = ($value -replace '\s+#.*$', '').Trim() }
            [Environment]::SetEnvironmentVariable($name, $value, 'Process')
        }
    }
}
