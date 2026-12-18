[English](./CONTRIBUTING.md) | [简体中文](./CONTRIBUTING.zh-CN.md)

# Contributing to OpenMaas

Thank you for contributing to OpenMaas.

## Before you start

- Small changes can be submitted directly as a Pull Request.
- For larger features, protocol, or architecture changes, please open an Issue for discussion first.
- Do not submit real secrets, customer data, internal addresses, model weights, or training data.

## Development environment

Recommended:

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

For more complete build and Quickstart instructions, see `QUICKSTART.md` in the repository root.

## Pull requests

- One PR solves one problem.
- Describe the reason for the change, the scope of impact, and how it was verified.
- For UI changes, include screenshots or an explanation.
- Synchronize documentation for protocol, database, or deployment changes.
- Do not force-push reviewed public branches.

## Commit style

Examples:

```text
feat(serving): add endpoint wake-up
fix(admin): use username for password change
docs(release): update quickstart
```

## License

By submitting code, you agree to contribute under the Apache-2.0 license unless explicitly stated otherwise.
