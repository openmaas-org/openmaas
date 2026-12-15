"""模型/语言方向管理与翻译编排。"""

from __future__ import annotations

import logging
import threading
import time
from dataclasses import dataclass

from translation_service.engine import TranslationEngine, build_engine
from translation_service.errors import TranslationError
from translation_service.glossary import Glossary, GlossaryProfile, load_glossary_profiles
from translation_service.language_order import (
    language_group,
    source_priority,
    target_priority,
)
from translation_service.languages import LANGUAGES, canonical_language
from translation_service.manifest import ModelEntry
from translation_service.sentence import TextSegment, split_segments
from translation_service.settings import TranslationSettings
from translation_service.worker_client import WorkerClient

logger = logging.getLogger(__name__)

MODES = ("fast", "standard", "high")
_MODE_INDEX = {mode: index for index, mode in enumerate(MODES)}


@dataclass(frozen=True)
class TranslationAttempt:
    """单次引擎尝试，供日志和 fallbackChain 使用。"""

    engine: str
    route: str
    hop: int
    status: str
    error_code: str | None
    duration_ms: int


@dataclass(frozen=True)
class TranslationResult:
    """翻译结果。"""

    text: str
    source: str
    target: str
    engine: str
    quality_status: str
    mode_requested: str
    mode_effective: str
    fallback_used: bool
    attempts: tuple[TranslationAttempt, ...] = ()
    route: str = "direct"
    via: str | None = None


