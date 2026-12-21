import hashlib
import json
import os
import re
import threading

if os.name == "nt":
    import winreg
else:
    winreg = None

APP_NAME = "AI Studio Local Reader"

APP_DIR = os.path.dirname(os.path.abspath(__file__))
ROOT_DIR = os.path.dirname(APP_DIR)
WEB_DIR = os.path.join(APP_DIR, "web")
DATA_DIR = os.path.join(ROOT_DIR, "data")
CACHE_DIR = os.path.join(DATA_DIR, "cache")
MEDIA_CACHE_DIR = os.path.join(DATA_DIR, "media")
LOCAL_CHATS_DIR = os.path.join(DATA_DIR, "local_chats")
DB_PATH = os.path.join(DATA_DIR, "index.db")
SETTINGS_PATH = os.path.join(DATA_DIR, "settings.json")

DEFAULT_SEED_DIR = r"C:\Users\Stark\Download\myhome\Prompt"

TARGET_FOLDER_NAME = "Google AI Studio"

DRIVE_FOLDER_NAMES = (
    "My Drive",
    "ملفاتي",
    "Mon Drive",
    "Mi unidad",
    "Meine Ablage",
    "O meu disco",
    "Il mio Drive",
    "Mijn Drive",
)

TARGET_FOLDER_CANDIDATES = (
    [os.path.join(name, "Google AI Studio") for name in DRIVE_FOLDER_NAMES]
    + [
        os.path.join("Shared drives", "Google AI Studio"),
        "Google AI Studio",
    ]
)

SKIP_TOP_LEVEL_DIRS = {
    "windows",
    "program files",
    "program files (x86)",
    "programdata",
    "$recycle.bin",
    "system volume information",
    "recovery",
    "perflogs",
    "msocache",
}

KNOWN_EXTENSIONS = {
    ".png", ".jpg", ".jpeg", ".gif", ".webp", ".bmp", ".svg", ".ico", ".tiff", ".tif", ".avif", ".heic",
    ".mp3", ".wav", ".ogg", ".flac", ".m4a", ".aac", ".wma", ".opus", ".amr",
    ".mp4", ".mkv", ".avi", ".mov", ".wmv", ".webm", ".m4v", ".3gp", ".3gpp", ".flv",
    ".pdf", ".doc", ".docx", ".xls", ".xlsx", ".ppt", ".pptx", ".odt", ".ods", ".odp", ".rtf",
    ".txt", ".md", ".csv", ".tsv", ".json", ".xml", ".yaml", ".yml", ".toml", ".ini", ".cfg", ".log",
    ".py", ".js", ".ts", ".jsx", ".tsx", ".html", ".htm", ".css", ".scss", ".less", ".php", ".rb",
    ".java", ".c", ".cpp", ".cc", ".h", ".hpp", ".cs", ".go", ".rs", ".swift", ".kt", ".sql",
    ".sh", ".bash", ".bat", ".cmd", ".ps1", ".vbs", ".lua", ".r", ".ipynb", ".env",
    ".zip", ".rar", ".7z", ".tar", ".gz", ".bz2", ".xz", ".iso",
    ".exe", ".msi", ".apk", ".dll", ".bin", ".db", ".sqlite", ".sqlite3", ".srt", ".vtt", ".ass",
}

TEXT_READABLE_EXTENSIONS = {
    ".txt", ".md", ".csv", ".tsv", ".json", ".xml", ".yaml", ".yml", ".toml", ".ini", ".cfg", ".log",
    ".py", ".js", ".ts", ".jsx", ".tsx", ".html", ".htm", ".css", ".scss", ".less", ".php", ".rb",
    ".java", ".c", ".cpp", ".cc", ".h", ".hpp", ".cs", ".go", ".rs", ".swift", ".kt", ".sql",
    ".sh", ".bash", ".bat", ".cmd", ".ps1", ".vbs", ".lua", ".r", ".ipynb", ".env", ".srt", ".vtt", ".ass",
    ".svg",
}

