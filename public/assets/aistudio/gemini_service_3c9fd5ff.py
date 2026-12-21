import base64
import datetime
import json
import mimetypes
import os
import threading
import time
import urllib.error
import urllib.parse
import urllib.request

try:
    from zoneinfo import ZoneInfo
except Exception:
    ZoneInfo = None

from app.config import DATA_DIR, ensure_dirs, mime_to_extension

USAGE_PATH = os.path.join(DATA_DIR, "api_usage.json")
GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta"
GEMINI_UPLOAD_URL = "https://generativelanguage.googleapis.com/upload/v1beta/files"
MAX_INLINE_BYTES = 15 * 1024 * 1024
MAX_HISTORY_INLINE_PER_FILE = 4 * 1024 * 1024
MAX_HISTORY_INLINE_TOTAL = 10 * 1024 * 1024

DEFAULT_MODEL = "gemini-3.5-flash-lite"

FREE_MODELS = [
    {
        "id": "gemini-3.5-flash-lite",
        "label": "Gemini 3.5 Flash Lite",
        "rpm": 15,
        "tpm": 250000,
        "rpd": 500,
        "note": "Default daily driver",
    },
    {
        "id": "gemini-3.1-flash-lite",
        "label": "Gemini 3.1 Flash Lite",
        "rpm": 15,
        "tpm": 250000,
        "rpd": 500,
        "note": "High daily quota",
    },
    {
        "id": "gemini-helium",
        "label": "Gemini Helium",
        "rpm": 5,
        "tpm": 250000,
        "rpd": 20,
        "note": "Gemini 4 balanced",
    },
    {
        "id": "gemini-4-hydrogen",
        "label": "Gemini 4 Hydrogen",
        "rpm": 5,
        "tpm": 250000,
        "rpd": 20,
        "note": "Gemini 4",
    },
    {
        "id": "gemini-3.8-flash",
        "label": "Gemini 3.8 Flash",
        "rpm": 5,
        "tpm": 250000,
        "rpd": 20,
        "note": "Strong flash model",
    },
    {
        "id": "gemini-3.6-flash",
        "label": "Gemini 3.6 Flash",
        "rpm": 5,
        "tpm": 250000,
        "rpd": 20,
        "note": "Balanced flash model",
    },
    {
        "id": "gemini-3-flash-preview",
        "label": "Gemini 3 Flash Preview",
        "rpm": 5,
        "tpm": 250000,
        "rpd": 20,
        "note": "Preview flash model",
    },
    {
        "id": "gemini-2.5-flash-lite",
        "label": "Gemini 2.5 Flash Lite",
        "rpm": 10,
        "tpm": 250000,
        "rpd": 20,
        "note": "Legacy restricted",
    },
]

FREE_MODEL_MAP = {m["id"]: m for m in FREE_MODELS}

THINKING_MODES = [
    {"id": "default", "label": "Default"},
    {"id": "off", "label": "Off (Budget 0)"},
    {"id": "minimal", "label": "Minimal"},
    {"id": "low", "label": "Low"},
    {"id": "medium", "label": "Medium"},
    {"id": "high", "label": "High"},
    {"id": "extra_high", "label": "Extra High (Experimental)"},
    {"id": "budget", "label": "Custom Budget"},
]

TEXT_PLAIN_EXTS = {
    ".txt", ".md", ".csv", ".tsv", ".json", ".xml", ".yaml", ".yml", ".toml",
    ".ini", ".cfg", ".log", ".py", ".js", ".ts", ".jsx", ".tsx", ".html", ".htm",
    ".css", ".scss", ".less", ".php", ".rb", ".java", ".c", ".cpp", ".cc", ".h",
    ".hpp", ".cs", ".go", ".rs", ".swift", ".kt", ".sql", ".sh", ".bash", ".bat",
    ".cmd", ".ps1", ".vbs", ".lua", ".r", ".ipynb", ".env", ".srt", ".vtt", ".ass",
}

EXPLICIT_MIME_MAP = {
    ".png": "image/png",
    ".jpg": "image/jpeg",
    ".jpeg": "image/jpeg",
    ".webp": "image/webp",
    ".gif": "image/gif",
    ".bmp": "image/bmp",
    ".heic": "image/heic",
    ".heif": "image/heif",
    ".svg": "text/plain",
    ".pdf": "application/pdf",
    ".mp3": "audio/mpeg",
    ".wav": "audio/wav",
    ".ogg": "audio/ogg",
    ".flac": "audio/flac",
    ".m4a": "audio/mp4",
    ".aac": "audio/aac",
    ".opus": "audio/ogg",
    ".mp4": "video/mp4",
    ".webm": "video/webm",
    ".mov": "video/quicktime",
    ".mkv": "video/x-matroska",
    ".avi": "video/x-msvideo",
    ".3gp": "video/3gpp",
    ".docx": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    ".xlsx": "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
    ".pptx": "application/vnd.openxmlformats-officedocument.presentationml.presentation",
    ".odt": "application/vnd.oasis.opendocument.text",
    ".ods": "application/vnd.oasis.opendocument.spreadsheet",
    ".odp": "application/vnd.oasis.opendocument.presentation",
    ".rtf": "text/rtf",
}


class GeminiAPIError(Exception):
    def __init__(self, message, status_code=500, api_status="", details=None):
        super().__init__(message)
        self.status_code = int(status_code or 500)
        self.api_status = api_status or ""
        self.details = details or {}


