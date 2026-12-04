param(
    [ValidateSet("infra", "device", "serve")]
    [string]$Mode = "infra",

    [ValidateSet("1", "2", "3", "4", "all")]
    [string]$Tier = "all",

    [string]$Report = "",

    [int]$Port = -1,

    [string]$Serial = ""
)

$RepoRoot = Split-Path -Parent $PSScriptRoot
Push-Location $RepoRoot
try {
    foreach ($VarName in @("NO_PROXY", "no_proxy")) {
        $Current = [Environment]::GetEnvironmentVariable($VarName)
        $Parts = @()
        if ($Current) {
            $Parts = $Current.Split(",") | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne "" }
        }
        foreach ($LocalHost in @("127.0.0.1", "localhost")) {
            if ($Parts -notcontains $LocalHost) {
                $Parts += $LocalHost
            }
        }
        [Environment]::SetEnvironmentVariable($VarName, ($Parts -join ","))
    }

    $PyArgs = @("-m", "e2e.run_e2e", "--mode", $Mode, "--tier", $Tier)
    if ($Report -ne "") {
        $PyArgs += @("--report", $Report)
    }
    if ($Port -ge 0) {
        $PyArgs += @("--port", "$Port")
    }
    if ($Serial -ne "") {
        $PyArgs += @("--serial", $Serial)
    }

    & python @PyArgs
    exit $LASTEXITCODE
}
finally {
    Pop-Location
}
