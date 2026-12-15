# maas-dataset CLI

AI-MaaS 数据集上传命令行：把本地文件/目录**分片直传**（预签名 + 断点续传）到平台数据集。

## 安装

```bash
pip install -e 'runtimes/dataset-cli'
```

## 使用

```bash
# 用令牌
maas-dataset push ./data --dataset-id 123 --gateway http://<host>:18080 --token <TOKEN>

# 用户名密码登录（或 env MAAS_USERNAME/MAAS_PASSWORD）
maas-dataset push ./data --dataset my-dataset --register --username admin --password admin

# 过滤 + 并发 + 断点续传 + sha256
maas-dataset push ./data --dataset-id 123 \
  --include '*.jsonl' --exclude 'tmp/*' --concurrency 8 --sha256
```

## 参数（push）

| 参数 | 说明 |
|---|---|
| `--gateway` | 网关地址（env `MAAS_GATEWAY`，默认 `http://localhost:18080`） |
| `--token` | 访问令牌（env `MAAS_TOKEN`） |
| `--username/--password` | 登录用户名/口令（env `MAAS_USERNAME/MAAS_PASSWORD`） |
| `--dataset-id` | 目标数据集 ID |
| `--dataset` | 目标数据集名称；不存在时配合 `--register` 自动登记 |
| `--register` | 自动登记数据集（origin 默认 `local`） |
| `--include/--exclude` | glob 过滤（可多次） |
| `--concurrency` | 文件并发数（默认 4） |
| `--part-size` | 分片大小（默认 16MiB） |
| `--no-resume` | 关闭断点续传（默认开启，状态在 `~/.maas/uploads/`） |
| `--sha256` | 计算并上报文件 sha256 |
| `--dry-run` / `--yes` | 仅列出 / 跳过确认 |

## 说明

- 大文件走**分片预签名直传**；小文件走整对象预签名 PUT；分片 ETag 持久化以支持**跨运行续传**。
- 全部完成后调用 `finalize`：后端校验**对象存在且大小一致**后写清单并置数据集 `available`。
- 前置条件：客户端能访问网关与 `MINIO_PUBLIC_ENDPOINT`（对外可达的 MinIO）。
- 亦可 `maas-dataset ls --keyword <名称>` 列出数据集。