def _is_us_pacific_dst(utc_dt):
    year = utc_dt.year
    march_1 = datetime.datetime(year, 3, 1, tzinfo=datetime.timezone.utc)
    first_sun_march = 1 + (6 - march_1.weekday()) % 7
    second_sun_march = first_sun_march + 7
    dst_start = datetime.datetime(year, 3, second_sun_march, 10, 0, tzinfo=datetime.timezone.utc)
    nov_1 = datetime.datetime(year, 11, 1, tzinfo=datetime.timezone.utc)
    first_sun_nov = 1 + (6 - nov_1.weekday()) % 7
    dst_end = datetime.datetime(year, 11, first_sun_nov, 9, 0, tzinfo=datetime.timezone.utc)
    return dst_start <= utc_dt < dst_end


def get_pacific_now():
    utc_now = datetime.datetime.now(datetime.timezone.utc)
    if ZoneInfo is not None:
        try:
            return utc_now.astimezone(ZoneInfo("America/Los_Angeles"))
        except Exception:
            pass
    offset_hours = -7 if _is_us_pacific_dst(utc_now) else -8
    tz = datetime.timezone(datetime.timedelta(hours=offset_hours))
    return utc_now.astimezone(tz)


def get_pacific_reset_info():
    pt_now = get_pacific_now()
    next_date = pt_now.date() + datetime.timedelta(days=1)
    if ZoneInfo is not None:
        try:
            pt_tz = ZoneInfo("America/Los_Angeles")
            next_midnight = datetime.datetime(next_date.year, next_date.month, next_date.day, 0, 0, 0, tzinfo=pt_tz)
            secs = max(0, int((next_midnight - pt_now).total_seconds()))
            return pt_now.strftime("%Y-%m-%d"), next_midnight.astimezone(datetime.timezone.utc).isoformat(), secs
        except Exception:
            pass
    utc_approx = datetime.datetime(next_date.year, next_date.month, next_date.day, 8, 0, 0, tzinfo=datetime.timezone.utc)
    if _is_us_pacific_dst(utc_approx):
        utc_approx = utc_approx - datetime.timedelta(hours=1)
    secs = max(0, int((utc_approx - datetime.datetime.now(datetime.timezone.utc)).total_seconds()))
    return pt_now.strftime("%Y-%m-%d"), utc_approx.isoformat(), secs


def utc_iso_now():
    return datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000Z")


def guess_upload_mime(filename, provided_mime=""):
    _, ext = os.path.splitext((filename or "").lower())
    if ext in EXPLICIT_MIME_MAP:
        return EXPLICIT_MIME_MAP[ext]
    if ext in TEXT_PLAIN_EXTS:
        return "text/plain"
    clean = (provided_mime or "").split(";")[0].strip().lower()
    if clean and clean != "application/octet-stream":
        if clean.startswith(("application/x-python", "application/javascript", "text/javascript")):
            return "text/plain"
        return clean
    guessed, _ = mimetypes.guess_type(filename or "")
    if guessed:
        if guessed.startswith(("application/x-python", "application/javascript", "text/javascript")):
            return "text/plain"
        return guessed
    return "application/octet-stream"


def _classify_attachment_type(mime_type, filename=""):
    m = (mime_type or "").lower()
    _, ext = os.path.splitext((filename or "").lower())
    if m.startswith("image/") and ext != ".svg":
        return "image"
    if m.startswith("audio/"):
        return "audio"
    if m.startswith("video/"):
        return "video"
    if m.startswith("text/") or ext in TEXT_PLAIN_EXTS:
        return "text"
    return "file"


def build_hidden_context_line(model, thinking_mode, thinking_budget, tools_cfg, stream_enabled):
    active_tools = []
    if tools_cfg.get("google_search"):
        active_tools.append("search")
    if tools_cfg.get("url_context"):
        active_tools.append("url")
    if tools_cfg.get("code_execution"):
        active_tools.append("code")
    tools_label = ",".join(active_tools) if active_tools else "none"
    if thinking_mode == "budget":
        think_label = f"budget:{int(thinking_budget or 0)}"
    else:
        think_label = str(thinking_mode or "default")
    local_ts = datetime.datetime.now().strftime("%Y-%m-%d %H:%M")
    return (
        f"[Meta: model={model} | thinking={think_label} | tools={tools_label} "
        f"| stream={'on' if stream_enabled else 'off'} | time={local_ts}]"
    )


