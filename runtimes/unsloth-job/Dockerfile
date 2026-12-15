# Unsloth 作业薄封装镜像（NVIDIA 单卡 LoRA/QLoRA）
# 构建上下文为仓库根目录。
# 说明：上游 Unsloth 镜像可能使用较旧 Python；本仓库运行时要求 >=3.12，
# 安装 model-trainer 时使用 --ignore-requires-python（代码兼容 3.10+）。
ARG BASE_IMAGE=unsloth/unsloth:latest
FROM ${BASE_IMAGE}

ENV PYTHONUNBUFFERED=1

WORKDIR /app
COPY runtimes/common /app/runtimes/common
RUN pip install --no-cache-dir --force-reinstall /app/runtimes/common

COPY runtimes/model-trainer /app/runtimes/model-trainer
RUN pip install --no-cache-dir --ignore-requires-python /app/runtimes/model-trainer

WORKDIR /app/runtimes/model-trainer
CMD ["python", "-m", "model_trainer.unsloth_job"]
