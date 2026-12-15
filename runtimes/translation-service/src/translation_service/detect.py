"""轻量源语言检测。

不引入额外模型依赖：先按文字系统识别中文/日文/韩文/俄文/阿拉伯文，
拉丁语系再用少量高频词和变音符号打分。低置信度返回 reliable=False，
前端保持当前源语言，由用户手动确认，避免短文本误切语言。
"""

from __future__ import annotations

import re
from dataclasses import asdict, dataclass

_TOKEN = re.compile(r"[a-z\u00c0-\u024f']+")
_CYRILLIC_TOKEN = re.compile(r"[\u0400-\u04ff]+")
_FRENCH = {
    "le", "la", "les", "un", "une", "des", "du", "de", "et", "est", "je", "tu",
    "vous", "nous", "il", "elle", "on", "ce", "cette", "ces", "dans", "pour",
    "avec", "pas", "que", "qui", "quoi", "comment", "pourquoi", "bonjour",
    "salut", "merci", "oui", "non", "très", "bien", "aussi", "mais", "mon",
    "ma", "mes", "votre", "notre", "sont", "être", "avoir", "fait", "faire",
    "aime", "aimez", "visiter", "voyage", "français", "française", "france",
    "paris", "aujourd'hui", "aujourd", "hui",
}
_PORTUGUESE = {
    "o", "os", "as", "um", "uma", "de", "do", "da", "dos", "das", "em", "no",
    "na", "nos", "nas", "para", "por", "com", "sem", "que", "se", "é", "são",
    "está", "estou", "eu", "tu", "você", "vocês", "nós", "eles", "elas",
    "meu", "minha", "seu", "sua", "muito", "bem", "mais", "mas", "não",
    "sim", "obrigado", "obrigada", "olá", "oi", "tudo", "negócios", "empresa",
    "cidade", "viagem", "feira", "robôs", "robótica", "inteligência",
    "artificial", "china", "chinês", "chinesa", "brasil", "rio", "cantão",
    "tecnologia", "comércio", "importar", "exportar",
}
_SPANISH = {
    "el", "la", "los", "las", "un", "una", "unos", "unas", "de", "del", "en",
    "para", "por", "con", "sin", "que", "es", "son", "está", "estoy", "soy",
    "me", "mi", "mucho", "muy", "pero", "como", "qué", "dónde", "cuándo",
    "hola", "gracias", "sí", "no", "baile", "danza", "flamenco", "música",
    "cultura", "viaje", "china", "españa", "barcelona", "también", "gusta",
    "quiero", "bailar", "arte", "escenario", "guitarra",
}
_GERMAN = {
    "der", "die", "das", "den", "dem", "des", "ein", "eine", "einen", "einem",
    "einer", "und", "ist", "sind", "ich", "du", "sie", "wir", "ihr", "nicht",
    "mit", "für", "auf", "von", "zu", "sehr", "auch", "aber", "wie", "was",
    "wo", "wer", "warum", "gern", "habe", "hat", "bin", "deutsch",
    "deutschland", "berlin", "china", "chinesisch", "technik", "auto", "autos",
    "elektroauto", "elektroautos", "batterie", "batterien", "maschinenbau",
    "ingenieur", "messe", "fahrzeug", "fahrzeuge", "energie", "neu", "neue",
    "neuen", "stadt", "reise", "guten", "tag", "hallo", "danke",
}
_ENGLISH = {
    "the", "a", "an", "and", "is", "are", "am", "i", "you", "he", "she", "it",
    "we", "they", "this", "that", "these", "those", "in", "for", "with", "not",
    "what", "why", "how", "hello", "hi", "thanks", "thank", "yes", "no", "very",
    "well", "also", "but", "my", "your", "our", "their", "have", "has", "do",
    "does", "did", "like", "love", "visit", "travel", "chinese", "china",
    "good", "morning", "evening", "today", "weather", "nice",
}