IMAGE_EXTENSIONS = {
    ".png", ".jpg", ".jpeg", ".gif", ".webp", ".bmp", ".svg", ".ico", ".tiff", ".tif", ".avif",
}

AUDIO_EXTENSIONS = {
    ".mp3", ".wav", ".ogg", ".flac", ".m4a", ".aac", ".wma", ".opus", ".amr",
}

VIDEO_EXTENSIONS = {
    ".mp4", ".mkv", ".avi", ".mov", ".wmv", ".webm", ".m4v", ".3gp", ".3gpp", ".flv",
}

EXTENSION_PATTERN = re.compile(r"^\.[a-z][a-z0-9]{0,6}$")
PASTE_PREFIX_PATTERN = re.compile(r"^paste(?:\b|[\s_\-\d])", re.IGNORECASE)
BRANCH_PREFIX_PATTERN = re.compile(r"^(?:local\s+|branch\s+of\s+)+", re.IGNORECASE)

TAG_COLORS = {
    "a": "#ef4444",
    "b": "#f97316",
    "c": "#f59e0b",
    "d": "#eab308",
    "e": "#84cc16",
    "f": "#22c55e",
    "g": "#10b981",
    "h": "#14b8a6",
    "i": "#06b6d4",
    "j": "#0ea5e9",
    "k": "#3b82f6",
    "l": "#6366f1",
    "m": "#8b5cf6",
    "n": "#a855f7",
    "o": "#d946ef",
    "p": "#ec4899",
    "q": "#f43f5e",
    "r": "#fb7185",
    "s": "#38bdf8",
    "t": "#4ade80",
    "u": "#facc15",
    "v": "#c084fc",
    "w": "#2dd4bf",
    "x": "#fb923c",
    "y": "#a3e635",
    "z": "#94a3b8",
}

CURATED_FONTS = [
    "Inter",
    "Segoe UI",
    "Tahoma",
    "Arial",
    "Roboto",
    "Cairo",
    "Tajawal",
    "Amiri",
    "IBM Plex Sans Arabic",
    "Noto Sans Arabic",
    "Traditional Arabic",
    "Georgia",
    "Consolas",
]

SAMPLE_EN = "The quick brown fox jumps over the lazy dog 12345"
SAMPLE_AR = "مرحباً بك في قارئ محادثات الذكاء الاصطناعي السريع 12345"

DEFAULT_SETTINGS = {
    "language": "en",
    "theme": "dark",
    "auto_refresh": False,
    "auto_refresh_interval_sec": 30,
    "show_thoughts": True,
    "auto_expand_thoughts": False,
    "show_attachments_in_list": False,
    "attachment_load_mode": "on_click",
    "download_attachments_with_chat": False,
    "smart_collapse_code": True,
    "font_id": "Segoe UI",
    "font_size": 14,
    "seed_folder": DEFAULT_SEED_DIR,
    "custom_folders": [],
    "default_sort": "last_desc",
    "show_sidebar_left": True,
    "show_sidebar_right": True,
    "gemini_api_key": "",
    "chat_default_model": "gemini-3.5-flash-lite",
    "chat_stream_enabled": True,
    "chat_thinking_mode": "default",
    "chat_thinking_budget": 1024,
    "chat_temperature": "",
    "chat_max_output_tokens": 0,
    "chat_hidden_context": False,
    "chat_tool_search": False,
    "chat_tool_url_context": False,
    "chat_tool_code_execution": False,
}

_settings_lock = threading.RLock()
_fonts_lock = threading.Lock()
_cached_fonts = None


def ensure_dirs():
    for path in (DATA_DIR, CACHE_DIR, MEDIA_CACHE_DIR, LOCAL_CHATS_DIR):
        os.makedirs(path, exist_ok=True)


def _format_font_css(name):
    escaped = str(name).replace('"', "")
    return f'"{escaped}", "Segoe UI", Tahoma, Arial, system-ui, sans-serif'


