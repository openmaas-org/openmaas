<#
  AI-MaaS - AI Model as a Service Platform
  Copyright (c) 2026 清如许 <solomonxu@163.com>
  SPDX-License-Identifier: Apache-2.0

  install-node-agent.ps1 —— Windows 计算节点接入（Docker Desktop/WSL2）
  用法（控制面下发零参数短命令；经 ASCII 引导脚本下载本文件再以 -File 执行，避免中文乱码）：
    powershell -ExecutionPolicy Bypass -Command "irm '<base>/bootstrap-windows.ps1?join=<code>' | iex"
  说明：仅支持 NVIDIA GPU（WSL2 + NVIDIA 驱动 + Docker Desktop 支持 --gpus）；
        AMD/Intel 仅上报主机与型号（可选）。
        若 registry 为 HTTP，脚本会写入 %USERPROFILE%\.docker\daemon.json 的
        insecure-registries 并重启 Docker Desktop（-Yes 或 MAAS_ASSUME_YES=1 跳过确认）。
#>
# Continue（而非 Stop）：避免原生命令 stderr 被合流为 ErrorRecord 时终止脚本；
# 关键失败点均显式检查 $LASTEXITCODE 并 exit。
$ErrorActionPreference = 'Continue'
try { chcp 65001 > $null } catch { }
try { [Console]::OutputEncoding = [Text.Encoding]::UTF8 } catch { }
try { [Console]::InputEncoding = [Text.Encoding]::UTF8 } catch { }
try { $OutputEncoding = [Text.Encoding]::UTF8 } catch { }

# 优先级：环境变量 > 服务端注入默认
if (-not $env:MAAS_CONTROL_HOST -and $INJECTED_CONTROL_HOST) { $env:MAAS_CONTROL_HOST = $INJECTED_CONTROL_HOST }
if (-not $env:MAAS_REGISTRY     -and $INJECTED_REGISTRY)     { $env:MAAS_REGISTRY = $INJECTED_REGISTRY }
if (-not $env:MAAS_REGISTRY_SCHEME -and $INJECTED_REGISTRY_SCHEME) { $env:MAAS_REGISTRY_SCHEME = $INJECTED_REGISTRY_SCHEME }
if (-not $env:MAAS_BOOTSTRAP_TOKEN -and $INJECTED_BOOTSTRAP_TOKEN) { $env:MAAS_BOOTSTRAP_TOKEN = $INJECTED_BOOTSTRAP_TOKEN }
if (-not $env:MAAS_SCRIPT_BASE_URL -and $INJECTED_SCRIPT_BASE_URL) { $env:MAAS_SCRIPT_BASE_URL = $INJECTED_SCRIPT_BASE_URL }
if (-not $env:MAAS_AGENT_IMAGE -and $INJECTED_AGENT_IMAGE) { $env:MAAS_AGENT_IMAGE = $INJECTED_AGENT_IMAGE }
if (-not $env:MAAS_AGENT_VERSION -and $INJECTED_AGENT_VERSION) { $env:MAAS_AGENT_VERSION = $INJECTED_AGENT_VERSION }

$ControlHost = $env:MAAS_CONTROL_HOST
$Registry = if ($env:MAAS_REGISTRY) { $env:MAAS_REGISTRY } else { ($ControlHost -split ':')[0] + ':15000' }
$RegistryScheme = if ($env:MAAS_REGISTRY_SCHEME) { $env:MAAS_REGISTRY_SCHEME } else { 'http' }
$TzName = if ($env:MAAS_TZ) { $env:MAAS_TZ } elseif ($env:TZ) { $env:TZ } else { 'Asia/Shanghai' }
# 作业事件上报（F8）：默认控制面主机 + 18083（training 内部接口）
$TrainingUrl = if ($env:MAAS_TRAINING_URL) { $env:MAAS_TRAINING_URL } else { "http://" + ($ControlHost -split ':')[0] + ":18083" }
$InternalToken = if ($env:MAAS_INTERNAL_TOKEN) { $env:MAAS_INTERNAL_TOKEN } elseif ($INJECTED_INTERNAL_TOKEN) { $INJECTED_INTERNAL_TOKEN } else { '' }
$Token = $env:MAAS_BOOTSTRAP_TOKEN
if (-not $ControlHost) { throw "缺少控制面地址（MAAS_CONTROL_HOST 或 join 注入）" }
if (-not $Token) { throw "缺少 bootstrap token（MAAS_BOOTSTRAP_TOKEN 或 join 注入）" }
# 跳过交互确认：-Yes（powershell -File ... -Yes 经 $args 传入）或 MAAS_ASSUME_YES=1
$AssumeYes = ($env:MAAS_ASSUME_YES -eq '1') -or ($args -contains '-Yes')

