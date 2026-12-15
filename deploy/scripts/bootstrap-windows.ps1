# AI-MaaS - AI Model as a Service Platform
# bootstrap-windows.ps1 -- Windows short-command bootstrap (ASCII only).
#
# Usage (one-liner, mirrors the Linux `curl ... | bash`):
#   powershell -ExecutionPolicy Bypass -Command "irm '<base>/bootstrap-windows.ps1?join=<code>' | iex"
#
# This file MUST stay ASCII-only so that `irm ... | iex` never mis-decodes it.
# It downloads the real UTF-8 installer (served with a BOM) to a temp file and
# runs it via `powershell -File`, which parses Chinese correctly.
# The control plane replaces the URL placeholder below with the real installer URL.

$ErrorActionPreference = 'Continue'
$src = '__MAAS_PS1_URL__'
$dst = Join-Path $env:TEMP 'maas-node-agent.ps1'

try {
  Invoke-WebRequest -UseBasicParsing -Uri $src -OutFile $dst
} catch {
  Write-Host "[error] failed to download installer: $($_.Exception.Message)"
  exit 1
}
if (-not (Test-Path $dst) -or (Get-Item $dst).Length -eq 0) {
  Write-Host "[error] installer download is empty: $dst"
  exit 1
}

# Run the real installer (BOM/UTF-8 handled by -File); forward args such as -Yes.
& powershell -ExecutionPolicy Bypass -File $dst @args
exit $LASTEXITCODE
