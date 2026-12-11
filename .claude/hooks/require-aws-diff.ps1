# PreToolUse hook: "terraform apply" needs today's "differences from the previous procedure" table
# in docs/aws-design.md: a heading "## <izen no tejun tono chigai> (yyyy-MM-dd)" followed by a table.
# It only checks that the heading and a table exist, not that their content is true.
# Deleting is never blocked: "terraform destroy", "apply -destroy" and a plan file named "*destroy.tfplan".
# ASCII only on purpose (Japanese is built from code points): Windows PowerShell 5.1 can misread UTF-8.
$ErrorActionPreference = 'Stop'

function Stop-Command([string]$Message) {
    [Console]::OutputEncoding = New-Object System.Text.UTF8Encoding($false)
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
    foreach ($segment in (Split-Command $command)) {
        $w = @(Get-CommandWords $segment.Words)
        if ($w.Count -lt 2) { continue }
        if ($w[0] -notmatch '(^|[\\/])terraform(\.exe)?$') { continue }
        $rest = @($w[1..($w.Count - 1)])
        $i = 0
        while ($i -lt $rest.Count -and $rest[$i].StartsWith('-')) { $i++ }
        if ($i -ge $rest.Count -or $rest[$i] -ne 'apply') { continue }
        $deletes = @($rest | Where-Object { $_ -eq '-destroy' -or $_ -match 'destroy\.tfplan$' }).Count -gt 0
        if (-not $deletes) { $creates = $true }
    }
    if (-not $creates) { exit 0 }

    $title = -join [char[]](0x4EE5, 0x524D, 0x306E, 0x624B, 0x9806, 0x3068, 0x306E, 0x9055, 0x3044)
    $today = Get-Date -Format 'yyyy-MM-dd'
    $doc = Join-Path $PSScriptRoot '..\..\docs\aws-design.md'
    $found = $false
    if (Test-Path -LiteralPath $doc -PathType Leaf) {
        $inSection = $false
        foreach ($line in (Get-Content -LiteralPath $doc -Encoding UTF8)) {
            if ($line -match '^##\s') { $inSection = $line.Contains($title) -and $line.Contains($today) }
            elseif ($inSection -and $line.StartsWith('|')) { $found = $true }
        }
    }
    if (-not $found) {
        Stop-Command ('Before "terraform apply", compare with E:\aws-guide (order, work the user does by hand, open ports), write the table in docs/aws-design.md under "## ' + $title + ' (' + $today + ')", show it to the user and get approval. For deleting, name the plan file "destroy.tfplan".')
    }
    exit 0
} catch {
    Stop-Command "require-aws-diff.ps1 failed, stopped for safety: $($_.Exception.Message)"
}
