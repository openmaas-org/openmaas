# AI-MaaS - AI Model as a Service Platform
# Copyright (c) 2026 清如许 <solomonxu@163.com>
# SPDX-License-Identifier: Apache-2.0

"""C4 扩散：注册与绑定、UNet LoRA 目标单测（不依赖 diffusers）。"""

from __future__ import annotations

from model_trainer.config import registry
from model_trainer.config.recipes import resolve
from model_trainer.training.strategies.diffusers_lora import UNET_TARGETS


def test_diffusion_registered_and_bound() -> None:
    registry.load_builtin()
    assert "diffusers" in registry.names(registry.MODEL_LOADER)
    assert "diffusers-lora" in registry.names(registry.STRATEGY)
    b = resolve("diffusers-lora")
    assert (b.model_loader, b.dataset_loader, b.strategy) == ("diffusers", "multimodal", "diffusers-lora")


def test_unet_targets() -> None:
    assert "to_q" in UNET_TARGETS and "to_out.0" in UNET_TARGETS


class _Ctx:
    """最小上下文：仅需 base_src。"""

    def __init__(self, base_src: str) -> None:
        self.base_src = base_src


def test_is_sdxl_by_component_dir(tmp_path) -> None:
    from model_trainer.training.strategies.diffusers_lora import DiffusersLoraStrategy

    (tmp_path / "text_encoder_2").mkdir()
    assert DiffusersLoraStrategy()._is_sdxl(_Ctx(str(tmp_path))) is True


def test_is_sdxl_by_class_name(tmp_path) -> None:
    import json

    from model_trainer.training.strategies.diffusers_lora import DiffusersLoraStrategy

    (tmp_path / "model_index.json").write_text(
        json.dumps({"_class_name": "StableDiffusionXLPipeline"}), encoding="utf-8")
    assert DiffusersLoraStrategy()._is_sdxl(_Ctx(str(tmp_path))) is True


def test_is_not_sdxl_for_sd(tmp_path) -> None:
    import json

    from model_trainer.training.strategies.diffusers_lora import DiffusersLoraStrategy

    (tmp_path / "model_index.json").write_text(
        json.dumps({"_class_name": "StableDiffusionPipeline"}), encoding="utf-8")
    assert DiffusersLoraStrategy()._is_sdxl(_Ctx(str(tmp_path))) is False


def test_encode_prompt_sdxl_shapes() -> None:
    import pytest

    torch = pytest.importorskip("torch")
    from model_trainer.training.strategies.diffusers_lora import DiffusersLoraStrategy

    class _Tok:
        model_max_length = 8

        def __call__(self, text, **_):
            ids = torch.ones((1, self.model_max_length), dtype=torch.long)
            enc = type("T", (), {"input_ids": ids})()
            enc.to = lambda *a, **k: enc
            return enc

    class _Enc:
        def __call__(self, ids):
            return (torch.ones((ids.shape[0], 8, 4)),)

    class _Enc2:
        def __call__(self, ids):
            return type("O", (), {
                "last_hidden_state": torch.ones((ids.shape[0], 8, 4)),
                "text_embeds": torch.ones((ids.shape[0], 4)),
            })()

    emb, added = DiffusersLoraStrategy()._encode_prompt(
        torch, _Tok(), _Enc(), _Tok(), _Enc2(), "a cat", "cpu", 64, True)
    assert emb.shape == (1, 8, 8)
    assert added is not None and added["time_ids"].shape == (1, 6)


def test_encode_prompt_sd_has_no_cond() -> None:
    import pytest

    torch = pytest.importorskip("torch")
    from model_trainer.training.strategies.diffusers_lora import DiffusersLoraStrategy

    class _Tok:
        model_max_length = 8

        def __call__(self, text, **_):
            ids = torch.ones((1, self.model_max_length), dtype=torch.long)
            enc = type("T", (), {"input_ids": ids})()
            enc.to = lambda *a, **k: enc
            return enc

    class _Enc:
        def __call__(self, ids):
            return (torch.ones((ids.shape[0], 8, 4)),)

    emb, added = DiffusersLoraStrategy()._encode_prompt(
        torch, _Tok(), _Enc(), None, None, "a cat", "cpu", 64, False)
    assert emb.shape == (1, 8, 4)
    assert added is None