_ITALIAN = {
    "il", "lo", "la", "i", "gli", "le", "un", "una", "di", "del", "della",
    "che", "e", "è", "per", "con", "non", "sono", "questo", "questa", "ciao",
    "grazie", "buongiorno", "buonasera", "arrivederci", "molto", "bene",
    "anche", "ma", "mio", "mia", "tuo", "vostro", "viaggio", "cultura",
    "italia", "roma", "milano", "firenze", "venezias", "arte", "musica",
}
_DUTCH = {
    "de", "het", "een", "en", "is", "zijn", "ik", "jij", "hij", "zij", "wij",
    "niet", "met", "voor", "van", "op", "dat", "dit", "heel", "goed", "dank",
    "hallo", "alstublieft", "graag", "ook", "maar", "mijn", "jouw", "onze",
    "reis", "cultuur", "nederland", "amsterdam", "rotterdam", "den", "haag",
}
_POLISH = {
    "i", "w", "na", "z", "do", "nie", "jest", "są", "to", "że", "się", "dla",
    "jak", "tak", "dzień", "dobry", "dziękuję", "proszę", "cześć", "witaj",
    "polska", "warszawa", "kraków", "podróż", "kultura", "muzyka", "sztuka",
    "bardzo", "dobrze", "ale", "mój", "moja", "nasz", "wasz",
}
_TURKISH = {
    "ve", "bir", "bu", "şu", "o", "için", "ile", "de", "da", "değil", "var",
    "yok", "çok", "iyi", "merhaba", "teşekkür", "teşekkürler", "lütfen",
    "günaydın", "hoşça", "kal", "türkiye", "istanbul", "ankara", "seyahat",
    "kültür", "müzik", "sanat", "benim", "bizim", "sizin",
}
_VIETNAMESE = {
    "và", "là", "của", "có", "không", "một", "những", "các", "trong", "cho",
    "với", "này", "đó", "rất", "tốt", "xin", "chào", "cảm", "ơn", "việt",
    "nam", "hà", "nội", "du", "lịch", "văn", "hóa", "âm", "nhạc", "nghệ",
    "thuật", "tôi", "bạn", "chúng", "tôi", "của", "được",
}

_INDONESIAN = {
    "yang", "dan", "di", "ke", "dari", "untuk", "dengan", "tidak", "ini",
    "itu", "saya", "kamu", "kami", "kita", "adalah", "ada", "bisa", "akan",
    "sudah", "belum", "terima", "kasih", "selamat", "pagi", "malam", "makan",
    "tempat", "kota", "perjalanan", "budaya", "orang", "tiket", "kereta",
}
_MALAY = {
    "yang", "dan", "di", "ke", "dari", "untuk", "dengan", "tidak", "ini",
    "itu", "saya", "awak", "kami", "kita", "ialah", "ada", "boleh", "akan",
    "sudah", "belum", "terima", "kasih", "selamat", "pagi", "malam", "makan",
    "tempat", "bandar", "perjalanan", "budaya", "orang", "tiket", "keretapi",
    "kerana", "tetapi",
}
_CZECH = {
    "a", "v", "na", "se", "je", "jsou", "to", "že", "pro", "s", "z", "do",
    "není", "ano", "ne", "dobrý", "den", "děkuji", "prosím", "česká",
    "praha", "cestování", "kultura", "hudba", "vlak", "nádraží", "muzeum",
    "město", "já", "ty", "my", "vy", "také", "ale",
}
_SWEDISH = {
    "och", "i", "att", "är", "det", "en", "ett", "jag", "du", "han", "hon",
    "vi", "ni", "inte", "med", "för", "på", "av", "som", "bra", "tack",
    "hej", "välkommen", "resa", "kultur", "musik", "sverige", "stockholm",
    "tåg", "station", "museum", "stad", "också", "men",
}
_DANISH = {
    "og", "i", "at", "er", "det", "en", "et", "jeg", "du", "han", "hun",
    "vi", "ikke", "med", "for", "på", "af", "som", "god", "tak", "hej",
    "velkommen", "rejse", "kultur", "musik", "danmark", "københavn",
    "tog", "station", "museum", "by", "også", "men", "jeg", "vil", "gerne",
    "bestille", "billet",
}
_NORWEGIAN = {
    "og", "i", "at", "er", "det", "en", "et", "jeg", "du", "han", "hun",
    "vi", "dere", "ikke", "med", "for", "på", "av", "som", "bra", "takk",
    "hei", "velkommen", "reise", "kultur", "musikk", "norge", "oslo",
    "tog", "stasjon", "museum", "by", "også", "men", "jeg", "vil", "gjerne",
    "bestille", "billett",
}

