[简体中文](./CONTRIBUTING.zh-CN.md) | [English](./CONTRIBUTING.md)

# Contributing to OpenMaas

感谢参与 OpenMaas。

## Before you start

- 小改动可以直接提交 Pull Request。
- 较大功能、协议或架构变更请先开 Issue 讨论。
- 不要提交真实密钥、客户数据、内网地址、模型权重或训练数据。

## Development environment

推荐：

```text
Java 17
Maven 3.9+
Node.js 22
Python 3.12
Docker 24+
Docker Compose v2
```

## Local checks

```bash
mvn -q test
cd maas-web && npm ci && npm run typecheck && npm run i18n:audit
python3 -m pytest runtimes/common -q
```

更完整的构建与 Quickstart 说明见仓库根 `QUICKSTART.md`。

## Pull requests

- 一个 PR 解决一个问题。
- 描述变更原因、影响范围、验证方式。
- UI 变更请附截图或说明。
- 协议、数据库、部署变更请同步文档。
- 不要 force-push 已评审的公共分支。

## Commit style

示例：

```text
feat(serving): add endpoint wake-up
fix(admin): use username for password change
docs(release): update quickstart
```

## License

提交代码即表示同意以 Apache-2.0 许可证贡献，除非另有明确说明。
