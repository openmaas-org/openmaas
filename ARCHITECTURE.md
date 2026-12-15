# OpenMaas Architecture

OpenMaas is a self-hosted, base-model-agnostic platform for model training, inference, evaluation and governance.

```mermaid
flowchart TB
  UI[Vue 3 Web] --> GW[Spring Cloud Gateway]
  GW --> SVC[Java services]
  SVC --> PS[pipeline-service]
  SVC --> RT[Python runtimes]
  RT --> INFRA[PostgreSQL · MinIO · Redis · Nacos]
  PS --> INFRA
  SVC --> DOMAIN[Base model · Dataset · Training · Artifact · Serving · Eval]
```

## Main layers

- `maas-web`: operator console and model experience UI.
- `maas-gateway`: REST/WebSocket entry, authentication, routing and limits.
- `maas-services`: Java business services using COLA-style layering.
- `runtimes`: Python pullers, trainers, inference workers, compressors and dataset runtimes.
- `deploy`: Docker Compose, Helm, node/runtime deployment and image catalogs.

## Data and control planes

- PostgreSQL stores service metadata.
- MinIO stores model files, datasets, artifacts and application outputs.
- Redis provides caching, sessions and events.
- Nacos provides service discovery and configuration.
- WebSocket runtime hub connects control-plane services to Python workers.

## Documentation

Public documentation is maintained in the OpenMaas documentation site. This source repository keeps only the minimum architecture and startup documentation.

## Security boundary

The management plane, Docker socket, runtime workers, registry and object storage are trusted infrastructure. Do not expose them directly to the public Internet without TLS, authentication and network restrictions.