class UsageTracker:
    def __init__(self, path=USAGE_PATH):
        ensure_dirs()
        self.path = path
        self._lock = threading.RLock()
        self._data = self._load()

    def _empty_totals(self):
        return {
            "requests": 0,
            "errors": 0,
            "errors_429": 0,
            "input_tokens": 0,
            "output_tokens": 0,
            "thought_tokens": 0,
            "total_tokens": 0,
            "cached_tokens": 0,
        }

    def _empty_model_stats(self):
        stats = self._empty_totals()
        stats["last_request_at"] = 0.0
        stats["minute_events"] = []
        return stats

    def _empty_state(self, day_key):
        return {
            "day_key": day_key,
            "totals": self._empty_totals(),
            "models": {},
            "history": {},
        }

    def _load(self):
        day_key, _, _ = get_pacific_reset_info()
        if os.path.isfile(self.path):
            try:
                with open(self.path, "r", encoding="utf-8") as f:
                    raw = json.load(f)
                if isinstance(raw, dict):
                    raw.setdefault("day_key", day_key)
                    raw.setdefault("totals", self._empty_totals())
                    raw.setdefault("models", {})
                    raw.setdefault("history", {})
                    return raw
            except (OSError, ValueError, TypeError):
                pass
        return self._empty_state(day_key)

    def _save_locked(self):
        os.makedirs(os.path.dirname(self.path), exist_ok=True)
        tmp = self.path + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(self._data, f, ensure_ascii=False, indent=2)
        os.replace(tmp, self.path)

    def _rollover_locked(self):
        today_key, _, _ = get_pacific_reset_info()
        prev_key = self._data.get("day_key")
        if prev_key != today_key:
            prev_totals = self._data.get("totals") or self._empty_totals()
            if prev_key and (prev_totals.get("requests", 0) > 0 or prev_totals.get("errors", 0) > 0):
                self._data.setdefault("history", {})[prev_key] = {
                    "requests": int(prev_totals.get("requests", 0)),
                    "errors": int(prev_totals.get("errors", 0)),
                    "errors_429": int(prev_totals.get("errors_429", 0)),
                    "input_tokens": int(prev_totals.get("input_tokens", 0)),
                    "output_tokens": int(prev_totals.get("output_tokens", 0)),
                    "thought_tokens": int(prev_totals.get("thought_tokens", 0)),
                    "total_tokens": int(prev_totals.get("total_tokens", 0)),
                    "cached_tokens": int(prev_totals.get("cached_tokens", 0)),
                }
                hist_keys = sorted(self._data["history"].keys())
                while len(hist_keys) > 30:
                    del self._data["history"][hist_keys.pop(0)]
            self._data["day_key"] = today_key
            self._data["totals"] = self._empty_totals()
            self._data["models"] = {}
            self._save_locked()

    def _prune_minutes(self, events, now_ts):
        cutoff = now_ts - 60.0
        return [ev for ev in events if isinstance(ev, list) and len(ev) == 2 and float(ev[0]) >= cutoff]

    def record_success(self, model_id, usage):
        with self._lock:
            self._rollover_locked()
            now_ts = time.time()
            in_tok = int(usage.get("promptTokenCount") or 0)
            out_tok = int(usage.get("candidatesTokenCount") or 0)
            th_tok = int(usage.get("thoughtsTokenCount") or 0)
            tot_tok = int(usage.get("totalTokenCount") or (in_tok + out_tok + th_tok))
            cached_tok = int(usage.get("cachedContentTokenCount") or 0)

            totals = self._data["totals"]
            totals["requests"] = int(totals.get("requests", 0)) + 1
            totals["input_tokens"] = int(totals.get("input_tokens", 0)) + in_tok
            totals["output_tokens"] = int(totals.get("output_tokens", 0)) + out_tok
            totals["thought_tokens"] = int(totals.get("thought_tokens", 0)) + th_tok
            totals["total_tokens"] = int(totals.get("total_tokens", 0)) + tot_tok
            totals["cached_tokens"] = int(totals.get("cached_tokens", 0)) + cached_tok

            m = self._data["models"].setdefault(model_id, self._empty_model_stats())
            m["requests"] = int(m.get("requests", 0)) + 1
            m["input_tokens"] = int(m.get("input_tokens", 0)) + in_tok
            m["output_tokens"] = int(m.get("output_tokens", 0)) + out_tok
            m["thought_tokens"] = int(m.get("thought_tokens", 0)) + th_tok
            m["total_tokens"] = int(m.get("total_tokens", 0)) + tot_tok
            m["cached_tokens"] = int(m.get("cached_tokens", 0)) + cached_tok
            m["last_request_at"] = now_ts
            events = self._prune_minutes(m.get("minute_events") or [], now_ts)
            events.append([now_ts, in_tok])
            m["minute_events"] = events
            self._save_locked()

    def record_error(self, model_id, status_code):
        with self._lock:
            self._rollover_locked()
            now_ts = time.time()
            is_429 = int(status_code or 0) == 429
            totals = self._data["totals"]
            totals["errors"] = int(totals.get("errors", 0)) + 1
            if is_429:
                totals["errors_429"] = int(totals.get("errors_429", 0)) + 1
            m = self._data["models"].setdefault(model_id, self._empty_model_stats())
            m["errors"] = int(m.get("errors", 0)) + 1
            if is_429:
                m["errors_429"] = int(m.get("errors_429", 0)) + 1
            m["last_request_at"] = now_ts
            events = self._prune_minutes(m.get("minute_events") or [], now_ts)
            events.append([now_ts, 0])
            m["minute_events"] = events
            self._save_locked()

    def reset_today(self):
        with self._lock:
            day_key, _, _ = get_pacific_reset_info()
            self._data["day_key"] = day_key
            self._data["totals"] = self._empty_totals()
            self._data["models"] = {}
            self._save_locked()
            return self.get_snapshot()

    def get_snapshot(self):
        with self._lock:
            self._rollover_locked()
            now_ts = time.time()
            day_key, next_reset_iso, secs_to_reset = get_pacific_reset_info()
            model_rows = []
            seen = set()

            for spec in FREE_MODELS:
                mid = spec["id"]
                seen.add(mid)
                st = self._data["models"].get(mid) or self._empty_model_stats()
                events = self._prune_minutes(st.get("minute_events") or [], now_ts)
                rpm_used = len(events)
                tpm_used = sum(int(ev[1]) for ev in events)
                model_rows.append(
                    {
                        "id": mid,
                        "label": spec["label"],
                        "note": spec["note"],
                        "rpm_limit": spec["rpm"],
                        "tpm_limit": spec["tpm"],
                        "rpd_limit": spec["rpd"],
                        "rpm_used": rpm_used,
                        "tpm_used": tpm_used,
                        "rpd_used": int(st.get("requests", 0)),
                        "errors": int(st.get("errors", 0)),
                        "errors_429": int(st.get("errors_429", 0)),
                        "input_tokens": int(st.get("input_tokens", 0)),
                        "output_tokens": int(st.get("output_tokens", 0)),
                        "thought_tokens": int(st.get("thought_tokens", 0)),
                        "total_tokens": int(st.get("total_tokens", 0)),
                        "cached_tokens": int(st.get("cached_tokens", 0)),
                        "last_request_at": float(st.get("last_request_at", 0.0)),
                    }
                )

            for mid, st in self._data["models"].items():
                if mid in seen:
                    continue
                events = self._prune_minutes(st.get("minute_events") or [], now_ts)
                model_rows.append(
                    {
                        "id": mid,
                        "label": mid,
                        "note": "Custom model",
                        "rpm_limit": 0,
                        "tpm_limit": 0,
                        "rpd_limit": 0,
                        "rpm_used": len(events),
                        "tpm_used": sum(int(ev[1]) for ev in events),
                        "rpd_used": int(st.get("requests", 0)),
                        "errors": int(st.get("errors", 0)),
                        "errors_429": int(st.get("errors_429", 0)),
                        "input_tokens": int(st.get("input_tokens", 0)),
                        "output_tokens": int(st.get("output_tokens", 0)),
                        "thought_tokens": int(st.get("thought_tokens", 0)),
                        "total_tokens": int(st.get("total_tokens", 0)),
                        "cached_tokens": int(st.get("cached_tokens", 0)),
                        "last_request_at": float(st.get("last_request_at", 0.0)),
                    }
                )

            return {
                "day_key": day_key,
                "next_reset_iso": next_reset_iso,
                "seconds_to_reset": secs_to_reset,
                "totals": dict(self._data.get("totals") or self._empty_totals()),
                "models": model_rows,
                "history": dict(self._data.get("history") or {}),
            }


