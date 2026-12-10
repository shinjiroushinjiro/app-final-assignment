# PreToolUse hook: "gh pr create" needs three headings in the PR body (Issues #61 and #85).
#   "## <youken tono taiou>" (requirement sentence and its evidence),
#   "## <bunsho no kakunin>" (documents checked) and "## <shippai no bamen>" (failure cases tested).
# It only checks that the headings exist, not that their content is true.
# ASCII only on purpose (Japanese is built from code points): Windows PowerShell 5.1 can misread UTF-8.
$ErrorActionPreference = 'Stop'

function Stop-Command([string]$Message) {
    [Console]::Error.WriteLine($Message)
    exit 2
}

try {
    [Console]::InputEncoding = [System.Text.Encoding]::UTF8
    . "$PSScriptRoot\split-command.ps1"

    $data = [Console]::In.ReadToEnd() | ConvertFrom-Json
    $command = $data.tool_input.command
    if (-not $command) { exit 0 }

    $creates = $false
    $bodyFile = $null
    foreach ($segment in (Split-Command $command)) {
        $w = @(Get-CommandWords $segment.Words)
        if ($w.Count -lt 3) { continue }
        if ($w[0] -notmatch '(^|[\\/])gh(\.exe)?$') { continue }
        if ($w[1] -ne 'pr' -or $w[2] -notin @('create', 'new')) { continue }
        $creates = $true
        for ($i = 3; $i -lt $w.Count; $i++) {
            if (($w[$i] -ceq '--body-file' -or $w[$i] -ceq '-F') -and $i + 1 -lt $w.Count) { $bodyFile = $w[$i + 1] }
            elseif ($w[$i] -match '^--body-file=(.+)$') { $bodyFile = $Matches[1] }
        }
    }
    if (-not $creates) { exit 0 }

    $text = $command
    if ($bodyFile -and $bodyFile -ne '-') {
        $path = $bodyFile -replace '^/([A-Za-z])/', '$1:/'
        if (-not [IO.Path]::IsPathRooted($path) -and $data.cwd) { $path = Join-Path $data.cwd $path }
        if (Test-Path -LiteralPath $path -PathType Leaf) { $text += "`n" + (Get-Content -LiteralPath $path -Raw -Encoding UTF8) }
    }

    $documents = -join [char[]](0x6587, 0x66F8, 0x306E, 0x78BA, 0x8A8D)
    $failures = -join [char[]](0x5931, 0x6557, 0x306E, 0x5834, 0x9762)
    $requirements = -join [char[]](0x8981, 0x4EF6, 0x3068, 0x306E, 0x5BFE, 0x5FDC)
    $missing = @($requirements, $documents, $failures) | Where-Object { $text -notmatch ('##\s*' + $_) }
    if ($missing) {
        Stop-Command ('PR body needs three headings: "## ' + $requirements + '" (each requirement sentence and the file or test that shows it), "## ' + $documents + '" (README, requirements, CLAUDE.md, progress: fixed, or why not) and "## ' + $failures + '" (each failure display and each action from it, with its test). See Issues #61 and #85.')
    }
    exit 0
} catch {
    Stop-Command "require-pr-checks.ps1 failed, stopped for safety: $($_.Exception.Message)"
}
