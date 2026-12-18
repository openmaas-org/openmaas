[English](./08-security-access.en.md) | [简体中文](./08-security-access.md)

# 08 Security and Access

> Covers: secrets, passwords, TLS, CORS, public exposure, RBAC, auditing.
> Back to: [FAQ Index](./README.en.md)

## 8.1 `.env.quickstart` Must Not Be Committed

Quickstart generates:

```text
deploy/docker-compose/.env.quickstart
```

It contains:

```text
Database password
MinIO secret key
Administrator password
JWT secret
Internal token
Registry secret
```

Check:

```bash
git check-ignore -v deploy/docker-compose/.env.quickstart
```

If it is not ignored, fix `.gitignore` immediately and do not commit it.

## 8.2 Initial Administrator Password

```bash
grep '^ADMIN_INITIAL_PASSWORD=' deploy/docker-compose/.env.quickstart
```

Change it immediately after the first login.
Do not write passwords into READMEs, issues, screenshots, or chat logs.

## 8.3 Token Leak

If a token has already been committed:

1. Revoke it on the platform immediately.
2. Generate a new token.
3. Clean up Git history.
4. Check CI logs and build caches.

Placeholder:

```text
To be added:
- Git history cleanup
- GitHub/Gitee Secret Scanning
- CI credential rotation
```

## 8.4 TLS Certificates

Placeholder:

```text
To be added:
- Reverse proxy TLS
- MinIO TLS
- Internal registry TLS
- Certificate renewal
- Enterprise CA
```

## 8.5 CORS

For MinIO CORS configuration, see [05 Dependencies](./05-dependencies.en.md).

Principles:

- Only allow actual frontend origins.
- Do not set production CORS to `*`.
- For LAN deployments, update both `MINIO_API_CORS_ALLOW_ORIGIN` and `VITE_ALLOWED_HOSTS`.

## 8.6 Public Exposure

Default Quickstart is only suitable for local verification.

Before public deployment, confirm at least:

```text
- Change default passwords
- Enable TLS
- Restrict PostgreSQL / Redis / Nacos ports
- Configure firewall
- Configure backups
- Disable unnecessary profiles
```

## 8.7 RBAC / Multi-Tenancy

Placeholder:

```text
To be added:
- Tenant isolation
- Platform administrator
- API Key
- Audit logs
```

## 8.8 Secret Rotation (Placeholder)

```text
To be added:
- JWT secret rotation
- MinIO secret rotation
- Database password rotation
- Internal token rotation
- Zero-downtime rotation process
```

## 8.9 Security Reports

Do not disclose sensitive details publicly when reporting security issues.
Use the repository's SECURITY process or contact the maintainers through a private channel.

## Related

- [02 Network and Registries](./02-network-registry.en.md)
- [05 Dependencies](./05-dependencies.en.md)
- [10 Appendix](./10-appendix.en.md)
