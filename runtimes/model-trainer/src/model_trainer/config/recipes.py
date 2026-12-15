# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""配方 → 运行时组件绑定：由 trainerId 选择 model/dataset loader 与 strategy。

容器化作业经 env ``MAAS_TRAINER_ID`` 传入配方 ID（trainers.yaml）。未登记的配方走默认
（hf/hf/text）。SPI 注册表保证新配方只需在此登记一行 + 新增实现模块。
"""

from __future__ import annotations

from dataclasses import dataclass


@dataclass(frozen=True)
class RecipeBinding:
    """配方运行时绑定。"""

    model_loader: str
    dataset_loader: str
    strategy: str


# 默认（文本 HF + PEFT）
DEFAULT = RecipeBinding(model_loader="hf", dataset_loader="text", strategy="hf-peft")

# 配方 ID → 绑定（新增模态配方在此登记）
BINDINGS: dict[str, RecipeBinding] = {
    "whisper-lora": RecipeBinding("whisper", "audio", "whisper-lora"),
    "vlm-lora": RecipeBinding("llava", "multimodal", "vlm-lora"),
    "eval-task": RecipeBinding("hf", "text", "eval-task"),
    "eval-asr": RecipeBinding("whisper", "audio", "eval-asr"),
    "embedding-sft": RecipeBinding("st", "pair", "embedding-sft"),
    "reranker-sft": RecipeBinding("st", "pair", "reranker-sft"),
    # 序列级蒸馏（离线 teacher 输出）：复用文本 loader + SFT 策略
    "distill-seqkd": RecipeBinding("hf", "text", "hf-peft"),
    # 扩散 LoRA（文本到图像）
    "diffusers-lora": RecipeBinding("diffusers", "multimodal", "diffusers-lora"),
    # RL/GRPO（规则奖励，研究性）
    "grpo-rule": RecipeBinding("hf", "text", "grpo-rule"),
    # 偏好对齐 DPO（基模 + LoRA，偏好样本 prompt/chosen/rejected）
    "dpo-lora": RecipeBinding("hf", "preference", "dpo"),
    # 表格分类/回归（MLP + 类别嵌入；config-only 基模）
    "tabular-train": RecipeBinding("tabular", "tabular", "tabular-train"),
    # 时序预测（PatchTST；config-only 基模）
    "timeseries-forecast": RecipeBinding("timeseries", "timeseries", "patchtst"),
    # 视觉分类（ViT + LoRA）
    "vit-classification": RecipeBinding("hf", "image-class", "vit-lora"),
    # 语音合成 TTS（SpeechT5 + LoRA）
    "tts-lora": RecipeBinding("hf", "audio", "tts-lora"),
    # 图文对比 CLIP（LoRA，双塔）
    "clip-contrastive": RecipeBinding("hf", "multimodal", "clip-contrastive"),
    # 文本 late-interaction 检索（ColBERT）
    "colbert-retrieval": RecipeBinding("hf", "pair", "colbert"),
    # logit 级知识蒸馏（教师可 external/自蒸馏）
    "distill-logit": RecipeBinding("hf", "text", "distill-logit"),
    # 量化感知训练 + LoRA
    "qat-lora": RecipeBinding("hf", "text", "qat-lora"),
    # 视频分类/动作识别（VideoMAE + LoRA）
    "video-classification": RecipeBinding("hf", "video-class", "video-class"),
    # Image-to-3D：多视图扩散 LoRA（Zero123 风格，新视角合成）
    "i2-3d-multiview": RecipeBinding("diffusers", "multiview", "multiview-diffusion-lora"),
    # 视频问答（VLM LoRA，多帧 + answer 掩码）
    "video-vqa-lora": RecipeBinding("hf", "video-vqa", "video-vlm-lora"),
    # 点云分类（PointNet++，从零训练；基模仅占位）
    "pointcloud-classification": RecipeBinding("pointcloud-scratch", "pointcloud", "pointnet2-class"),
    # Video-to-Video：源→目标视频对（超分/复原），扩散 LoRA
    "video-to-video": RecipeBinding("diffusers", "video-pair", "video-diffusion-lora"),
    # 机器人行为克隆（state + 可选图像；从零训练，基模仅占位）
    "robot-bc": RecipeBinding("robot-scratch", "robot", "robot-bc"),
    # 机器人 ACT-lite（action chunking）
    "robot-act": RecipeBinding("robot-scratch", "robot", "robot-act"),
    # 机器人 Diffusion Policy-lite（动作序列扩散）
    "robot-diffusion-policy": RecipeBinding("robot-scratch", "robot", "robot-diffusion-policy"),
    # 官方 LeRobot ACT 正式配方
    "robot-act-official": RecipeBinding("robot-scratch", "robot", "robot-act-official"),
    # ALOHA Sim rollout 评估（官方 ACT policy artifact）
    "robot-rollout-eval": RecipeBinding("robot-scratch", "robot-eval", "robot-rollout-eval"),
}


def resolve(trainer_id: str | None) -> RecipeBinding:
    """按配方 ID 解析绑定；未登记/为空返回默认。"""
    if not trainer_id:
        return DEFAULT
    return BINDINGS.get(trainer_id.strip(), DEFAULT)
