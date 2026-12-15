#!/usr/bin/env bash
# 检查 Python 组件 pyproject 版本与部署镜像 tag 的一致性。
# 固定服务按 pyproject 对齐；通用 runtime 按 *_IMAGE 固定 digest 校验。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
python3 - "$ROOT" <<'PY'
import re, sys, shutil, subprocess
from pathlib import Path
try:
    import tomllib
except ModuleNotFoundError:
    raise SystemExit('需要 Python 3.11+ tomllib')
root=Path(sys.argv[1]); env=(root/'deploy/docker-compose/.env').read_text() if (root/'deploy/docker-compose/.env').exists() else ''
def envval(k):
    m=re.search(rf'(?m)^{re.escape(k)}=(.*)$', env)
    return m.group(1).strip() if m else None
def pyver(c):
    p=root/'runtimes'/c/'pyproject.toml'
    return tomllib.loads(p.read_text()).get('project',{}).get('version') if p.exists() else None
def tag(ref):
    if not ref: return None
    ref=ref.split('@',1)[0]
    last=ref.rsplit('/',1)[-1]
    return last.rsplit(':',1)[-1] if ':' in last else None
checks=[]
def check(name, c, ref, prefix=''):
    pv=pyver(c); tv=tag(ref)
    expected=(prefix + pv) if pv else None
    ok=bool(pv and tv and expected == tv and tv not in ('dev','latest'))
    checks.append((name,c,pv,tv,ok))
check('speech-asr-worker','speech-asr-worker',envval('SPEECH_ASR_IMAGE') or f"maas/speech-asr-worker:{envval('SPEECH_ASR_VERSION') or '0.1.0'}")
check('speech-tts-worker','speech-tts-worker',envval('SPEECH_TTS_IMAGE') or f"maas/speech-tts-worker:{envval('SPEECH_TTS_VERSION') or '0.1.0'}")
check('translation-service','translation-service',envval('TRANSLATION_SERVICE_IMAGE') or 'maas/translation-service:0.1.15')
check('translation-llm-worker','translation-llm-worker',envval('TRANSLATION_LLM_IMAGE'))
check('imagegen-worker','imagegen-worker',envval('IMAGEGEN_IMAGE'), prefix='rocm-')
check('node-agent','node-agent',envval('MAAS_AGENT_IMAGE'))
fail=False
for name,c,pv,tv,ok in checks:
    print(f"{'PASS' if ok else 'FAIL'} {name}: pyproject={pv} image={tv}")
    fail = fail or not ok
# 通用 runtime：版本由各 *_IMAGE 固定，必须有 digest；不计入 pyproject 对齐
runtime = [
    ('model-puller','MAAS_PULLER_IMAGE'),
    ('model-trainer','TRAINER_IMAGE'),
    ('model-compressor','MAAS_COMPRESSOR_IMAGE'),
    ('dataset-importer','MAAS_DATASET_IMPORTER_IMAGE'),
    ('model-scanner','MAAS_MODEL_SCANNER_IMAGE'),
    ('dataset-scanner','MAAS_DATASET_SCANNER_IMAGE'),
    ('model-ollama-worker','MAAS_OLLAMA_WORKER_IMAGE'),
    ('model-inference-worker','INFER_IMAGE'),
    ('image-scanner','MAAS_SCANNER_IMAGE'),
]
for name,key in runtime:
    ref=envval(key)
    ok=bool(ref and '@sha256:' in ref and 'dev' not in ref and 'latest' not in ref)
    print(f"{'PIN' if ok else 'FAIL'} shared-runtime {name}: {ref or '<empty>'}")
    fail = fail or not ok

# 运行容器内已安装包版本（本机有 Docker 时）；无容器则跳过。
live = [
    ('speech-asr-worker','maas-speech-asr-worker','maas-speech-asr-worker'),
    ('speech-tts-worker','maas-speech-tts-worker','maas-speech-tts-worker'),
    ('translation-service','maas-translation-service','maas-translation-service'),
    ('translation-llm-worker','maas-translation-llm-worker','maas-translation-llm-worker'),
    ('imagegen-worker','maas-imagegen-worker','maas-imagegen-worker'),
    ('node-agent','maas-node-agent','maas-node-agent'),
]
if shutil.which('docker'):
    for comp, container, pkg in live:
        exists = subprocess.run(['docker','inspect',container], stdout=subprocess.DEVNULL,
                                stderr=subprocess.DEVNULL).returncode == 0
        if not exists:
            continue
        try:
            actual=subprocess.check_output(
                ['docker','exec',container,'python','-c',
                 f'import importlib.metadata as m; print(m.version("{pkg}"))'],
                text=True, stderr=subprocess.DEVNULL).strip()
        except Exception:
            actual=None
        pv=pyver(comp); ok=bool(actual and pv and actual==pv)
        print(f"{'LIVE PASS' if ok else 'LIVE FAIL'} {comp}: pyproject={pv} container={actual or '<no metadata>'}")
        fail = fail or not ok

raise SystemExit(1 if fail else 0)

PY
