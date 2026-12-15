#!/usr/bin/env bash
# 下载 Piper 全部登记音色（voice models 许可见各自 MODEL_CARD；piper-tts 运行时为 GPL-3.0-or-later）。
# 用法：PIPER_VOICES_DIR=deploy/docker-compose/docker_data/speech/piper bash deploy/scripts/fetch-piper-voices.sh
set -euo pipefail

DIR="${PIPER_VOICES_DIR:-deploy/docker-compose/docker_data/speech/piper}"
REV="${PIPER_VOICES_REVISION:-5041a7a49ae5b3a0f30e6837769eb03fdbb231bd}"
BASE="${HF_ENDPOINT:-https://hf-mirror.com}/rhasspy/piper-voices/resolve/${REV}"
VOICES=(
  en/en_US/lessac/medium/en_US-lessac-medium
  en/en_US/amy/medium/en_US-amy-medium
  en/en_GB/alba/medium/en_GB-alba-medium
  en/en_US/ryan/medium/en_US-ryan-medium
  fr/fr_FR/siwis/medium/fr_FR-siwis-medium
  ru/ru_RU/irina/medium/ru_RU-irina-medium
  pt/pt_BR/faber/medium/pt_BR-faber-medium
  ar/ar_JO/kareem/medium/ar_JO-kareem-medium
  de/de_DE/thorsten/medium/de_DE-thorsten-medium
  es/es_ES/sharvard/medium/es_ES-sharvard-medium
  ja/ja_JP/hi_fi_captain/medium/ja_JP-hi_fi_captain-medium
  ko/ko_KR/kss/medium/ko_KR-kss-medium
  it/it_IT/serena/medium/it_IT-serena-medium
  nl/nl_NL/alex/medium/nl_NL-alex-medium
  pl/pl_PL/gosia/medium/pl_PL-gosia-medium
  tr/tr_TR/dfki/medium/tr_TR-dfki-medium
  vi/vi_VN/vais1000/medium/vi_VN-vais1000-medium
  cs/cs_CZ/jirka/medium/cs_CZ-jirka-medium
  sv/sv_SE/alma/medium/sv_SE-alma-medium
  da/da_DK/talesyntese/medium/da_DK-talesyntese-medium
  no/no_NO/talesyntese/medium/no_NO-talesyntese-medium
  fa/fa_IR/amir/medium/fa_IR-amir-medium
  uk/uk_UA/tetiana/high/uk_UA-tetiana-high
  el/el_GR/rapunzelina/medium/el_GR-rapunzelina-medium
  bg/bg_BG/dimitar/medium/bg_BG-dimitar-medium
  bn/bn_BD/google/medium/bn_BD-google-medium
  ca/ca_ES/upc_ona/medium/ca_ES-upc_ona-medium
  fi/fi_FI/harri/medium/fi_FI-harri-medium
  hu/hu_HU/anna/medium/hu_HU-anna-medium
  ro/ro_RO/mihai/medium/ro_RO-mihai-medium
  sk/sk_SK/lili/medium/sk_SK-lili-medium
  sl/sl_SI/artur/medium/sl_SI-artur-medium
  sq/sq_AL/edon/medium/sq_AL-edon-medium
  ur/ur_PK/aegis_female/medium/ur_PK-aegis_female-medium
  ne/ne_NP/chitwan/medium/ne_NP-chitwan-medium
  mr/mr_IN/google/medium/mr_IN-google-medium
  te/te_IN/padmavathi/medium/te_IN-padmavathi-medium
  he/he_IL/saspeech/medium/he_IL-saspeech-medium
  hi/hi_IN/priyamvada/medium/hi_IN-priyamvada-medium
  th/th_TH/tsync2/medium/th_TH-tsync2-medium
  ku/ku_TR/berfin_renas/medium/ku_TR-berfin_renas-medium
  lb/lb_LU/marylux/medium/lb_LU-marylux-medium
  sr/sr_RS/serbski_institut/medium/sr_RS-serbski_institut-medium
  cy/cy_GB/bu_tts/medium/cy_GB-bu_tts-medium
  et/et_EE/news/medium/et_EE-news-medium
  eu/eu_ES/maider/medium/eu_ES-maider-medium
  kk/kk_KZ/issai/high/kk_KZ-issai-high
  lv/lv_LV/aivars/medium/lv_LV-aivars-medium
)

mkdir -p "${DIR}"
for voice in "${VOICES[@]}"; do
  name="$(basename "${voice}")"
  echo "[piper] ${name}"
  curl -fL --retry 3 -o "${DIR}/${name}.onnx" "${BASE}/${voice}.onnx?download=true"
  curl -fL --retry 3 -o "${DIR}/${name}.onnx.json" "${BASE}/${voice}.onnx.json?download=true"
done
echo "[piper] ready: ${DIR}"