Write-Host "=========================================="
Write-Host "  节点代理安装（Windows / Docker Desktop）"
Write-Host "  控制面地址 : $ControlHost"
Write-Host "  镜像仓库   : $Registry"
Write-Host "=========================================="

if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
  throw "未检测到 Docker（请安装 Docker Desktop 并启用 WSL2）"
}
Write-Host ("Docker: " + (docker --version))
Write-Host ("架构   : " + $env:PROCESSOR_ARCHITECTURE)

# ---- 主机信息 ----
$os = (Get-CimInstance Win32_OperatingSystem).Caption
$cpu = (Get-CimInstance Win32_Processor | Select-Object -First 1).Name
$cores = (Get-CimInstance Win32_Processor | Measure-Object NumberOfLogicalProcessors -Sum).Sum
$memTotalKb = (Get-CimInstance Win32_OperatingSystem).TotalVisibleMemorySize
$memFreeKb = (Get-CimInstance Win32_OperatingSystem).FreePhysicalMemory
$disk = Get-CimInstance Win32_LogicalDisk -Filter "DeviceID='C:'"
$ip = (Get-NetIPAddress -AddressFamily IPv4 | Where-Object { $_.IPAddress -notlike '127.*' -and $_.PrefixOrigin -ne 'WellKnown' } | Select-Object -First 1).IPAddress

# ---- GPU（健壮探测：NVIDIA 指标，其他仅型号） ----
$hasNvidia = $false
$gpuName = ""
$gpuVendor = "other"
if (Get-Command nvidia-smi -ErrorAction SilentlyContinue) {
  try {
    $gpuName = (& nvidia-smi --query-gpu=name --format=csv,noheader 2>$null | Select-Object -First 1)
    if ($gpuName) { $hasNvidia = $true; $gpuVendor = "nvidia" }
  } catch { }
}
if (-not $gpuName) {
  try {
    $vc = Get-CimInstance Win32_VideoController | Select-Object -First 1
    if ($vc) {
      $gpuName = $vc.Name
      $compat = "$($vc.AdapterCompatibility)"
      if ($compat -match 'NVIDIA') { $gpuVendor = "nvidia" }
      elseif ($compat -match 'AMD|Advanced Micro') { $gpuVendor = "amd" }
      elseif ($compat -match 'Intel') { $gpuVendor = "intel" }
      else { $gpuVendor = "other" }
    }
  } catch { }
}
$vendor = if ($hasNvidia) { "nvidia" } else { $gpuVendor }

# ---- 节点 ID ----
$machine = (Get-ItemProperty 'HKLM:\SOFTWARE\Microsoft\Cryptography' -Name MachineGuid).MachineGuid
$sha = [System.Security.Cryptography.SHA256]::Create()
$hash = ($sha.ComputeHash([Text.Encoding]::UTF8.GetBytes("$machine$gpuName")) | ForEach-Object { $_.ToString('x2') }) -join ''
$nodeId = if ($env:MAAS_NODE_ID) { $env:MAAS_NODE_ID } else { $hash.Substring(0, 12) }
$nodeName = if ($env:MAAS_NODE_NAME) { $env:MAAS_NODE_NAME } else { $env:COMPUTERNAME }
Write-Host "[1/3] 节点 ID=$nodeId（名称=$nodeName）"