def _parse_http_error(exc):
    status_code = getattr(exc, "code", 500) or 500
    raw = ""
    try:
        raw = exc.read().decode("utf-8", errors="replace")
    except Exception:
        raw = str(exc)
    msg = raw
    api_status = ""
    parsed = {}
    try:
        obj = json.loads(raw)
        err = obj.get("error") if isinstance(obj, dict) else None
        if isinstance(err, dict):
            msg = err.get("message") or raw
            api_status = err.get("status") or ""
            parsed = err
    except (ValueError, TypeError):
        pass

    if status_code == 429:
        prefix = "Rate limit exceeded (429 RESOURCE_EXHAUSTED): "
    elif status_code == 403:
        prefix = "Forbidden / API Key or Tool permission denied (403): "
    elif status_code == 400:
        prefix = "Bad Request (400): "
    elif status_code == 404:
        prefix = "Model or endpoint not found (404): "
    else:
        prefix = f"HTTP {status_code}: "
    return GeminiAPIError(prefix + str(msg).strip(), status_code=status_code, api_status=api_status, details=parsed)


def _merge_grounding(dst, src):
    if not isinstance(src, dict):
        return dst
    if dst is None:
        dst = {"queries": [], "sources": []}
    for q in src.get("webSearchQueries") or []:
        qs = str(q).strip()
        if qs and qs not in dst["queries"]:
            dst["queries"].append(qs)
    existing_uris = {s.get("uri") for s in dst["sources"]}
    for ch in src.get("groundingChunks") or []:
        web = ch.get("web") if isinstance(ch, dict) else None
        if isinstance(web, dict) and web.get("uri"):
            uri = str(web["uri"])
            if uri not in existing_uris:
                existing_uris.add(uri)
                dst["sources"].append({"uri": uri, "title": str(web.get("title") or uri)})
    return dst


def _merge_url_context(dst, src):
    if not isinstance(src, dict):
        return dst
    if dst is None:
        dst = []
    seen = {u.get("url") for u in dst}
    for entry in src.get("urlMetadata") or []:
        if isinstance(entry, dict) and entry.get("retrievedUrl"):
            url = str(entry["retrievedUrl"])
            if url not in seen:
                seen.add(url)
                dst.append(
                    {
                        "url": url,
                        "status": str(entry.get("urlRetrievalStatus") or ""),
                    }
                )
    return dst