def get_available_fonts(force_refresh=False):
    global _cached_fonts
    with _fonts_lock:
        if _cached_fonts is not None and not force_refresh:
            return _cached_fonts

        names = set(CURATED_FONTS)
        if winreg is not None:
            key_path = r"SOFTWARE\Microsoft\Windows NT\CurrentVersion\Fonts"
            for hive in (winreg.HKEY_LOCAL_MACHINE, winreg.HKEY_CURRENT_USER):
                try:
                    with winreg.OpenKey(hive, key_path) as key:
                        count = winreg.QueryInfoKey(key)[1]
                        for index in range(count):
                            try:
                                raw_name, _, _ = winreg.EnumValue(key, index)
                                cleaned = re.sub(r"\s*\([^)]*\)\s*$", "", str(raw_name)).strip()
                                cleaned = re.sub(r"\s*&\s*", ", ", cleaned)
                                for part in cleaned.split(","):
                                    p = part.strip()
                                    p = re.sub(
                                        r"\s+(?:Bold|Italic|Light|Regular|Medium|SemiBold|Black|Thin|ExtraLight|ExtraBold|Condensed)\s*$",
                                        "",
                                        p,
                                        flags=re.IGNORECASE,
                                    ).strip()
                                    if p and not p.startswith("@") and len(p) <= 64:
                                        names.add(p)
                            except OSError:
                                continue
                except OSError:
                    continue

        sorted_names = sorted(names, key=str.casefold)
        _cached_fonts = [
            {
                "id": font_name,
                "name": font_name,
                "css": _format_font_css(font_name),
                "sampleEn": SAMPLE_EN,
                "sampleAr": SAMPLE_AR,
            }
            for font_name in sorted_names
        ]
        return _cached_fonts


def load_settings():
    with _settings_lock:
        ensure_dirs()
        merged = dict(DEFAULT_SETTINGS)
        if os.path.isfile(SETTINGS_PATH):
            try:
                with open(SETTINGS_PATH, "r", encoding="utf-8") as f:
                    stored = json.load(f)
                if isinstance(stored, dict):
                    merged.update(stored)
            except (OSError, ValueError, TypeError):
                pass
        if not isinstance(merged.get("custom_folders"), list):
            merged["custom_folders"] = []
        if merged.get("font_id") == "inter":
            merged["font_id"] = "Inter"
        return merged


def save_settings(updates):
    with _settings_lock:
        current = load_settings()
        for key, value in updates.items():
            if key in DEFAULT_SETTINGS:
                current[key] = value
        if isinstance(current.get("font_size"), (int, float)):
            current["font_size"] = max(10, min(28, int(current["font_size"])))
        if isinstance(current.get("auto_refresh_interval_sec"), (int, float)):
            current["auto_refresh_interval_sec"] = max(10, min(3600, int(current["auto_refresh_interval_sec"])))
        if current.get("language") not in ("en", "ar"):
            current["language"] = "en"
        if current.get("theme") not in ("dark", "light"):
            current["theme"] = "dark"
        if current.get("attachment_load_mode") not in ("auto", "lazy_scroll", "on_click"):
            current["attachment_load_mode"] = "on_click"
        if current.get("default_sort") not in ("last_desc", "last_asc", "first_desc", "first_asc", "name_asc"):
            current["default_sort"] = "last_desc"
        current["gemini_api_key"] = str(current.get("gemini_api_key") or "").strip()
        current["chat_default_model"] = str(current.get("chat_default_model") or "gemini-3.5-flash-lite").strip()
        current["chat_stream_enabled"] = bool(current.get("chat_stream_enabled", True))
        current["chat_hidden_context"] = bool(current.get("chat_hidden_context", False))
        current["chat_tool_search"] = bool(current.get("chat_tool_search", False))
        current["chat_tool_url_context"] = bool(current.get("chat_tool_url_context", False))
        current["chat_tool_code_execution"] = bool(current.get("chat_tool_code_execution", False))
        if current.get("chat_thinking_mode") not in (
            "default", "off", "minimal", "low", "medium", "high", "extra_high", "budget"
        ):
            current["chat_thinking_mode"] = "default"
        try:
            current["chat_thinking_budget"] = max(0, int(current.get("chat_thinking_budget") or 0))
        except (ValueError, TypeError):
            current["chat_thinking_budget"] = 1024
        try:
            current["chat_max_output_tokens"] = max(0, int(current.get("chat_max_output_tokens") or 0))
        except (ValueError, TypeError):
            current["chat_max_output_tokens"] = 0
        tmp_path = SETTINGS_PATH + ".tmp"
        with open(tmp_path, "w", encoding="utf-8") as f:
            json.dump(current, f, ensure_ascii=False, indent=2)
        os.replace(tmp_path, SETTINGS_PATH)
        return current