_UKRAINIAN_WORDS = {
    "і", "й", "та", "що", "це", "для", "є", "я", "ви", "ми", "дякую",
    "ласка", "київ", "україна", "будь", "можна", "дуже", "добре", "де",
    "як", "не", "на", "з", "до", "поїзд", "вокзал", "музей", "місто",
}
_BULGARIAN_WORDS = {
    "и", "в", "на", "е", "се", "за", "с", "не", "от", "че", "това",
    "българия", "софия", "благодаря", "моля", "много", "добре", "къде",
    "как", "влак", "гара", "музей", "град", "също", "но", "здравейте",
    "аз", "съм", "турист", "български", "благодаря", "моля",
}
_UKRAINIAN_CHARS = set("іїєґІЇЄҐ")
_WELSH = {"helo", "bore", "da", "diolch", "cymraeg", "cymru", "cariad", "gyda", "mae", "yn"}
_ESTONIAN = {"tere", "aitäh", "eesti", "see", "on", "ja", "ei", "kõik", "väga", "hea"}
_BASQUE = {"kaixo", "eskerrik", "asko", "euskara", "eta", "bat", "da", "ez", "oso", "ondo"}
_LATVIAN = {"sveiki", "paldies", "latviešu", "un", "ir", "nav", "tas", "ļoti", "labi", "ar"}
_KAZAKH_CHARS = set("әғқңөұүһіӘҒҚҢӨҰҮҺІ")

_LATIN = {
    "cy": _WELSH,
    "et": _ESTONIAN,
    "eu": _BASQUE,
    "lv": _LATVIAN,
    "en": _ENGLISH,
    "fr": _FRENCH,
    "de": _GERMAN,
    "es": _SPANISH,
    "pt-BR": _PORTUGUESE,
}
_ACCENTS = {
    "fr": "àâäçéèêëîïôöùûüÿœæ",
    "pt-BR": "ãõáâàçéêíóôõúü",
    "de": "äöüß",
    "es": "ñáéíóúü¿¡",
}
_LATIN.update({
    "it": _ITALIAN,
    "nl": _DUTCH,
    "pl": _POLISH,
    "tr": _TURKISH,
    "vi": _VIETNAMESE,
    "id": _INDONESIAN,
    "ms": _MALAY,
    "cs": _CZECH,
    "sv": _SWEDISH,
    "da": _DANISH,
    "nb": _NORWEGIAN,
})
_ACCENTS.update({
    "it": "àèéìíîòóùú",
    "nl": "áéíóúâêîôûäëïöü",
    "pl": "ąćęłńóśźż",
    "tr": "çğıöşü",
    "vi": "ăâđêôơưàảãáạằẳẵắặầẩẫấậèẻẽéẹềểễếệìỉĩíịòỏõóọồổỗốộờởỡớợùủũúụừửữứựỳỷỹýỵ",
    "cs": "áčďéěíňóřšťúůýž",
    "sv": "åäö",
    "da": "æøå",
    "nb": "æøå",
    "cy": "ŵŷâêîôûäëïöü",
    "et": "õäöüšž",
    "eu": "ñáéíóúü",
    "lv": "āčēģīķļņšūž",
})
_PERSIAN_CHARS = set("پچژگکیۀ")
_PERSIAN_WORDS = {
    "در", "که", "این", "است", "برای", "فارسی", "تهران", "ایران",
    "می", "شود", "کرد", "نه", "سفر", "فرهنگ", "موسیقی",
}


@dataclass(frozen=True)
class Detection:
    """语言检测结果。"""

    language: str | None
    confidence: float
    reliable: bool
    method: str

    def to_dict(self) -> dict:
        """转为 API 可序列化对象。"""
        return asdict(self)