class GeminiService:
    def __init__(self):
        self.usage = UsageTracker()

    def get_catalog(self):
        return {
            "default_model": DEFAULT_MODEL,
            "models": FREE_MODELS,
            "thinking_modes": THINKING_MODES,
        }

    def list_remote_models(self, api_key):
        key = (api_key or "").strip()
        if not key:
            raise GeminiAPIError("API key is empty. Add your Gemini API key in Settings.", status_code=400)
        models = []
        page_token = ""
        for _ in range(5):
            qs = urllib.parse.urlencode({"pageSize": 200, "pageToken": page_token} if page_token else {"pageSize": 200})
            url = f"{GEMINI_API_BASE}/models?{qs}"
            req = urllib.request.Request(url, headers={"x-goog-api-key": key}, method="GET")
            try:
                with urllib.request.urlopen(req, timeout=25) as resp:
                    data = json.loads(resp.read().decode("utf-8"))
            except urllib.error.HTTPError as exc:
                raise _parse_http_error(exc)
            except Exception as exc:
                raise GeminiAPIError(f"Network error: {exc}", status_code=502)

            for m in data.get("models") or []:
                methods = m.get("supportedGenerationMethods") or []
                if "generateContent" in methods:
                    raw_name = str(m.get("name") or "")
                    short_id = raw_name.split("/", 1)[1] if raw_name.startswith("models/") else raw_name
                    models.append(
                        {
                            "id": short_id,
                            "displayName": str(m.get("displayName") or short_id),
                            "inputTokenLimit": int(m.get("inputTokenLimit") or 0),
                            "outputTokenLimit": int(m.get("outputTokenLimit") or 0),
                        }
                    )
            page_token = str(data.get("nextPageToken") or "")
            if not page_token:
                break
        return models

    def upload_file_resumable(self, api_key, file_path, mime_type, display_name):
        size = os.path.getsize(file_path)
        meta_body = json.dumps({"file": {"display_name": display_name or os.path.basename(file_path)}}).encode("utf-8")
        start_req = urllib.request.Request(
            GEMINI_UPLOAD_URL,
            data=meta_body,
            headers={
                "x-goog-api-key": api_key,
                "X-Goog-Upload-Protocol": "resumable",
                "X-Goog-Upload-Command": "start",
                "X-Goog-Upload-Header-Content-Length": str(size),
                "X-Goog-Upload-Header-Content-Type": mime_type,
                "Content-Type": "application/json",
            },
            method="POST",
        )
        try:
            with urllib.request.urlopen(start_req, timeout=60) as resp:
                upload_url = resp.headers.get("X-Goog-Upload-URL") or resp.headers.get("x-goog-upload-url")
        except urllib.error.HTTPError as exc:
            raise _parse_http_error(exc)
        except Exception as exc:
            raise GeminiAPIError(f"File upload init failed: {exc}", status_code=502)

        if not upload_url:
            raise GeminiAPIError("Gemini upload server did not return upload URL.", status_code=502)

        with open(file_path, "rb") as f:
            file_bytes = f.read()

        up_req = urllib.request.Request(
            upload_url,
            data=file_bytes,
            headers={
                "Content-Length": str(size),
                "X-Goog-Upload-Offset": "0",
                "X-Goog-Upload-Command": "upload, finalize",
            },
            method="POST",
        )
        try:
            with urllib.request.urlopen(up_req, timeout=300) as resp:
                up_data = json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as exc:
            raise _parse_http_error(exc)
        except Exception as exc:
            raise GeminiAPIError(f"File upload failed: {exc}", status_code=502)

        file_obj = up_data.get("file") if isinstance(up_data, dict) else None
        if not isinstance(file_obj, dict) or not file_obj.get("uri"):
            raise GeminiAPIError("Invalid file upload response from Gemini.", status_code=502)

        file_api_name = str(file_obj.get("name") or "")
        deadline = time.time() + 120.0
        while str(file_obj.get("state") or "").upper() == "PROCESSING" and time.time() < deadline:
            time.sleep(2.0)
            poll_req = urllib.request.Request(
                f"{GEMINI_API_BASE}/{file_api_name}",
                headers={"x-goog-api-key": api_key},
                method="GET",
            )
            try:
                with urllib.request.urlopen(poll_req, timeout=30) as resp:
                    file_obj = json.loads(resp.read().decode("utf-8"))
            except urllib.error.HTTPError as exc:
                raise _parse_http_error(exc)

        if str(file_obj.get("state") or "").upper() == "FAILED":
            raise GeminiAPIError("Gemini failed to process the uploaded file.", status_code=400)

        return {
            "fileUri": str(file_obj["uri"]),
            "mimeType": str(file_obj.get("mimeType") or mime_type),
            "name": file_api_name,
        }

    def prepare_attachment_part(self, api_key, file_path, mime_type, display_name):
        size = os.path.getsize(file_path)
        if size <= MAX_INLINE_BYTES:
            with open(file_path, "rb") as f:
                encoded = base64.b64encode(f.read()).decode("ascii")
            return {"inlineData": {"mimeType": mime_type, "data": encoded}}, None
        uploaded = self.upload_file_resumable(api_key, file_path, mime_type, display_name)
        return {"fileData": {"mimeType": uploaded["mimeType"], "fileUri": uploaded["fileUri"]}}, uploaded

    def build_contents(self, history_messages, new_user_text, new_user_parts, hidden_context_line, media_dir):
        contents = []
        history_inline_used = 0

        def push_turn(role, parts):
            clean_parts = [p for p in parts if isinstance(p, dict) and p]
            if not clean_parts:
                return
            if contents and contents[-1]["role"] == role:
                contents[-1]["parts"].extend(clean_parts)
            else:
                contents.append({"role": role, "parts": clean_parts})

        for msg in history_messages or []:
            role = "model" if str(msg.get("role") or "").lower() == "model" else "user"
            if role == "model" and isinstance(msg.get("rawModelParts"), list) and msg["rawModelParts"]:
                push_turn("model", list(msg["rawModelParts"]))
                continue

            parts = []
            if role == "user" and media_dir:
                for att in msg.get("attachments") or []:
                    if att.get("fileUri"):
                        parts.append(
                            {
                                "fileData": {
                                    "mimeType": att.get("uploadMimeType") or att.get("mimeType") or "application/octet-stream",
                                    "fileUri": att["fileUri"],
                                }
                            }
                        )
                    elif att.get("source") == "inline" and att.get("saved") and att.get("localFile"):
                        fn = os.path.basename(att["localFile"])
                        fp = os.path.join(media_dir, fn)
                        if os.path.isfile(fp):
                            fsize = os.path.getsize(fp)
                            if (
                                fsize <= MAX_HISTORY_INLINE_PER_FILE
                                and history_inline_used + fsize <= MAX_HISTORY_INLINE_TOTAL
                            ):
                                try:
                                    with open(fp, "rb") as f:
                                        b64 = base64.b64encode(f.read()).decode("ascii")
                                    mime = guess_upload_mime(att.get("name") or fn, att.get("mimeType") or "")
                                    parts.append({"inlineData": {"mimeType": mime, "data": b64}})
                                    history_inline_used += fsize
                                except OSError:
                                    pass
                    elif att.get("source") == "uri" and att.get("fileUri"):
                        parts.append(
                            {
                                "fileData": {
                                    "mimeType": att.get("mimeType") or "application/octet-stream",
                                    "fileUri": att["fileUri"],
                                }
                            }
                        )

            txt = str(msg.get("text") or "")
            if txt:
                parts.append({"text": txt})
            push_turn(role, parts)

        final_parts = []
        if hidden_context_line:
            final_parts.append({"text": hidden_context_line})
        final_parts.extend(new_user_parts or [])
        if new_user_text:
            final_parts.append({"text": new_user_text})
        if not final_parts:
            final_parts.append({"text": " "})
        push_turn("user", final_parts)

        if contents and contents[0]["role"] == "model":
            contents.insert(0, {"role": "user", "parts": [{"text": "(Continued conversation)"}]})

        return contents

    def build_request_body(
        self,
        contents,
        system_instruction="",
        thinking_mode="default",
        thinking_budget=None,
        temperature=None,
        max_output_tokens=None,
        tools_cfg=None,
    ):
        body = {"contents": contents}
        sys_txt = str(system_instruction or "").strip()
        if sys_txt:
            body["systemInstruction"] = {"parts": [{"text": sys_txt}]}

        gen_cfg = {}
        if max_output_tokens not in (None, "", 0, "0"):
            try:
                mot = int(max_output_tokens)
                if mot > 0:
                    gen_cfg["maxOutputTokens"] = mot
            except (ValueError, TypeError):
                pass
        if temperature not in (None, ""):
            try:
                gen_cfg["temperature"] = float(temperature)
            except (ValueError, TypeError):
                pass

        t_mode = str(thinking_mode or "default").lower()
        if t_mode == "off":
            gen_cfg["thinkingConfig"] = {"thinkingBudget": 0}
        elif t_mode == "budget":
            try:
                bval = int(thinking_budget or 0)
            except (ValueError, TypeError):
                bval = 0
            gen_cfg["thinkingConfig"] = {"thinkingBudget": max(0, bval), "includeThoughts": True}
        elif t_mode in ("minimal", "low", "medium", "high", "extra_high"):
            gen_cfg["thinkingConfig"] = {"thinkingLevel": t_mode.upper(), "includeThoughts": True}

        if gen_cfg:
            body["generationConfig"] = gen_cfg

        tools = []
        tcfg = tools_cfg or {}
        if tcfg.get("google_search"):
            tools.append({"googleSearch": {}})
        if tcfg.get("url_context"):
            tools.append({"urlContext": {}})
        if tcfg.get("code_execution"):
            tools.append({"codeExecution": {}})
        if tools:
            body["tools"] = tools

        return body

    def _save_generated_inline(self, inline_obj, media_out_dir, chat_id, counter):
        mime = str(inline_obj.get("mimeType") or "application/octet-stream")
        raw_b64 = inline_obj.get("data")
        if not isinstance(raw_b64, str) or not raw_b64 or not media_out_dir:
            return None
        ext = mime_to_extension(mime)
        fname = f"gen_{int(time.time() * 1000)}_{counter[0]}{ext}"
        counter[0] += 1
        os.makedirs(media_out_dir, exist_ok=True)
        binary = base64.b64decode(raw_b64, validate=False)
        with open(os.path.join(media_out_dir, fname), "wb") as f:
            f.write(binary)
        return {
            "type": _classify_attachment_type(mime, fname),
            "source": "inline",
            "mimeType": mime,
            "name": fname,
            "localFile": fname,
            "saved": True,
            "size": len(binary),
            "url": f"/api/media/{chat_id}/{fname}",
        }

    def _consume_chunk(self, payload, acc, media_out_dir, chat_id, gen_counter):
        emitted = []
        pf = payload.get("promptFeedback")
        if isinstance(pf, dict) and pf.get("blockReason"):
            acc["blockReason"] = str(pf.get("blockReason"))
            acc["blockMessage"] = str(pf.get("blockReasonMessage") or "")

        um = payload.get("usageMetadata")
        if isinstance(um, dict) and um:
            acc["usage"] = um

        if payload.get("modelVersion"):
            acc["modelVersion"] = str(payload["modelVersion"])

        candidates = payload.get("candidates") or []
        if not candidates:
            return emitted

        cand = candidates[0] if isinstance(candidates[0], dict) else {}
        if cand.get("finishReason"):
            acc["finishReason"] = str(cand["finishReason"])

        if isinstance(cand.get("groundingMetadata"), dict):
            acc["grounding"] = _merge_grounding(acc["grounding"], cand["groundingMetadata"])

        if isinstance(cand.get("urlContextMetadata"), dict):
            acc["urlContext"] = _merge_url_context(acc["urlContext"], cand["urlContextMetadata"])

        content = cand.get("content") if isinstance(cand.get("content"), dict) else {}
        for part in content.get("parts") or []:
            if not isinstance(part, dict):
                continue

            if isinstance(part.get("inlineData"), dict):
                saved_att = self._save_generated_inline(part["inlineData"], media_out_dir, chat_id, gen_counter)
                if saved_att:
                    acc["attachments"].append(saved_att)
                    emitted.append({"event": "tool", "attachment": saved_att})
                continue

            raw_copy = {k: v for k, v in part.items() if k != "inlineData"}
            if raw_copy.get("thought") is True and "text" in raw_copy:
                delta = str(raw_copy.get("text") or "")
                if delta:
                    acc["thought"] += delta
                    emitted.append({"event": "thought", "delta": delta})
                sig = raw_copy.get("thoughtSignature")
                if (
                    acc["rawModelParts"]
                    and acc["rawModelParts"][-1].get("thought") is True
                    and "text" in acc["rawModelParts"][-1]
                    and not acc["rawModelParts"][-1].get("thoughtSignature")
                    and not sig
                ):
                    acc["rawModelParts"][-1]["text"] += delta
                else:
                    acc["rawModelParts"].append(raw_copy)
                continue

            if "text" in raw_copy and raw_copy.get("thought") is not True:
                delta = str(raw_copy.get("text") or "")
                if delta:
                    acc["text"] += delta
                    emitted.append({"event": "text", "delta": delta})
                sig = raw_copy.get("thoughtSignature")
                if (
                    acc["rawModelParts"]
                    and "text" in acc["rawModelParts"][-1]
                    and acc["rawModelParts"][-1].get("thought") is not True
                    and not acc["rawModelParts"][-1].get("thoughtSignature")
                    and not sig
                ):
                    acc["rawModelParts"][-1]["text"] += delta
                else:
                    acc["rawModelParts"].append(raw_copy)
                continue

            if isinstance(part.get("executableCode"), dict) and part["executableCode"].get("code"):
                att = {
                    "type": "tool_code",
                    "source": "tool",
                    "name": "Executable Code",
                    "lang": str(part["executableCode"].get("language") or "python").lower(),
                    "code": str(part["executableCode"].get("code"))[:200000],
                }
                acc["attachments"].append(att)
                acc["rawModelParts"].append(raw_copy)
                emitted.append({"event": "tool", "attachment": att})
                continue

            if isinstance(part.get("codeExecutionResult"), dict) and part["codeExecutionResult"].get("output"):
                outcome = str(part["codeExecutionResult"].get("outcome") or "").strip()
                att = {
                    "type": "tool_code",
                    "source": "tool",
                    "name": f"Code Output {outcome}".strip(),
                    "lang": "",
                    "code": str(part["codeExecutionResult"].get("output"))[:200000],
                }
                acc["attachments"].append(att)
                acc["rawModelParts"].append(raw_copy)
                emitted.append({"event": "tool", "attachment": att})
                continue

            acc["rawModelParts"].append(raw_copy)
        return emitted

    def _finalize_acc(self, acc, requested_model, latency_ms):
        um = acc.get("usage") or {}
        in_tok = int(um.get("promptTokenCount") or 0)
        out_tok = int(um.get("candidatesTokenCount") or 0)
        th_tok = int(um.get("thoughtsTokenCount") or 0)
        tot_tok = int(um.get("totalTokenCount") or (in_tok + out_tok + th_tok))
        cached_tok = int(um.get("cachedContentTokenCount") or 0)
        tool_tok = int(um.get("toolUsePromptTokenCount") or 0)
        clean_usage = {
            "promptTokenCount": in_tok,
            "candidatesTokenCount": out_tok,
            "thoughtsTokenCount": th_tok,
            "totalTokenCount": tot_tok,
            "cachedContentTokenCount": cached_tok,
            "toolUsePromptTokenCount": tool_tok,
        }
        return {
            "role": "model",
            "text": acc["text"],
            "thought": acc["thought"],
            "tokens": th_tok + out_tok,
            "thoughtTokens": th_tok,
            "textTokens": out_tok,
            "inputTokens": in_tok,
            "cachedTokens": cached_tok,
            "toolUseTokens": tool_tok,
            "totalTurnTokens": tot_tok,
            "latencyMs": int(latency_ms),
            "modelUsed": acc["modelVersion"] or requested_model,
            "createTime": utc_iso_now(),
            "finishReason": acc["finishReason"] or "",
            "attachments": acc["attachments"],
            "grounding": acc["grounding"],
            "urlContext": acc["urlContext"],
            "rawModelParts": acc["rawModelParts"],
            "usage": clean_usage,
        }

    def _new_acc(self):
        return {
            "text": "",
            "thought": "",
            "attachments": [],
            "rawModelParts": [],
            "finishReason": "",
            "blockReason": "",
            "blockMessage": "",
            "grounding": None,
            "urlContext": None,
            "usage": {},
            "modelVersion": "",
        }

    def generate(
        self,
        api_key,
        model,
        request_body,
        chat_id="",
        media_out_dir=None,
    ):
        key = (api_key or "").strip()
        if not key:
            raise GeminiAPIError("API key is empty. Add your Gemini API key in Settings.", status_code=400)
        model_id = (model or DEFAULT_MODEL).strip()
        url = f"{GEMINI_API_BASE}/models/{urllib.parse.quote(model_id, safe='-_.')}:generateContent"
        raw_body = json.dumps(request_body, ensure_ascii=False).encode("utf-8")
        req = urllib.request.Request(
            url,
            data=raw_body,
            headers={
                "x-goog-api-key": key,
                "Content-Type": "application/json; charset=utf-8",
            },
            method="POST",
        )
        t0 = time.perf_counter()
        try:
            with urllib.request.urlopen(req, timeout=180) as resp:
                data = json.loads(resp.read().decode("utf-8"))
        except urllib.error.HTTPError as exc:
            err = _parse_http_error(exc)
            self.usage.record_error(model_id, err.status_code)
            raise err
        except Exception as exc:
            self.usage.record_error(model_id, 502)
            raise GeminiAPIError(f"Network error: {exc}", status_code=502)

        acc = self._new_acc()
        gen_counter = [0]
        self._consume_chunk(data, acc, media_out_dir, chat_id, gen_counter)
        if acc["blockReason"] and not acc["text"] and not acc["thought"]:
            self.usage.record_error(model_id, 400)
            detail = f" ({acc['blockMessage']})" if acc["blockMessage"] else ""
            raise GeminiAPIError(f"Prompt blocked: {acc['blockReason']}{detail}", status_code=400)

        latency_ms = (time.perf_counter() - t0) * 1000.0
        msg = self._finalize_acc(acc, model_id, latency_ms)
        self.usage.record_success(model_id, msg["usage"])
        return msg

    def generate_stream(
        self,
        api_key,
        model,
        request_body,
        chat_id="",
        media_out_dir=None,
        cancel_event=None,
    ):
        key = (api_key or "").strip()
        if not key:
            raise GeminiAPIError("API key is empty. Add your Gemini API key in Settings.", status_code=400)
        model_id = (model or DEFAULT_MODEL).strip()
        url = f"{GEMINI_API_BASE}/models/{urllib.parse.quote(model_id, safe='-_.')}:streamGenerateContent?alt=sse"
        raw_body = json.dumps(request_body, ensure_ascii=False).encode("utf-8")
        req = urllib.request.Request(
            url,
            data=raw_body,
            headers={
                "x-goog-api-key": key,
                "Content-Type": "application/json; charset=utf-8",
            },
            method="POST",
        )
        t0 = time.perf_counter()
        acc = self._new_acc()
        gen_counter = [0]

        try:
            with urllib.request.urlopen(req, timeout=180) as resp:
                data_lines = []
                for raw_line in resp:
                    if cancel_event is not None and cancel_event.is_set():
                        yield {"event": "cancelled", "partial": self._finalize_acc(acc, model_id, (time.perf_counter() - t0) * 1000.0)}
                        return
                    line = raw_line.decode("utf-8", errors="replace").rstrip("\r\n")
                    if line.startswith("data:"):
                        data_lines.append(line[5:].lstrip())
                        continue
                    if line == "" and data_lines:
                        joined = "\n".join(data_lines).strip()
                        data_lines = []
                        if not joined or joined == "[DONE]":
                            continue
                        try:
                            payload = json.loads(joined)
                        except ValueError:
                            continue
                        for ev in self._consume_chunk(payload, acc, media_out_dir, chat_id, gen_counter):
                            yield ev

                if data_lines:
                    joined = "\n".join(data_lines).strip()
                    if joined and joined != "[DONE]":
                        try:
                            payload = json.loads(joined)
                            for ev in self._consume_chunk(payload, acc, media_out_dir, chat_id, gen_counter):
                                yield ev
                        except ValueError:
                            pass
        except urllib.error.HTTPError as exc:
            err = _parse_http_error(exc)
            self.usage.record_error(model_id, err.status_code)
            raise err
        except Exception as exc:
            self.usage.record_error(model_id, 502)
            raise GeminiAPIError(f"Network error: {exc}", status_code=502)

        if acc["blockReason"] and not acc["text"] and not acc["thought"]:
            self.usage.record_error(model_id, 400)
            detail = f" ({acc['blockMessage']})" if acc["blockMessage"] else ""
            raise GeminiAPIError(f"Prompt blocked: {acc['blockReason']}{detail}", status_code=400)

        latency_ms = (time.perf_counter() - t0) * 1000.0
        msg = self._finalize_acc(acc, model_id, latency_ms)
        self.usage.record_success(model_id, msg["usage"])
        yield {"event": "done", "message": msg}