def normalize_path(path):
    return os.path.normcase(os.path.abspath(path))


def generate_chat_id(source_path):
    norm = normalize_path(source_path).encode("utf-8", errors="ignore")
    return hashlib.sha1(norm).hexdigest()


def extract_drive_letter(path):
    if not path:
        return "LOCAL"
    drive, _ = os.path.splitdrive(path)
    if drive and len(drive) >= 1 and drive[0].isalpha():
        return drive[0].upper()
    return "OTHER"


def is_attachment_filename(filename):
    if not filename:
        return True
    name = filename.strip()
    if PASTE_PREFIX_PATTERN.match(name):
        return True
    _, ext = os.path.splitext(name)
    if not ext:
        return False
    ext_lower = ext.lower()
    if ext_lower in KNOWN_EXTENSIONS:
        return True
    if EXTENSION_PATTERN.match(ext_lower):
        return True
    return False


def strip_branch_prefixes(name):
    cleaned = (name or "").strip()
    previous = None
    while cleaned != previous:
        previous = cleaned
        cleaned = BRANCH_PREFIX_PATTERN.sub("", cleaned).strip()
    return cleaned.lower()


def classify_file_kind(filename, mime_type=""):
    mime = (mime_type or "").lower()
    _, ext = os.path.splitext((filename or "").lower())
    if PASTE_PREFIX_PATTERN.match((filename or "").strip()):
        return "text"
    if mime.startswith("image/") or ext in IMAGE_EXTENSIONS:
        return "image"
    if mime.startswith("audio/") or ext in AUDIO_EXTENSIONS:
        return "audio"
    if mime.startswith("video/") or ext in VIDEO_EXTENSIONS:
        return "video"
    if mime.startswith("text/") or mime in ("application/json", "application/xml", "application/javascript") or ext in TEXT_READABLE_EXTENSIONS:
        return "text"
    return "file"


def mime_to_extension(mime_type):
    mapping = {
        "image/png": ".png",
        "image/jpeg": ".jpg",
        "image/jpg": ".jpg",
        "image/gif": ".gif",
        "image/webp": ".webp",
        "image/bmp": ".bmp",
        "image/svg+xml": ".svg",
        "image/avif": ".avif",
        "audio/mpeg": ".mp3",
        "audio/mp3": ".mp3",
        "audio/wav": ".wav",
        "audio/ogg": ".ogg",
        "audio/flac": ".flac",
        "audio/mp4": ".m4a",
        "audio/aac": ".aac",
        "audio/webm": ".webm",
        "video/mp4": ".mp4",
        "video/webm": ".webm",
        "video/quicktime": ".mov",
        "application/pdf": ".pdf",
        "text/plain": ".txt",
        "text/markdown": ".md",
        "text/html": ".html",
        "text/csv": ".csv",
        "application/json": ".json",
    }
    mime = (mime_type or "").lower().split(";")[0].strip()
    return mapping.get(mime, ".bin")


def get_font_css(font_id):
    return _format_font_css(font_id or "Segoe UI")