class ModelManager:
    """按方向、模式选择引擎；同一模式可配置多个候选。"""

    def __init__(self, entries: list[ModelEntry], settings: TranslationSettings,
                 engines: dict[str, TranslationEngine] | None = None,
                 worker: WorkerClient | None = None) -> None:
        self._entries: dict[tuple[str, str, str], list[ModelEntry]] = {}
        for entry in entries:
            if entry.status not in ("enabled", "degraded"):
                continue
            if settings.require_commercial and not entry.commercial:
                continue
            if not settings.allow_degraded and entry.status == "degraded":
                continue
            key = (entry.source, entry.target, entry.mode)
            self._entries.setdefault(key, []).append(entry)
        for candidates in self._entries.values():
            candidates.sort(key=lambda item: item.priority)
        self._settings = settings
        self._engines = engines or {}
        self._worker = worker
        if self._worker is None and settings.worker_url:
            self._worker = WorkerClient(settings.worker_url,
                                        settings.worker_timeout_seconds)
        self._engine_locks: dict[str, threading.Lock] = {}
        self._lock = threading.Lock()
        self._started = False
        self._loaded: set[tuple[str, str, str]] = set()
        self._default_mode = settings.default_mode if settings.default_mode in MODES else "standard"
        self._glossaries, self._default_glossary = load_glossary_profiles(settings.glossary_path)

    @property
    def default_glossary(self) -> str:
        """默认术语表 id；无配置时为空。"""
        return self._default_glossary

    def glossaries(self) -> list[dict]:
        """返回可选术语表及术语数量。"""
        return [
            {"id": profile.id, "name": profile.name, "termCount": profile.term_count}
            for profile in self._glossaries.values()
        ]

    def _default_glossary_terms(self) -> Glossary:
        """默认术语表；未配置时返回空表。"""
        profile = self._glossaries.get(self._default_glossary)
        return profile.terms if profile else {}

    def _select_glossary(self, glossary: str | None) -> Glossary:
        """按请求选择术语表；未配置术语表时退化为空表。"""
        if not self._glossaries:
            return {}
        profile_id = (glossary or self._default_glossary).strip()
        profile: GlossaryProfile | None = self._glossaries.get(profile_id)
        if profile is None:
            raise TranslationError(
                "INVALID_GLOSSARY",
                f"未知术语表：{profile_id}",
                400,
            )
        return profile.terms

    @property
    def ready(self) -> bool:
        """服务已初始化即可接收请求；单个引擎不可用时由请求级 fallback 处理。

        不能因为预热 LLM 失败就让整个翻译服务 503，否则 CPU Argos
        明明可用，日语/韩语等 pivot 请求也会被整体拒绝。
        """
        return self._started and bool(self._entries)

    def startup(self) -> None:
        """预加载热门方向；单个方向失败不阻塞其他方向。"""
        hot_modes = self._settings.hot_mode_list() or set(MODES)
        for source, target in self._settings.hot_pair_list():
            for mode in MODES:
                if mode not in hot_modes:
                    continue
                candidates = self._entries.get((source, target, mode), [])
                if not candidates or candidates[0].engine == "llm":
                    # LLM 由专用 translation-llm-worker 按需加载，不在 service 启动时预热
                    continue
                try:
                    self._translate_with_entry("warmup", candidates[0],
                                               self._default_glossary_terms())
                    self._loaded.add((source, target, mode))
                    logger.info("[TRANSLATION WARM] loaded pair=%s->%s mode=%s",
                                source, target, mode)
                except Exception as exc:  # noqa: BLE001 - 预热失败由 readyz 暴露
                    logger.warning("[TRANSLATION WARM] failed pair=%s->%s mode=%s error=%s",
                                   source, target, mode, exc)
        self._started = True

    def languages(self) -> list[dict]:
        """返回语言矩阵；包含直连和经英语中转的可达目标。"""
        grouped: dict[str, dict[str, dict[str, ModelEntry]]] = {}
        for (source, target, mode), candidates in self._entries.items():
            grouped.setdefault(source, {}).setdefault(target, {})[mode] = candidates[0]
        languages: list[dict] = []
        for source in LANGUAGES:
            direct_targets = grouped.get(source, {})
            item_targets: list[dict] = []
            for target in LANGUAGES:
                if source == target:
                    continue
                if target in direct_targets:
                    item_targets.append(self._direct_target(source, target, direct_targets[target]))
                    continue
                pivot_item = self._pivot_target(source, target, grouped)
                if pivot_item is not None:
                    item_targets.append(pivot_item)
            if not item_targets:
                continue
            item_targets.sort(key=lambda item: (
                target_priority(source, item["target"]), item["target"]))
            languages.append({
                "code": source,
                "group": language_group(source),
                "targets": item_targets,
            })
        languages.sort(key=lambda item: (
            source_priority(item["code"]), item["code"]))
        return languages

    def _direct_target(self, source: str, target: str,
                       modes: dict[str, ModelEntry]) -> dict:
        """构建直连目标；直连方向不再标中转。"""
        preferred_mode = "standard" if "standard" in modes else next(iter(modes))
        preferred = modes[preferred_mode]
        return {
            "target": target,
            "engine": preferred.engine,
            "qualityStatus": preferred.status,
            "group": language_group(target),
            "route": "direct",
            "via": None,
            "modes": {
                mode: {"engine": entry.engine, "qualityStatus": entry.status}
                for mode, entry in modes.items()
            },
        }

    def _pivot_target(self, source: str, target: str,
                      grouped: dict[str, dict[str, dict[str, ModelEntry]]]) -> dict | None:
        """构建 source→en→target；两段都可用时才暴露目标。"""
        pivot = "en"
        if source == pivot or target == pivot:
            return None
        first_modes = grouped.get(source, {}).get(pivot)
        second_modes = grouped.get(pivot, {}).get(target)
        if not first_modes or not second_modes:
            return None
        common_modes = [mode for mode in MODES if mode in first_modes and mode in second_modes]
        first = (first_modes.get("standard") or next(iter(first_modes.values())))
        second = (second_modes.get("standard") or next(iter(second_modes.values())))
        quality = self._worse_status(first.status, second.status)
        modes: dict[str, dict[str, str]] = {
            "auto": {
                "engine": f"pivot:{first.engine}+{second.engine}",
                "qualityStatus": quality,
            }
        }
        for mode in common_modes:
            modes[mode] = {
                "engine": f"pivot:{first_modes[mode].engine}+{second_modes[mode].engine}",
                "qualityStatus": self._worse_status(
                    first_modes[mode].status, second_modes[mode].status),
            }
        return {
            "target": target,
            "engine": modes["auto"]["engine"],
            "qualityStatus": quality,
            "group": language_group(target),
            "route": "pivot",
            "via": pivot,
            "modes": modes,
        }

    @staticmethod
    def _worse_status(first: str, second: str) -> str:
        """两段中转任一段降级，整条路线即降级。"""
        return "degraded" if "degraded" in (first, second) else "enabled"

    def translate(self, text: str, source: str, target: str,
                  mode: str | None = None, allow_fallback: bool = False,
                  request_id: str | None = None,
                  allow_pivot: bool = True,
                  glossary: str | None = None,
                  cpu_only: bool = False) -> TranslationResult:
        """校验并按请求模式翻译纯文本；无直连时经英语 pivot。"""
        if not text or not text.strip():
            raise TranslationError("EMPTY_TEXT", "文本不能为空", 400)
        if len(text) > self._settings.max_chars:
            raise TranslationError(
                "TEXT_TOO_LONG",
                f"单次翻译文本不超过 {self._settings.max_chars} 字符",
                413,
            )
        source_code = canonical_language(source)
        target_code = canonical_language(target)
        if source_code is None or target_code is None:
            raise TranslationError("UNSUPPORTED_LANG_PAIR", "不支持的源语言或目标语言", 400)
        raw_mode = (mode or self._default_mode).strip().lower()
        if raw_mode not in (*MODES, "auto"):
            raise TranslationError("INVALID_MODE", "mode 只能是 auto/fast/standard/high", 400)
        requested_label = raw_mode
        glossary_terms = self._select_glossary(glossary)
        if source_code == target_code:
            return TranslationResult(text.strip(), source_code, target_code, "identity", "enabled",
                                     requested_label, "fast" if raw_mode == "auto" else raw_mode,
                                     False, (), route="identity")

        attempts: list[TranslationAttempt] = []
        direct_error: TranslationError | None = None
        try:
            direct = self._translate_direct(
                text, source_code, target_code, requested_label, raw_mode, allow_fallback,
                attempts, "direct", 1, request_id, glossary_terms, cpu_only)
            if direct is not None:
                return direct
        except TranslationError as exc:
            if not allow_fallback or not allow_pivot:
                raise
            direct_error = exc
            logger.warning(
                "[TRANSLATION PIVOT FALLBACK] requestId=%s direct %s->%s failed: %s",
                request_id or "-", source_code, target_code, exc.code)

        if not allow_pivot:
            raise TranslationError(
                "UNSUPPORTED_LANG_PAIR",
                f"当前未启用 {source_code}→{target_code} 直连翻译",
                400,
            )
        pivot = "en"
        if source_code == pivot or target_code == pivot:
            raise TranslationError(
                "UNSUPPORTED_LANG_PAIR",
                f"当前未启用 {source_code}→{target_code} 翻译",
                400,
            )
        try:
            first = self._translate_direct(
                text, source_code, pivot, requested_label, raw_mode, allow_fallback,
                attempts, "pivot", 1, request_id, glossary_terms, cpu_only)
            if first is None:
                raise TranslationError(
                    "UNSUPPORTED_LANG_PAIR",
                    f"当前未启用 {source_code}→{target_code} 及其 pivot 翻译",
                    400,
                )
            second = self._translate_direct(
                first.text, pivot, target_code, requested_label, raw_mode, allow_fallback,
                attempts, "pivot", 2, request_id, glossary_terms, cpu_only)
            if second is None:
                raise TranslationError(
                    "UNSUPPORTED_LANG_PAIR",
                    f"当前未启用 {source_code}→{target_code} 及其 pivot 翻译",
                    400,
                )
        except TranslationError:
            if direct_error is not None:
                raise direct_error
            raise
        logger.info("[TRANSLATION PIVOT] %s->%s via=%s", source_code, target_code, pivot)
        return TranslationResult(
            second.text, source_code, target_code,
            f"pivot:{first.engine}+{second.engine}", "degraded",
            requested_label, second.mode_effective,
            first.fallback_used or second.fallback_used, tuple(attempts),
            route="pivot", via=pivot,
        )

    def translate_cpu(self, text: str, source: str, target: str,
                      request_id: str | None = None,
                      allow_pivot: bool = True,
                      glossary: str | None = None) -> TranslationResult:
        """仅用 CPU 引擎翻译；用于 GPU/LLM 严格超时后的 fallback。"""
        return self.translate(
            text, source, target, mode="standard", allow_fallback=True,
            request_id=request_id, allow_pivot=allow_pivot, glossary=glossary,
            cpu_only=True)

    def _translate_direct(self, text: str, source: str, target: str,
                         requested_label: str, requested_mode: str,
                         allow_fallback: bool, attempts: list[TranslationAttempt],
                         route: str, hop: int,
                         request_id: str | None,
                         glossary: Glossary,
                         cpu_only: bool = False) -> TranslationResult | None:
        """尝试直连语言对；没有配置该语言对时返回 None。"""
        pair_exists = any((source, target, item) in self._entries for item in MODES)
        if not pair_exists:
            return None
        effective_mode = self._resolve_mode(source, target, requested_mode, allow_fallback)
        candidates = self._candidate_modes(effective_mode, allow_fallback)
        if not any((source, target, item) in self._entries for item in candidates):
            raise TranslationError(
                "MODE_UNAVAILABLE",
                f"当前未启用 {source}→{target} 的 {requested_mode} 翻译",
                400,
            )
        last_error: TranslationError | None = None
        attempts_before = len(attempts)
        for candidate_mode in candidates:
            for entry in self._entries.get((source, target, candidate_mode), []):
                if cpu_only and entry.engine == "llm":
                    continue
                started = time.perf_counter()
                try:
                    translated = self._translate_entry(text, entry, source, target, glossary)
                    attempt = TranslationAttempt(
                        entry.engine, route, hop, "ok", None,
                        round((time.perf_counter() - started) * 1000))
                    attempts.append(attempt)
                    logger.info(
                        "event=translation.attempt requestId=%s pair=%s->%s route=%s hop=%s "
                        "engine=%s status=ok durationMs=%s",
                        request_id or "-", source, target, route, hop, entry.engine,
                        attempt.duration_ms)
                    return TranslationResult(
                        translated.strip(), source, target,
                        entry.engine, entry.status, requested_label, candidate_mode,
                        (requested_mode != "auto" and candidate_mode != requested_mode)
                        or len(attempts) - attempts_before > 1,
                        tuple(attempts),
                    )
                except TranslationError as exc:
                    last_error = exc
                    attempt = TranslationAttempt(
                        entry.engine, route, hop, "failed", exc.code,
                        round((time.perf_counter() - started) * 1000))
                    attempts.append(attempt)
                    log_attempt = (logger.debug if exc.code == "LLM_CIRCUIT_OPEN"
                                   else logger.warning)
                    log_attempt(
                        "event=translation.attempt requestId=%s pair=%s->%s route=%s hop=%s "
                        "engine=%s status=failed code=%s durationMs=%s",
                        request_id or "-", source, target, route, hop, entry.engine,
                        exc.code, attempt.duration_ms)
                    if not allow_fallback:
                        raise
        if last_error is not None:
            raise last_error
        raise TranslationError("MODE_UNAVAILABLE", "没有可用的翻译候选", 400)

    def _resolve_mode(self, source: str, target: str, requested: str,
                      allow_fallback: bool) -> str:
        """解析某语言对实际可用的模式。"""
        if requested == "auto":
            selected = self._auto_mode(source, target)
            if selected is None:
                raise TranslationError(
                    "UNSUPPORTED_LANG_PAIR",
                    f"当前未启用 {source}->{target} 翻译",
                    400,
                )
            return selected
        if (source, target, requested) in self._entries:
            return requested
        if allow_fallback:
            for candidate in ("standard", "fast", "high"):
                if (source, target, candidate) in self._entries:
                    return candidate
        raise TranslationError(
            "MODE_UNAVAILABLE",
            f"当前未启用 {source}→{target} 的 {requested} 翻译",
            400,
        )

    def _auto_mode(self, source: str, target: str) -> str | None:
        """自动模式：优先 standard，其次 fast，最后 high。"""
        for candidate in ("standard", "fast", "high"):
            if (source, target, candidate) in self._entries:
                return candidate
        return None

    def _candidate_modes(self, requested: str, allow_fallback: bool) -> list[str]:
        """返回候选模式；默认只尝试请求模式，显式允许时才降级。"""
        index = _MODE_INDEX[requested]
        if not allow_fallback:
            return [requested]
        return list(reversed(MODES[:index + 1]))

    def _translate_entry(self, text: str, entry: ModelEntry,
                         source: str, target: str, glossary: Glossary) -> str:
        segments = split_segments(text, self._settings.max_sentence_chars)
        if not segments:
            raise TranslationError("EMPTY_TEXT", "文本不能为空", 400)
        if len(segments) > self._settings.max_sentences:
            raise TranslationError(
                "TEXT_TOO_LONG",
                f"单次翻译不超过 {self._settings.max_sentences} 句",
                413,
            )
        if entry.engine == "llm":
            return self._translate_llm_segments(segments, entry, glossary)
        return "".join(
            self._translate_with_entry(segment.text, entry, glossary) + segment.separator
            for segment in segments
        ).strip()

    def _translate_llm_segments(self, segments: list[TextSegment],
                                entry: ModelEntry, glossary: Glossary) -> str:
        """LLM 保留段落上下文，同时不把换行合并掉。"""
        output: list[str] = []
        chunk: list[TextSegment] = []
        chunk_chars = 0
        for segment in segments:
            if chunk and chunk_chars + len(segment.text) > self._settings.llm_max_chars:
                output.append(self._translate_with_entry(
                    " ".join(item.text for item in chunk), entry, glossary))
                output.append(chunk[-1].separator)
                chunk = []
                chunk_chars = 0
            chunk.append(segment)
            chunk_chars += len(segment.text)
            if "\n" in segment.separator:
                output.append(self._translate_with_entry(
                    " ".join(item.text for item in chunk), entry, glossary))
                output.append(segment.separator)
                chunk = []
                chunk_chars = 0
        if chunk:
            output.append(self._translate_with_entry(
                " ".join(item.text for item in chunk), entry, glossary))
            output.append(chunk[-1].separator)
        return "".join(output).strip()

    def _translate_with_entry(self, text: str, entry: ModelEntry,
                              glossary: Glossary | None = None) -> str:
        terms = (glossary or {}).get((entry.source, entry.target))
        if self._worker is not None and entry.engine != "llm":
            translated = self._worker.translate(
                text, entry.source, entry.target, entry.model_path or entry.model,
                entry.engine, entry.quality_profile, entry.base_url, terms)
            self._loaded.add((entry.source, entry.target, entry.mode))
            return translated
        engine = self._engines.get(entry.engine)
        if engine is None:
            engine = build_engine(entry.engine)
            self._engines[entry.engine] = engine
        with self._lock:
            lock = self._engine_locks.setdefault(entry.engine, threading.Lock())
        with lock:
            try:
                translated = engine.translate(
                    text, entry.source, entry.target, entry.model_path or entry.model,
                    entry.quality_profile,
                    (self._settings.llm_base_url if entry.engine == "llm"
                     and self._settings.llm_base_url else entry.base_url),
                    terms)
                self._loaded.add((entry.source, entry.target, entry.mode))
                return translated
            except TranslationError:
                raise
            except Exception as exc:
                logger.warning(
                    "[TRANSLATION ENGINE] failed pair=%s->%s mode=%s engine=%s error=%s",
                    entry.source, entry.target, entry.mode, entry.engine, exc)
                logger.debug("[TRANSLATION ENGINE] failure detail", exc_info=True)
                raise TranslationError(
                    "TRANSLATION_FAILED", "翻译引擎执行失败", 500) from exc
