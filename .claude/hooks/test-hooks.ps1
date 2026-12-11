# フックを試すスクリプト。コマンドは文字として渡すだけで、実行はしない。
# 使い方: powershell -NoProfile -ExecutionPolicy Bypass -File .claude/hooks/test-hooks.ps1
# フックを直したら、必ず動かす。一時フォルダに試し用のリポジトリを作り、最後に消す。
$ErrorActionPreference = 'Stop'
$base = Join-Path ([System.IO.Path]::GetTempPath()) ("hooktest-" + [guid]::NewGuid().ToString('N'))
$onMain = Join-Path $base 'on-main'
$onBranch = Join-Path $base 'on-branch'
git init -q -b main $onMain
git init -q -b feature/1-x $onBranch
$script:failed = 0

function Test-Hook($Hook, $Dir, $Want, $Command, $RawInput) {
    $json = if ($RawInput) { $RawInput } else { @{ tool_input = @{ command = $Command }; cwd = $Dir } | ConvertTo-Json -Compress }
    $ErrorActionPreference = 'SilentlyContinue'
    $hookDir = if ($script:hookDir) { $script:hookDir } else { $PSScriptRoot }
    $json | powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $hookDir $Hook) 2>$null | Out-Null
    $got = switch ($LASTEXITCODE) { 0 { 'pass' } 2 { 'block' } default { "error($LASTEXITCODE)" } }
    $mark = 'OK'
    if ($got -ne $Want) { $mark = 'NG'; $script:failed++ }
    $shown = if ($RawInput) { "(壊れた入力) $RawInput" } else { $Command -replace "`r?`n", ' <改行> ' }
    "$mark  $Hook  want=$Want got=$got  $shown"
}

$m = 'block-main.ps1'
# main の上
Test-Hook $m $onMain block 'git commit -m a'
Test-Hook $m $onMain block 'git push'
Test-Hook $m $onMain block "git add .`ngit commit -m a"
Test-Hook $m $onMain block 'git -c core.quotepath=false commit -m a'
Test-Hook $m $onMain block 'git add . && git commit -m "a; b"'
Test-Hook $m $onMain pass 'git status'
Test-Hook $m $onMain pass 'git switch -c docs/1-x'
Test-Hook $m $onMain pass 'gh pr create --base main --body "git commit と main の話"'
# 作業ブランチの上
Test-Hook $m $onBranch pass 'git commit -m "main へ git push しない"'
Test-Hook $m $onBranch pass "git commit -m `"1 行目`ngit push origin main`""
Test-Hook $m $onBranch pass 'git push -u origin feature/1-x && gh pr create --base main'
Test-Hook $m $onBranch pass 'git push -u origin docs/2-main'
Test-Hook $m $onBranch block 'git push origin main'
Test-Hook $m $onBranch block 'git push origin "main"'
Test-Hook $m $onBranch block 'git push origin HEAD:refs/heads/main'
Test-Hook $m $onBranch block 'git push origin +main'
Test-Hook $m $onBranch block 'git push --all origin'
# 場所を移るコマンド（別のリポジトリは対象外）
Test-Hook $m $onMain pass "cd '$onBranch' && git commit -m a"
Test-Hook $m $onBranch pass "git -C '$onMain' commit -m a"
# フックが失敗したら止める
Test-Hook $m $onMain block '' 'not json'

$p = 'block-port-change.ps1'
Test-Hook $p $onBranch pass 'npm run dev'
Test-Hook $p $onBranch pass 'git commit -m "npm run dev --port 3000 は禁止"'
Test-Hook $p $onBranch block 'npm run dev -- --port 3000'
Test-Hook $p $onBranch block 'git status; npm run dev -- --port 3000'
Test-Hook $p $onBranch block '$env:PORT=3000; npm run dev'
Test-Hook $p $onBranch block 'PORT=3000 npm start'
Test-Hook $p $onBranch block '' 'not json'

$q = 'require-pr-checks.ps1'
$OutputEncoding = New-Object System.Text.UTF8Encoding($false) # 日本語を、そのままフックに渡す
$h1 = '## ' + (-join [char[]](0x6587, 0x66F8, 0x306E, 0x78BA, 0x8A8D)) # 文書の確認
$h2 = '## ' + (-join [char[]](0x5931, 0x6557, 0x306E, 0x5834, 0x9762)) # 失敗の場面
$h3 = '## ' + (-join [char[]](0x8981, 0x4EF6, 0x3068, 0x306E, 0x5BFE, 0x5FDC)) # 要件との対応
$full = "Closes #1`n$h3`nok`n$h1`nok`n$h2`nok"
Test-Hook $q $onBranch block "gh pr create --title a --body `"$h1`nok`n$h2`nok`""
$bodyPath = Join-Path $base 'body.md'
[System.IO.File]::WriteAllText($bodyPath, $full)
Test-Hook $q $onBranch pass "gh pr create --title a --body `"$full`""
Test-Hook $q $onBranch pass "gh pr create --title a --body-file '$bodyPath'"
Test-Hook $q $onBranch pass 'gh pr view 1'
Test-Hook $q $onBranch pass 'git commit -m "gh pr create の話"'
Test-Hook $q $onBranch block 'gh pr create --title a --body b'
Test-Hook $q $onBranch block 'gh pr create --fill'
Test-Hook $q $onBranch block "git push && gh pr create --body `"$h1`""
Test-Hook $q $onBranch block "gh pr new --body `"$h2`""
Test-Hook $q $onBranch block '' 'not json'

# terraform apply の前の「以前の手順との違い」。一時フォルダに写しを置いて、設計書を差し替えて試す
$a = 'require-aws-diff.ps1'
$copy = Join-Path $base 'aws'
$script:hookDir = Join-Path $copy '.claude\hooks'
New-Item -ItemType Directory -Path $script:hookDir, (Join-Path $copy 'docs') | Out-Null
Copy-Item (Join-Path $PSScriptRoot $a), (Join-Path $PSScriptRoot 'split-command.ps1') $script:hookDir
$design = Join-Path $copy 'docs\aws-design.md'
$title = '## ' + (-join [char[]](0x4EE5, 0x524D, 0x306E, 0x624B, 0x9806, 0x3068, 0x306E, 0x9055, 0x3044)) # 以前の手順との違い
$today = Get-Date -Format 'yyyy-MM-dd'
Test-Hook $a $onBranch block 'terraform apply tfplan'   # 設計書が無い
[System.IO.File]::WriteAllText($design, "$title (2000-01-01)`n| a |`n")
Test-Hook $a $onBranch block 'terraform apply tfplan'   # 古い日付
[System.IO.File]::WriteAllText($design, "$title ($today)`n## x`n| a |`n")
Test-Hook $a $onBranch block 'terraform apply tfplan'   # 表が無い
Test-Hook $a $onBranch block 'cd terraform && terraform -chdir=x apply -input=false tfplan'
Test-Hook $a $onBranch pass 'terraform destroy'
Test-Hook $a $onBranch pass 'terraform apply -destroy'
Test-Hook $a $onBranch pass 'terraform apply destroy.tfplan'
Test-Hook $a $onBranch pass 'terraform plan -out=tfplan'
Test-Hook $a $onBranch pass 'git commit -m "terraform apply の話"'
[System.IO.File]::WriteAllText($design, "$title ($today)`n`n| a |`n")
Test-Hook $a $onBranch pass 'terraform apply tfplan'
Test-Hook $a $onBranch block '' 'not json'
$script:hookDir = $null

Remove-Item -LiteralPath $base -Recurse -Force
"失敗: $script:failed 件"
if ($script:failed -gt 0) { exit 1 }