# ---- TLS registry 信任（https 模式；导入受信任根并重启 Docker Desktop） ----
function Enable-RegistryTrustTls {
  $caUrl = "http://$ControlHost/api/v1/nodes/install-script/ca.crt"
  $caFile = Join-Path $env:TEMP 'maas-registry-ca.crt'
  try {
    Invoke-WebRequest -UseBasicParsing -Uri $caUrl -OutFile $caFile
  } catch {
    Write-Host "[warn] 无法下载 CA：$caUrl（$($_.Exception.Message)）"
    return $false
  }
  $imported = $false
  try {
    Import-Certificate -FilePath $caFile -CertStoreLocation 'Cert:\LocalMachine\Root' | Out-Null
    $imported = $true
    Write-Host "[info] 已将 CA 导入 LocalMachine\Root"
  } catch {
    try {
      Import-Certificate -FilePath $caFile -CertStoreLocation 'Cert:\CurrentUser\Root' | Out-Null
      $imported = $true
      Write-Host "[info] 已将 CA 导入 CurrentUser\Root"
    } catch {
      Write-Host "[warn] CA 导入失败（LocalMachine 需管理员权限）"
    }
  }
  if (-not $imported) { return $false }
  # 重启 Docker Desktop 使 WSL2 VM 同步主机受信证书
  $exe = Join-Path $env:ProgramFiles 'Docker\Docker\Docker Desktop.exe'
  Get-Process 'Docker Desktop' -ErrorAction SilentlyContinue | Stop-Process -Force
  Start-Sleep -Seconds 5
  if (Test-Path $exe) { Start-Process $exe | Out-Null } else { return $false }
  for ($i = 0; $i -lt 40; $i++) {
    Start-Sleep -Seconds 3
    docker info *> $null
    if ($LASTEXITCODE -eq 0) { return $true }
  }
  return $false
}

# ---- insecure registry 保障（HTTP registry；仅非 localhost 需要） ----
function Test-RegistryInsecureConfigured {
  try {
    $out = (docker info 2>$null | Out-String)
    return ($out -match [Regex]::Escape($Registry))
  } catch { return $false }
}

function Enable-InsecureRegistry {
  $regHost = ($Registry -split '/')[0]
  if ($regHost -match '^(localhost|127\.0\.0\.1)(:\d+)?$') { return $true }
  if (-not $AssumeYes) {
    $ans = Read-Host "即将写入 daemon.json 并在需要时重启 Docker Desktop（可能中断容器），确认？[y/N]"
    if ($ans -notmatch '^[Yy]$') {
      Write-Host "[warn] 已跳过自动配置；请在 Docker Desktop → Settings → Docker Engine 添加后重试"
      return $false
    }
  }
  $daemonPath = Join-Path $env:USERPROFILE '.docker\daemon.json'
  $daemonDir = Split-Path $daemonPath
  if (-not (Test-Path $daemonDir)) { New-Item -ItemType Directory -Path $daemonDir | Out-Null }
  $data = [ordered]@{}
  if (Test-Path $daemonPath) {
    Copy-Item $daemonPath "$daemonPath.bak" -Force
    try {
      $obj = Get-Content $daemonPath -Raw | ConvertFrom-Json
      $obj.PSObject.Properties | ForEach-Object { $data[$_.Name] = $_.Value }
    } catch { $data = [ordered]@{} }
  }
  $list = @()
  if ($data.Contains('insecure-registries')) { $list = @($data['insecure-registries']) }
  if ($list -notcontains $regHost) { $list += $regHost }
  $data['insecure-registries'] = $list
  $text = ($data | ConvertTo-Json -Depth 10)
  # 无 BOM 写入（Docker 解析 daemon.json 不接受 BOM）
  [System.IO.File]::WriteAllText($daemonPath, $text, (New-Object System.Text.UTF8Encoding($false)))
  Write-Host "[info] 已写入 $daemonPath 的 insecure-registries: $regHost"
  # 重启 Docker Desktop 并等待就绪
  $exe = Join-Path $env:ProgramFiles 'Docker\Docker\Docker Desktop.exe'
  Get-Process 'Docker Desktop' -ErrorAction SilentlyContinue | Stop-Process -Force
  Start-Sleep -Seconds 5
  if (Test-Path $exe) { Start-Process $exe | Out-Null }
  else { Write-Host "[warn] 未找到 Docker Desktop.exe，请手动重启 Docker Desktop"; return $false }
  for ($i = 0; $i -lt 40; $i++) {
    Start-Sleep -Seconds 3
    docker info *> $null
    if ($LASTEXITCODE -eq 0) { Write-Host "[info] Docker Desktop 已就绪"; return $true }
  }
  Write-Host "[warn] 等待 Docker Desktop 就绪超时，请手动确认后重试"
  return $false
}

