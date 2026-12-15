/*
 * AI-MaaS - AI Model as a Service Platform
 * Copyright (c) 2026 清如许 <solomonxu@163.com>
 * SPDX-License-Identifier: Apache-2.0
 */

/** 镜像 profile/config/scan JSON 解析工具。 */

export interface ImageConfig {
  env: string[]
  entrypoint: string
  cmd: string
  ports: string[]
  volumes: string[]
  workdir: string
  user: string
}

/** 解析 OCI config JSON 的常用字段。 */
export function parseImageConfig(configJson?: string): ImageConfig | null {
  if (!configJson) return null
  try {
    const c = JSON.parse(configJson).config || {}
    return {
      env: Array.isArray(c.Env) ? c.Env : [],
      entrypoint: Array.isArray(c.Entrypoint) ? c.Entrypoint.join(' ') : '',
      cmd: Array.isArray(c.Cmd) ? c.Cmd.join(' ') : '',
      ports: c.ExposedPorts ? Object.keys(c.ExposedPorts) : [],
      volumes: c.Volumes ? Object.keys(c.Volumes) : [],
      workdir: c.WorkingDir || '',
      user: c.User || ''
    }
  } catch { return null }
}

export interface VulnRow {
  id: string
  pkg: string
  installed: string
  fixed: string
  severity: string
  title: string
}

/** 解析 Trivy 漏洞 JSON。 */
export function parseVulns(scanJson?: string): VulnRow[] {
  if (!scanJson) return []
  try {
    const data = JSON.parse(scanJson)
    const rows: VulnRow[] = []
    for (const r of data.Results || []) {
      for (const v of r.Vulnerabilities || []) {
        rows.push({
          id: v.VulnerabilityID || '—',
          pkg: v.PkgName || '—',
          installed: v.InstalledVersion || '—',
          fixed: v.FixedVersion || '—',
          severity: (v.Severity || 'UNKNOWN').toUpperCase(),
          title: v.Title || ''
        })
      }
    }
    return rows
  } catch { return [] }
}
