#!/usr/bin/env python3
# =============================================================
# check-language-catalog.py —— 共享语言目录一致性校验（P0）
# 唯一事实源：shared/languages.json
# 用法：python3 deploy/scripts/check-language-catalog.py [--strict]
# =============================================================

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
CATALOG = ROOT / "shared" / "languages.json"
TTS = ROOT / "maas-services/speech-service/src/main/resources/tts-voices.json"
ASR = ROOT / "maas-services/speech-service/src/main/resources/asr-languages.json"
TRANSLATION_SRC = ROOT / "runtimes/translation-service/src"

sys.path.insert(0, str(TRANSLATION_SRC))
from translation_service.language_order import GROUPS, SOURCE_ORDER  # noqa: E402
from translation_service.languages import LANGUAGES  # noqa: E402

errors: list[str] = []
warnings: list[str] = []


def load_json(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def norm(value: str) -> str:
    return value.strip().replace("_", "-").lower()


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--strict", action="store_true", help="把 group/order 漂移也视为错误")
    args = parser.parse_args()

    catalog = load_json(CATALOG).get("languages", [])
    tts = {s["language"] for s in load_json(TTS).get("services", [])}
    asr = {s["language"] for s in load_json(ASR).get("services", [])
           if s.get("language") != "auto"}
    translation = set(LANGUAGES)
    tts_groups = {s["language"]: s.get("group") for s in load_json(TTS).get("services", [])}
    asr_groups = {s["language"]: s.get("group") for s in load_json(ASR).get("services", [])
                  if s.get("language") != "auto"}
    tts_orders = {s["language"]: s.get("order") for s in load_json(TTS).get("services", [])}
    asr_orders = {s["language"]: s.get("order") for s in load_json(ASR).get("services", [])
                  if s.get("language") != "auto"}

    codes = [item.get("code") for item in catalog]
    if len(codes) != len(set(codes)):
        errors.append("目录存在重复 code")
    aliases: dict[str, str] = {}
    by_code: dict[str, dict] = {}
    for item in catalog:
        code = item.get("code")
        if not code:
            errors.append("目录存在空 code")
            continue
        by_code[code] = item
        for alias in [code, *item.get("aliases", [])]:
            key = norm(alias)
            if key in aliases and aliases[key] != code:
                errors.append(f"alias 冲突: {alias} -> {aliases[key]}/{code}")
            aliases[key] = code
        caps = item.get("capabilities") or {}
        expected = {
            "tts": code in tts,
            "asr": code in asr,
            "translation": code in translation,
        }
        for capability, actual in expected.items():
            declared = bool(caps.get(capability))
            if declared != actual:
                errors.append(
                    f"能力漂移: {code}.{capability}=catalog:{declared}/actual:{actual}")
        for capability, actual in expected.items():
            if actual and not caps.get(capability):
                errors.append(f"服务已有但目录未声明: {code}.{capability}")
        for service, values in (("tts", tts_groups), ("asr", asr_groups)):
            if code in values and values[code] and values[code] != item.get("group"):
                msg = f"group 漂移: {code} catalog={item.get('group')} {service}={values[code]}"
                if args.strict:
                    errors.append(msg)
                else:
                    warnings.append(msg)
        for service, values in (("tts", tts_orders), ("asr", asr_orders)):
            if code in values and values[code] is not None and values[code] != item.get("order"):
                msg = f"order 漂移: {code} catalog={item.get('order')} {service}={values[code]}"
                if args.strict:
                    errors.append(msg)
                else:
                    warnings.append(msg)

    for code in sorted(tts | asr | translation):
        if code not in by_code:
            errors.append(f"注册表语言未进入目录: {code}")
    for code in sorted(set(by_code) - (tts | asr | translation)):
        errors.append(f"目录语言没有任何服务: {code}")

    missing_tts = sorted(set(by_code) - tts)
    missing_asr = sorted(set(by_code) - asr)
    missing_translation = sorted(set(by_code) - translation)
    print(f"[language-catalog] catalog={len(by_code)} tts={len(tts)} "
          f"asr={len(asr)} translation={len(translation)}")
    print(f"[language-catalog] missing tts={missing_tts}")
    print(f"[language-catalog] missing asr={missing_asr}")
    print(f"[language-catalog] missing translation={missing_translation}")
    if warnings:
        print(f"[language-catalog] warnings={len(warnings)}")
        for warning in warnings[:50]:
            print(f"  WARN {warning}")
        if len(warnings) > 50:
            print(f"  ... {len(warnings) - 50} more")
    if errors:
        print(f"[language-catalog] errors={len(errors)}")
        for error in errors:
            print(f"  ERROR {error}")
        return 1
    print("[language-catalog] OK")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