function Show-RegistryGuidance {
  $regHost = ($Registry -split '/')[0]
  Write-Host ""
  Write-Host "[error] 无法拉取镜像 $image"
  Write-Host "请任选其一后重试："
  Write-Host "  1) Docker Desktop → Settings → Docker Engine 添加并 Apply & Restart："
  Write-Host ("     { ""insecure-registries"": [""" + $regHost + """] }")
  Write-Host "  2) 本机开发：registry 与本机同机时改用 localhost（免配）"
  Write-Host "  3) 使用 HTTPS 私有 registry（或为当前 HTTP registry 配证书）"
}

# ---- 拉取镜像（唯一事实源：控制面注入的 INJECTED_AGENT_IMAGE；env 可覆盖；禁止硬编码版本）----
$image = if ($env:MAAS_NODE_AGENT_IMAGE) { $env:MAAS_NODE_AGENT_IMAGE }
  elseif ($env:MAAS_AGENT_IMAGE) { $env:MAAS_AGENT_IMAGE }
  elseif ($env:MAAS_AGENT_VERSION) { "$Registry/maas/node-agent:$($env:MAAS_AGENT_VERSION)" }
  else { $null }
if (-not $image) {
  Write-Host "[error] 未获取到 node-agent 镜像（控制面应通过 join 命令注入 MAAS_AGENT_IMAGE；也可用环境变量 MAAS_AGENT_IMAGE 指定）"
  exit 1
}
$imageRef = ($image -split '@')[0]
$agentVersion = ($imageRef -split ':')[-1]
Write-Host "[2/3] 拉取镜像 $image"
if ($RegistryScheme -eq 'https') {
  Write-Host "[info] TLS registry：安装 CA 信任（导入受信任根并重启 Docker Desktop）..."
  if (-not (Enable-RegistryTrustTls)) { Write-Host "[warn] CA 信任未完成，将尝试直接拉取" }
} elseif (-not (Test-RegistryInsecureConfigured)) {
  Write-Host "[warn] Docker 未信任 HTTP registry $Registry（自更新会失败），尝试配置 insecure-registries ..."
  Enable-InsecureRegistry | Out-Null
}
docker pull $image
if ($LASTEXITCODE -ne 0) {
  if ($RegistryScheme -eq 'https' -and -not (Test-RegistryInsecureConfigured)) {
    # TLS 信任失败 → 回退 insecure-registries（测试/兼容场景）
    Write-Host "[warn] HTTPS 信任拉取失败，回退 insecure-registries ..."
    if (Enable-InsecureRegistry) { docker pull $image }
  }
  if ($LASTEXITCODE -ne 0) {
    if (Test-RegistryInsecureConfigured) {
      Write-Host "[warn] 已信任 $Registry 但仍拉取失败，请检查网络/代理与镜像是否存在"
      Show-RegistryGuidance
      exit 1
    }
    Write-Host "[warn] 拉取失败，尝试自动配置 insecure-registries（HTTP registry 常见原因）..."
    if ((Enable-InsecureRegistry) -and (Test-RegistryInsecureConfigured)) { docker pull $image }
    if ($LASTEXITCODE -ne 0) {
      Show-RegistryGuidance
      exit 1
    }
  }
}

# ---- 启动 ----
$digest = (docker inspect --format '{{index .RepoDigests 0}}' $image 2>$null)
$runArgs = @(
  'run','-d','--name','maas-node-agent','--restart','unless-stopped',
  '-e',"MAAS_HUB_URL=ws://$ControlHost/ws/node-agent",
  '-e',"MAAS_BOOTSTRAP_TOKEN=$Token",
  '-e',"MAAS_NODE_ID=$nodeId",
  '-e',"MAAS_NODE_NAME=$nodeName",
  '-e','MAAS_TENANT_ID=0',
  '-e',"TZ=$TzName",
  '-e',"MAAS_TZ=$TzName",
  '-e',"MAAS_TRAINING_URL=$TrainingUrl",
  '-e',"MAAS_INTERNAL_TOKEN=$InternalToken",
  '-e',"MAAS_VENDOR=$vendor",
  '-e',"MAAS_AGENT_IMAGE=$image",
  '-e',"MAAS_AGENT_VERSION=$agentVersion",
  '-e',"MAAS_AGENT_IMAGE_DIGEST=$digest",
  '-e',"MAAS_GPU_NAME=$gpuName",
  '-e',"MAAS_OS=$os",
  '-e',"MAAS_CPU_MODEL=$cpu",
  '-e',"MAAS_CPU_CORES=$cores",
  '-e',"MAAS_MEM_TOTAL_BYTES=$($memTotalKb * 1024)",
  '-e',"MAAS_MEM_FREE_BYTES=$($memFreeKb * 1024)",
  '-e',"MAAS_DISK_TOTAL_BYTES=$($disk.Size)",
  '-e',"MAAS_DISK_FREE_BYTES=$($disk.FreeSpace)",
  '-e',"MAAS_IP_ADDRESS=$ip",
  '-e',"MAAS_JOB_CGROUP_PARENT=$($env:MAAS_JOB_CGROUP_PARENT)",
  '-e',"MAAS_JOB_CPUSET_CPUS=$($env:MAAS_JOB_CPUSET_CPUS)",
  '-e',"MAAS_JOB_NO_SWAP=$(if ($env:MAAS_JOB_NO_SWAP) { $env:MAAS_JOB_NO_SWAP } else { 'true' })",
  '-e',"MAAS_JOB_CPU_SHARES=$(if ($env:MAAS_JOB_CPU_SHARES) { $env:MAAS_JOB_CPU_SHARES } else { '256' })",
  '-e',"MAAS_JOB_PIDS_LIMIT=$(if ($env:MAAS_JOB_PIDS_LIMIT) { $env:MAAS_JOB_PIDS_LIMIT } else { '2048' })",
  '-e',"MAAS_JOB_SHM_SIZE_BYTES=$(if ($env:MAAS_JOB_SHM_SIZE_BYTES) { $env:MAAS_JOB_SHM_SIZE_BYTES } else { '2147483648' })",
  '-e',"MAAS_JOB_OOM_SCORE_ADJ=$(if ($env:MAAS_JOB_OOM_SCORE_ADJ) { $env:MAAS_JOB_OOM_SCORE_ADJ } else { '500' })",
  '-e',"MAAS_JOB_INIT=$(if ($env:MAAS_JOB_INIT) { $env:MAAS_JOB_INIT } else { 'true' })",
  '-e',"MAAS_JOB_LOG_MAX_SIZE=$(if ($env:MAAS_JOB_LOG_MAX_SIZE) { $env:MAAS_JOB_LOG_MAX_SIZE } else { '50m' })",
  '-e',"MAAS_JOB_LOG_MAX_FILE=$(if ($env:MAAS_JOB_LOG_MAX_FILE) { $env:MAAS_JOB_LOG_MAX_FILE } else { '3' })",
  '-e',"MAAS_BUILD_CGROUP_PARENT=$($env:MAAS_BUILD_CGROUP_PARENT)",
  '-v','/var/run/docker.sock:/var/run/docker.sock',
  '-v','maas-logs:/var/log/maas'
)
if ($env:MAAS_AGENT_CGROUP_PARENT) { $runArgs += @('--cgroup-parent', $env:MAAS_AGENT_CGROUP_PARENT) }
if ($hasNvidia) { $runArgs += @('--gpus','all') }   # 仅 NVIDIA 透传 GPU
$runArgs += $image
Write-Host "[3/3] 启动 node-agent"
docker rm -f maas-node-agent 2>$null | Out-Null
& docker @runArgs
if ($LASTEXITCODE -ne 0) {
  Write-Host "[error] 启动 node-agent 失败，请检查上方错误信息"
  exit 1
}

Start-Sleep -Seconds 3
$running = (docker inspect -f '{{.State.Running}}' maas-node-agent 2>$null)
if ($running -eq 'true') {
  Write-Host "[4/4] ✅ 接入成功"
  Write-Host "      节点 ID  : $nodeId"
  Write-Host "      节点名称 : $nodeName"
  Write-Host "      查看位置 : 基础设施 → 计算节点"
} else {
  Write-Host "[error] node-agent 容器未运行，查看日志：docker logs -f maas-node-agent"
  exit 1
}
