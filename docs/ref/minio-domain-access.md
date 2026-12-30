[简体中文](./minio-domain-access.md) | [English](./minio-domain-access.en.md)

# 对象存储（Silo，MinIO 兼容）域名访问（LAN/VPN）

> 目标：浏览器通过 `web.example.com` 访问平台，通过 `minio.example.com` 直读/直传对象存储（Silo）。

## 1. 地址分层

```text
服务端内部：
MINIO_ENDPOINT=http://minio:9000

浏览器：
MINIO_PUBLIC_ENDPOINT=http://minio.example.com:19000
```

`MINIO_PUBLIC_ENDPOINT` 只用于生成预签名 URL；服务端不需要解析该域名，**浏览器客户端必须能解析**。

## 2. DNS

LAN DNS 与 VPN Split DNS 都必须包含：

```text
web.example.com    -> 平台入口
minio.example.com  -> 对象存储（Silo）入口
```

VPN 需要允许到对象存储（Silo）端口的路由。容器内 `extra_hosts` 不能替代浏览器 DNS。

## 3. CORS

对象存储（Silo）：

```text
MINIO_API_CORS_ALLOW_ORIGIN=http://web.example.com,http://web.example.com:5173,http://web.example.com:18080,http://192.0.2.10:5173,http://192.0.2.10:18080,http://192.0.2.10:5173,http://maas.example.com:18080,http://localhost:5173,http://127.0.0.1:5173
```

CORS origin 是 **平台前端 origin**，不是对象存储服务自己。

## 4. HTTP / HTTPS

当前 maas-web 使用 HTTP，因此使用：

```text
MINIO_PUBLIC_ENDPOINT=http://minio.example.com:19000
MINIO_SERVER_URL=http://minio.example.com:19000
MINIO_BROWSER_REDIRECT_URL=http://minio.example.com:19001
```

不要用 `http://minio.example.com:19000/` 根路径判断服务是否正常，S3 API 根路径返回 403 是正常行为。使用：

```text
http://minio.example.com:19000/minio/health/live
```

后续如果 web 切 HTTPS，对象存储（Silo）也必须使用 HTTPS，避免混合内容。

## 5. 服务覆盖

以下服务使用预签名 URL，必须注入 `MINIO_PUBLIC_ENDPOINT`：

- dataset-service
- model-service
- artifact-service
- file-service
- speech-service
- chat-service（预留）

runtimes/worker 只使用服务端内部地址，不需要公开域名。

## 6. 验证

从 LAN 客户端和 VPN 客户端分别执行：

```bash
nslookup web.example.com
nslookup minio.example.com
curl -I http://minio.example.com:19000/minio/health/live
```

页面验证：

- 数据集图片/PDF/文本预览
- 制品文件预览
- 基座文件预览
- 语音试听/下载
- 数据集大文件直传

浏览器控制台不应出现 CORS 或 mixed content 错误。

## 7. 故障定位

| 现象 | 优先检查 |
|---|---|
| 预览空白 | 浏览器能否 DNS 解析 `minio.example.com` |
| 403 SignatureDoesNotMatch | `MINIO_PUBLIC_ENDPOINT` 与反代 Host/路径不一致 |
| CORS 错误 | `MINIO_API_CORS_ALLOW_ORIGIN` 是否包含实际前端 origin |
| Mixed Content | 前端 HTTPS，对象存储（Silo）仍为 HTTP |
| 语音文件不可达 | speech-service 是否注入 `MINIO_PUBLIC_ENDPOINT` |
| 浏览器能打开直链但页面空白 | 前端媒体 `@error` 状态或 CSP |

## 8. 多套对象存储实例

同一宿主机可能存在多套对象存储实例：

```text
maas-minio   19000/19001  平台
minio        9000/9001    其他项目
milvus-minio 9200/9201    Milvus
```

平台只应使用 `maas-minio`（Silo，兼容容器名）的 19000/19001。其他对象存储实例不要绑定 `0.0.0.0:9000/9001`，否则 VPN 用户可能误访问到错误实例并跳转到其 Console。

## 9. 禁止事项

- 不要把 `minio:9000` 作为浏览器地址。
- 不要只在容器 `extra_hosts` 中配置域名就认为浏览器可用。
- 不要在 HTTPS 前端下使用 HTTP 对象存储。
- 不要在预签名客户端前面增加会重写路径的反向代理。

## 9. Web 域名访问

Vite 开发服务器默认拒绝未知 Host，`web.example.com` 会返回 403，表现为页面提示失败或无响应。

`maas-web/vite.config.ts` 默认放行：

```text
.maas.internal
localhost
127.0.0.1
```

自定义域名时设置：

```text
VITE_ALLOWED_HOSTS=.maas.internal,web.example.com,localhost,127.0.0.1
```

验证：

```bash
curl -I http://web.example.com:5173/
```

应返回 200，而不是 `Blocked request. This host is not allowed.`
