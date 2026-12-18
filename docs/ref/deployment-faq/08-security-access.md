[简体中文](./08-security-access.md) | [English](./08-security-access.en.md)

# 08 安全与访问

> 覆盖：密钥、密码、TLS、CORS、公网暴露、RBAC、审计。
> 返回：[FAQ 索引](./README.md)

## 8.1 `.env.quickstart` 不能提交

Quickstart 会生成：

```text
deploy/docker-compose/.env.quickstart
```

其中包含：

```text
数据库密码
MinIO 密钥
管理员密码
JWT 密钥
内部 Token
registry 密钥
```

检查：

```bash
git check-ignore -v deploy/docker-compose/.env.quickstart
```

如果未被忽略，立即修正 `.gitignore`，不要提交。

## 8.2 初始管理员密码

```bash
grep '^ADMIN_INITIAL_PASSWORD=' deploy/docker-compose/.env.quickstart
```

首次登录后立即修改。
不要把密码写入 README、Issue、截图或聊天记录。

## 8.3 Token 泄漏

如果 Token 已提交：

1. 立即到平台吊销。
2. 生成新 Token。
3. 清理 Git 历史。
4. 检查 CI 日志和构建缓存。

占位：

```text
待补充：
- Git 历史清理
- GitHub/Gitee Secret Scanning
- CI 凭据轮换
```

## 8.4 TLS 证书

占位：

```text
待补充：
- 反向代理 TLS
- MinIO TLS
- 内部 registry TLS
- 证书续期
- 企业 CA
```

## 8.5 CORS

MinIO CORS 配置见 [05 依赖组件](./05-dependencies.md)。

原则：

- 只允许实际前端来源。
- 不要把生产 CORS 设置为 `*`。
- 局域网部署时同时更新 `MINIO_API_CORS_ALLOW_ORIGIN` 和 `VITE_ALLOWED_HOSTS`。

## 8.6 公网暴露

默认 Quickstart 只适合本机验证。

公网部署前至少确认：

```text
- 修改默认密码
- 启用 TLS
- 限制 PostgreSQL / Redis / Nacos 端口
- 配置防火墙
- 配置备份
- 关闭不必要 profile
```

## 8.7 RBAC / 多租户

占位：

```text
待补充：
- 租户隔离
- 平台管理员
- API Key
- 审计日志
```

## 8.8 密钥轮换（占位）

```text
待补充：
- JWT 密钥轮换
- MinIO 密钥轮换
- 数据库密码轮换
- 内部 Token 轮换
- 不停机轮换流程
```

## 8.9 安全报告

提交安全问题时不要公开敏感细节。
使用仓库的 SECURITY 流程或私密渠道联系维护者。

## 相关

- [02 网络与镜像源](./02-network-registry.md)
- [05 依赖组件](./05-dependencies.md)
- [10 附录](./10-appendix.md)
