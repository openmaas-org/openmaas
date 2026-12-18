[English](./SECURITY.md) | [简体中文](./SECURITY.zh-CN.md)

# Security Policy

## Supported versions

Security fixes are provided for the latest public `0.2.x` release.

## Reporting a vulnerability

Please do not open a public Issue for security vulnerabilities.

Use one of the following private channels:

- Gitee 仓库的私密安全反馈渠道
- GitHub Security Advisory
- 通过维护者公开资料中的私密联系方式

Please include:

- affected version or commit
- deployment mode: Compose / Helm / source build
- reproduction steps
- impact assessment
- logs with secrets removed

Do not include real tokens, passwords, private keys, customer data, or internal addresses.

## Security model

OpenMaas is a self-hosted platform. The operator is responsible for:

- changing default passwords and tokens
- protecting the host, Docker socket, database, MinIO, registry, and runtime workers
- restricting management and runtime ports
- enabling TLS and network policy for production deployments
- reviewing tenant isolation, RBAC, and audit settings

The default development Compose stack is not hardened for direct public exposure.

## Dependency and model security

Third-party models, datasets, container images, and Python/Java dependencies retain their own licenses and security policies.

OpenMaas does not guarantee the safety of third-party model weights or remote repositories. Operators must verify provenance, license, and integrity before use.
