[English](./minio-domain-access.en.md) | [简体中文](./minio-domain-access.md)

# Object Storage (Silo, MinIO-Compatible) Domain Access (LAN/VPN)

> Goal: Browsers access the platform via `web.example.com` and read/upload directly to object storage (Silo) via `minio.example.com`.

## 1. Address Layering

```text
服务端内部：
MINIO_ENDPOINT=http://minio:9000

浏览器：
MINIO_PUBLIC_ENDPOINT=http://minio.example.com:19000
```

`MINIO_PUBLIC_ENDPOINT` is only used to generate presigned URLs; the server does not need to resolve this domain, but **browser clients must be able to resolve it**.

## 2. DNS

Both LAN DNS and VPN Split DNS must include:

```text
web.example.com    -> 平台入口
minio.example.com  -> Object storage (Silo) endpoint
```

The VPN needs to allow routes to the object storage (Silo) port. Container `extra_hosts` cannot replace browser DNS.

## 3. CORS

Object storage (Silo):

```text
MINIO_API_CORS_ALLOW_ORIGIN=http://web.example.com,http://web.example.com:5173,http://web.example.com:18080,http://192.0.2.10:5173,http://192.0.2.10:18080,http://192.0.2.10:5173,http://maas.example.com:18080,http://localhost:5173,http://127.0.0.1:5173
```

The CORS origin is the **platform frontend origin**, not the object storage itself.

## 4. HTTP / HTTPS

Currently maas-web uses HTTP, so use:

```text
MINIO_PUBLIC_ENDPOINT=http://minio.example.com:19000
MINIO_SERVER_URL=http://minio.example.com:19000
MINIO_BROWSER_REDIRECT_URL=http://minio.example.com:19001
```

Do not use the root path `http://minio.example.com:19000/` to check service health; S3 API returning 403 on the root path is normal behavior. Use:

```text
http://minio.example.com:19000/minio/health/live
```

If the web frontend switches to HTTPS later, object storage (Silo) must also use HTTPS to avoid mixed content.

## 5. Service Coverage

The following services use presigned URLs and must inject `MINIO_PUBLIC_ENDPOINT`:

- dataset-service
- model-service
- artifact-service
- file-service
- speech-service
- chat-service (reserved)

runtimes/worker only use the server-internal address and do not need a public domain.

## 6. Verification

Run the following from both a LAN client and a VPN client:

```bash
nslookup web.example.com
nslookup minio.example.com
curl -I http://minio.example.com:19000/minio/health/live
```

Page verification:

- Dataset image/PDF/text preview
- Artifact file preview
- Base model file preview
- Speech playback/download
- Large dataset file direct upload

The browser console should show no CORS or mixed content errors.

## 7. Troubleshooting

| Symptom | Check first |
|---|---|
| Blank preview | Whether the browser can DNS-resolve `minio.example.com` |
| 403 SignatureDoesNotMatch | Whether `MINIO_PUBLIC_ENDPOINT` matches the reverse proxy Host/path |
| CORS error | Whether `MINIO_API_CORS_ALLOW_ORIGIN` includes the actual frontend origin |
| Mixed Content | Frontend is HTTPS while object storage (Silo) is still HTTP |
| Audio file unreachable | Whether speech-service injects `MINIO_PUBLIC_ENDPOINT` |
| Direct link opens in browser but page is blank | Frontend media `@error` state or CSP |

## 8. Multiple Object Storage Instances

Multiple object storage instances may coexist on the same host:

```text
maas-minio   19000/19001  平台
minio        9000/9001    其他项目
milvus-minio 9200/9201    Milvus
```

The platform should only use `maas-minio` (Silo; compatible container name) on 19000/19001. Other object storage instances should not bind `0.0.0.0:9000/9001`, otherwise VPN users may mistakenly access the wrong instance and be redirected to its Console.

## 9. Prohibitions

- Do not use `minio:9000` as a browser address.
- Do not assume the browser can use the domain just by configuring it in container `extra_hosts`.
- Do not use HTTP object storage under an HTTPS frontend.
- Do not add a reverse proxy that rewrites paths in front of presigned URL clients.

## 9. Web Domain Access

The Vite dev server rejects unknown Hosts by default; `web.example.com` returns 403, appearing as a page failure or no response.

`maas-web/vite.config.ts` allows by default:

```text
.maas.internal
localhost
127.0.0.1
```

For custom domains, set:

```text
VITE_ALLOWED_HOSTS=.maas.internal,web.example.com,localhost,127.0.0.1
```

Verify:

```bash
curl -I http://web.example.com:5173/
```

It should return 200, not `Blocked request. This host is not allowed.`