def detect_language(text: str) -> Detection:
    """检测文本语言；无法可靠判断时不返回语言。"""
    value = (text or "").strip()
    if not value:
        return Detection(None, 0.0, False, "empty")
    if any(_is_kana(ch) for ch in value):
        return Detection("ja", 0.99, True, "script")
    if any(_is_hangul(ch) for ch in value):
        return Detection("ko", 0.99, True, "script")
    if any(_is_devanagari(ch) for ch in value):
        return Detection("hi", 0.99, True, "script")
    if any(_is_thai(ch) for ch in value):
        return Detection("th", 0.99, True, "script")
    if any(_is_hebrew(ch) for ch in value):
        return Detection("he", 0.99, True, "script")
    if any(_is_greek(ch) for ch in value):
        return Detection("el", 0.99, True, "script")
    if any(_is_arabic(ch) for ch in value):
        if any(ch in _PERSIAN_CHARS for ch in value) or any(
                word in value for word in _PERSIAN_WORDS):
            return Detection("fa", 0.95, True, "script")
        return Detection("ar", 0.99, True, "script")
    if any(_is_cyrillic(ch) for ch in value):
        if any(ch in _KAZAKH_CHARS for ch in value):
            return Detection("kk", 0.95, True, "script")
        if any(ch in _UKRAINIAN_CHARS for ch in value):
            return Detection("uk", 0.95, True, "script")
        words = _CYRILLIC_TOKEN.findall(value.lower())
        uk = sum(1 for word in words if word in _UKRAINIAN_WORDS)
        bg = sum(1 for word in words if word in _BULGARIAN_WORDS)
        if bg >= 2 and bg > uk:
            return Detection("bg", 0.85, True, "script")
        return Detection("ru", 0.95, True, "script")
    if any(_is_cjk(ch) for ch in value):
        return Detection("zh-CN", 0.9, True, "script")
    return _detect_latin(value)


def _detect_latin(text: str) -> Detection:
    """用高频词和变音符号区分拉丁语系。"""
    lowered = text.lower()
    tokens = [token.strip("'") for token in _TOKEN.findall(lowered)]
    scores = {code: 0 for code in _LATIN}
    for token in tokens:
        if not token:
            continue
        for code, words in _LATIN.items():
            if token in words:
                scores[code] += 1
    for code, accents in _ACCENTS.items():
        scores[code] += sum(2 for ch in lowered if ch in accents)
    ordered = sorted(scores.items(), key=lambda item: item[1], reverse=True)
    top_code, top_score = ordered[0]
    second_score = ordered[1][1] if len(ordered) > 1 else 0
    margin = top_score - second_score
    letters = sum(1 for ch in text if ch.isalpha())
    if top_score == 0 or letters < 2:
        return Detection(None, 0.0, False, "latin")
    if top_score >= 3 and margin >= 2:
        return Detection(top_code, 0.92, True, "latin")
    if top_score >= 2 and margin >= 1:
        return Detection(top_code, 0.8, True, "latin")
    if top_score == 1 and second_score == 0:
        return Detection(top_code, 0.68, True, "latin")
    return Detection(None, 0.4, False, "latin")


def _is_devanagari(ch: str) -> bool:
    """判断天城文（印地语）。"""
    return 0x0900 <= ord(ch) <= 0x097F


def _is_thai(ch: str) -> bool:
    """判断泰文字母。"""
    return 0x0E00 <= ord(ch) <= 0x0E7F


def _is_hebrew(ch: str) -> bool:
    """判断希伯来字母。"""
    return 0x0590 <= ord(ch) <= 0x05FF


def _is_greek(ch: str) -> bool:
    """判断希腊字母。"""
    return 0x0370 <= ord(ch) <= 0x03FF or 0x1F00 <= ord(ch) <= 0x1FFF


def _is_cjk(ch: str) -> bool:
    """判断中日韩统一表意文字。"""
    code = ord(ch)
    return (0x4E00 <= code <= 0x9FFF or 0x3400 <= code <= 0x4DBF
            or 0xF900 <= code <= 0xFAFF)


def _is_kana(ch: str) -> bool:
    """判断日文假名。"""
    code = ord(ch)
    return 0x3040 <= code <= 0x309F or 0x30A0 <= code <= 0x30FF


def _is_hangul(ch: str) -> bool:
    """判断韩文 Hangul。"""
    code = ord(ch)
    return 0xAC00 <= code <= 0xD7AF or 0x1100 <= code <= 0x11FF or 0x3130 <= code <= 0x318F


def _is_arabic(ch: str) -> bool:
    """判断阿拉伯字母。"""
    code = ord(ch)
    return 0x0600 <= code <= 0x06FF or 0x0750 <= code <= 0x077F or 0x08A0 <= code <= 0x08FF


def _is_cyrillic(ch: str) -> bool:
    """判断西里尔字母。"""
    code = ord(ch)
    return 0x0400 <= code <= 0x04FF or 0x0500 <= code <= 0x052F

