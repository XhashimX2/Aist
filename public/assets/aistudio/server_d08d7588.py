import http.cookies
import json
import mimetypes
import os
import re
import subprocess
import threading
import urllib.parse
import uuid
import webbrowser
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

from app.config import (
    TAG_COLORS,
    WEB_DIR,
    get_available_fonts,
    load_settings,
    save_settings,
)
from app.gemini_service import (
    DEFAULT_MODEL,
    GeminiAPIError,
    build_hidden_context_line,
    utc_iso_now,
)
from app.parser import export_chat_to_markdown

try:
    from app.markdown_engine import render_markdown_batch
except Exception:
    render_markdown_batch = None

MIME_OVERRIDES = {
    ".js": "application/javascript; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".html": "text/html; charset=utf-8",
    ".json": "application/json; charset=utf-8",
    ".svg": "image/svg+xml",
    ".webp": "image/webp",
}

SAFE_FILENAME_RE = re.compile(r'[<>:"/\\|?*\x00-\x1f]+')


def _guess_mime(path):
    _, ext = os.path.splitext(path.lower())
    if ext in MIME_OVERRIDES:
        return MIME_OVERRIDES[ext]
    mime, _ = mimetypes.guess_type(path)
    return mime or "application/octet-stream"


def _sanitize_filename(name):
    cleaned = SAFE_FILENAME_RE.sub("_", (name or "chat").strip()).strip(". ")
    return cleaned[:120] if cleaned else "chat"


def _safe_int(val, default=0):
    try:
        return int(val)
    except (ValueError, TypeError):
        return default


class AppContext:
    def __init__(self, db, scanner, cache_manager, session_token, gemini_service):
        self.db = db
        self.scanner = scanner
        self.cache = cache_manager
        self.session_token = session_token
        self.gemini = gemini_service
        self.window = None
        self.window_lock = threading.Lock()
        self.streams_lock = threading.Lock()
        self.active_streams = {}

    def set_window(self, window):
        with self.window_lock:
            self.window = window

    def get_window(self):
        with self.window_lock:
            return self.window


def make_handler(ctx):
    class ReaderRequestHandler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, format, *args):
            return

        def _has_valid_auth(self, parsed_url):
            qs = urllib.parse.parse_qs(parsed_url.query)
            if qs.get("t", [""])[0] == ctx.session_token:
                return True
            hdr = self.headers.get("X-Session-Token", "")
            if hdr == ctx.session_token:
                return True
            raw_cookie = self.headers.get("Cookie", "")
            if raw_cookie:
                cookie = http.cookies.SimpleCookie()
                try:
                    cookie.load(raw_cookie)
                    if "aisr_token" in cookie and cookie["aisr_token"].value == ctx.session_token:
                        return True
                except http.cookies.CookieError:
                    pass
            return False

        def _send_bytes(self, status, body, content_type="application/octet-stream", extra_headers=None):
            self.send_response(status)
            self.send_header("Content-Type", content_type)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            if extra_headers:
                for k, v in extra_headers.items():
                    self.send_header(k, v)
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(body)

        def _send_json(self, status, payload):
            raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self._send_bytes(status, raw, "application/json; charset=utf-8")

        def _send_file(self, path, cache_control="no-cache"):
            if not path or not os.path.isfile(path):
                self._send_json(404, {"error": "File not found"})
                return
            mime = _guess_mime(path)
            size = os.path.getsize(path)
            range_hdr = self.headers.get("Range")
            if range_hdr and range_hdr.startswith("bytes="):
                try:
                    part = range_hdr.split("=", 1)[1].split(",", 1)[0].strip()
                    start_s, end_s = part.split("-", 1)
                    start = int(start_s) if start_s else 0
                    end = int(end_s) if end_s else size - 1
                    end = min(end, size - 1)
                    if start <= end and start < size:
                        length = end - start + 1
                        self.send_response(206)
                        self.send_header("Content-Type", mime)
                        self.send_header("Accept-Ranges", "bytes")
                        self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
                        self.send_header("Content-Length", str(length))
                        self.send_header("Cache-Control", cache_control)
                        self.end_headers()
                        if self.command != "HEAD":
                            with open(path, "rb") as f:
                                f.seek(start)
                                remaining = length
                                while remaining > 0:
                                    chunk = f.read(min(65536, remaining))
                                    if not chunk:
                                        break
                                    self.wfile.write(chunk)
                                    remaining -= len(chunk)
                        return
                except (ValueError, OSError):
                    pass

            self.send_response(200)
            self.send_header("Content-Type", mime)
            self.send_header("Accept-Ranges", "bytes")
            self.send_header("Content-Length", str(size))
            self.send_header("Cache-Control", cache_control)
            self.end_headers()
            if self.command != "HEAD":
                with open(path, "rb") as f:
                    while True:
                        chunk = f.read(65536)
                        if not chunk:
                            break
                        self.wfile.write(chunk)

        def _read_json_body(self):
            length = _safe_int(self.headers.get("Content-Length", "0"), 0)
            if length <= 0:
                return {}
            if length > 64 * 1024 * 1024:
                raise ValueError("Payload too large")
            raw = self.rfile.read(length)
            return json.loads(raw.decode("utf-8"))

        def do_HEAD(self):
            self.do_GET()

        def do_GET(self):
            parsed = urllib.parse.urlparse(self.path)
            path = urllib.parse.unquote(parsed.path)
            qs = urllib.parse.parse_qs(parsed.query)

            if path == "/" or path == "/index.html":
                if not self._has_valid_auth(parsed):
                    self._send_json(403, {"error": "Unauthorized"})
                    return
                index_path = os.path.join(WEB_DIR, "index.html")
                with open(index_path, "rb") as f:
                    body = f.read()
                cookie_val = f"aisr_token={ctx.session_token}; Path=/; HttpOnly; SameSite=Strict"
                self._send_bytes(
                    200,
                    body,
                    "text/html; charset=utf-8",
                    extra_headers={"Set-Cookie": cookie_val},
                )
                return

            if path.startswith("/static/"):
                rel = os.path.basename(path[len("/static/"):])
                target = os.path.join(WEB_DIR, rel)
                self._send_file(target, cache_control="no-cache")
                return

            if not self._has_valid_auth(parsed):
                self._send_json(403, {"error": "Unauthorized"})
                return

            try:
                if path == "/api/bootstrap":
                    self._send_json(
                        200,
                        {
                            "settings": load_settings(),
                            "fonts": get_available_fonts(),
                            "tag_colors": TAG_COLORS,
                            "stats": ctx.db.get_stats(),
                            "drives": ctx.db.get_drives_summary(),
                            "playlists": ctx.db.list_playlists(),
                            "scan_folders": ctx.scanner.discover_target_folders(),
                            "download_status": ctx.cache.get_download_status(),
                            "gemini_catalog": ctx.gemini.get_catalog(),
                            "gemini_usage": ctx.gemini.usage.get_snapshot(),
                        },
                    )
                    return

                if path == "/api/gemini/catalog":
                    self._send_json(200, ctx.gemini.get_catalog())
                    return

                if path == "/api/gemini/usage":
                    self._send_json(200, ctx.gemini.usage.get_snapshot())
                    return

                if path == "/api/settings":
                    self._send_json(
                        200,
                        {
                            "settings": load_settings(),
                            "fonts": get_available_fonts(),
                            "tag_colors": TAG_COLORS,
                            "scan_folders": ctx.scanner.discover_target_folders(),
                        },
                    )
                    return

                if path == "/api/stats":
                    self._send_json(200, ctx.db.get_stats())
                    return

                if path == "/api/drives":
                    self._send_json(200, {"drives": ctx.db.get_drives_summary()})
                    return

                if path == "/api/playlists":
                    self._send_json(200, {"playlists": ctx.db.list_playlists()})
                    return

                if path == "/api/download/status":
                    self._send_json(200, ctx.cache.get_download_status())
                    return

                if path == "/api/tags":
                    tag_filter = qs.get("tag", [""])[0].strip().lower() or None
                    self._send_json(200, ctx.db.get_all_tagged_messages(tag_filter))
                    return

                if path == "/api/items":
                    drive = qs.get("drive", ["ALL"])[0]
                    include_att = qs.get("include_attachments", ["0"])[0] == "1"
                    only_att = qs.get("only_attachments", ["0"])[0] == "1"
                    cached_filter = qs.get("cached_filter", ["all"])[0]
                    playlist_id = qs.get("playlist_id", [""])[0] or None
                    q = qs.get("q", [""])[0]
                    in_name = qs.get("search_in_name", ["1"])[0] == "1"
                    in_content = qs.get("search_in_content", ["0"])[0] == "1"
                    sort_by = qs.get("sort_by", ["last_desc"])[0]
                    limit = max(1, min(10000, _safe_int(qs.get("limit", ["1500"])[0], 1500)))
                    offset = max(0, _safe_int(qs.get("offset", ["0"])[0], 0))
                    res = ctx.db.list_items(
                        drive=drive,
                        include_attachments=include_att,
                        only_attachments=only_att,
                        cached_filter=cached_filter,
                        playlist_id=playlist_id,
                        search_query=q,
                        search_in_name=in_name,
                        search_in_content=in_content,
                        sort_by=sort_by,
                        limit=limit,
                        offset=offset,
                    )
                    self._send_json(200, res)
                    return

                m = re.match(r"^/api/items/([^/]+)/branches$", path)
                if m:
                    cid = m.group(1)
                    self._send_json(200, {"branches": ctx.db.get_branches(cid)})
                    return

                m = re.match(r"^/api/items/([^/]+)$", path)
                if m:
                    cid = m.group(1)
                    item = ctx.db.get_item(cid)
                    if not item:
                        self._send_json(404, {"error": "Item not found"})
                        return
                    item["playlists"] = ctx.db.get_item_playlists(cid)
                    item["branches_count"] = len(ctx.db.get_branches(cid))
                    item["tags_info"] = ctx.db.get_chat_tags(cid)
                    self._send_json(200, item)
                    return

                m = re.match(r"^/api/chats/([^/]+)/media$", path)
                if m:
                    cid = m.group(1)
                    self._send_json(200, ctx.cache.get_chat_media_gallery(cid))
                    return

                m = re.match(r"^/api/chats/([^/]+)/export_md$", path)
                if m:
                    cid = m.group(1)
                    include_thoughts = qs.get("include_thoughts", ["1"])[0] == "1"
                    item, chat_data = ctx.cache.get_chat_data(cid, extract_media=False)
                    title = item.get("effective_name") or item["file_name"]
                    md = export_chat_to_markdown(chat_data, display_title=title, include_thoughts=include_thoughts)
                    self._send_json(
                        200,
                        {"filename": _sanitize_filename(title) + ".md", "markdown": md},
                    )
                    return

                m = re.match(r"^/api/chats/([^/]+)$", path)
                if m:
                    cid = m.group(1)
                    ext_param = qs.get("extract_media", [""])[0]
                    extract_media = None if ext_param == "" else (ext_param == "1")
                    force = qs.get("force", ["0"])[0] == "1"
                    item, chat_data = ctx.cache.get_chat_data(cid, extract_media=extract_media, force_refresh=force)
                    self._send_json(
                        200,
                        {
                            "item": item,
                            "chat": chat_data,
                            "pins": ctx.db.get_pins(cid),
                            "tags": ctx.db.get_chat_tags(cid),
                            "playlists": ctx.db.get_item_playlists(cid),
                        },
                    )
                    return

                m = re.match(r"^/api/media/([^/]+)/([^/]+)$", path)
                if m:
                    cid, fname = m.group(1), m.group(2)
                    fpath = ctx.cache.get_media_file_path(cid, fname)
                    self._send_file(fpath, cache_control="private, max-age=86400")
                    return

                m = re.match(r"^/api/attachment/([^/]+)/raw$", path)
                if m:
                    aid = m.group(1)
                    _, fpath = ctx.cache.get_attachment_file_path(aid, auto_cache=True)
                    self._send_file(fpath, cache_control="private, max-age=3600")
                    return

                m = re.match(r"^/api/attachment/([^/]+)/text$", path)
                if m:
                    aid = m.group(1)
                    self._send_json(200, ctx.cache.read_attachment_text(aid))
                    return

                self._send_json(404, {"error": "Not found"})
            except GeminiAPIError as exc:
                self._send_json(exc.status_code, {"error": str(exc), "api_status": exc.api_status})
            except FileNotFoundError as exc:
                self._send_json(404, {"error": str(exc)})
            except ValueError as exc:
                self._send_json(400, {"error": str(exc)})
            except Exception as exc:
                self._send_json(500, {"error": str(exc)})

        def do_POST(self):
            parsed = urllib.parse.urlparse(self.path)
            path = urllib.parse.unquote(parsed.path)
            if not self._has_valid_auth(parsed):
                self._send_json(403, {"error": "Unauthorized"})
                return

            try:
                body = self._read_json_body()

                if path == "/api/render_markdown":
                    texts = body.get("texts")
                    if not isinstance(texts, list):
                        raise ValueError("texts must be a list")
                    if render_markdown_batch is None:
                        self._send_json(200, {"html": None, "engine": "fallback"})
                        return
                    self._send_json(200, {"html": render_markdown_batch(texts), "engine": "markdown-it"})
                    return

                if path == "/api/scan":
                    res = ctx.scanner.scan_all()
                    ctx.scanner.fill_prompt_metadata_async()
                    self._send_json(
                        200,
                        {
                            "scan": res,
                            "stats": ctx.db.get_stats(),
                            "drives": ctx.db.get_drives_summary(),
                            "scan_folders": ctx.scanner.discover_target_folders(),
                        },
                    )
                    return

                if path == "/api/settings":
                    updated = save_settings(body if isinstance(body, dict) else {})
                    ctx.scanner.invalidate_seed_index()
                    ctx.scanner.fill_prompt_metadata_async()
                    self._send_json(
                        200,
                        {
                            "settings": updated,
                            "stats": ctx.db.get_stats(),
                            "scan_folders": ctx.scanner.discover_target_folders(),
                        },
                    )
                    return

                if path == "/api/playlists":
                    pl = ctx.db.create_playlist(body.get("name", ""), body.get("color", "#6366f1"))
                    self._send_json(200, {"playlist": pl, "playlists": ctx.db.list_playlists()})
                    return

                m = re.match(r"^/api/playlists/(\d+)/rename$", path)
                if m:
                    pid = int(m.group(1))
                    pls = ctx.db.rename_playlist(pid, body.get("name", ""), body.get("color"))
                    self._send_json(200, {"playlists": pls})
                    return

                m = re.match(r"^/api/playlists/(\d+)/delete$", path)
                if m:
                    pid = int(m.group(1))
                    ctx.db.delete_playlist(pid)
                    self._send_json(200, {"playlists": ctx.db.list_playlists()})
                    return

                m = re.match(r"^/api/playlists/(\d+)/add$", path)
                if m:
                    pid = int(m.group(1))
                    ctx.db.add_to_playlist(pid, body.get("chat_id", ""))
                    self._send_json(200, {"ok": True, "playlists": ctx.db.list_playlists()})
                    return

                m = re.match(r"^/api/playlists/(\d+)/remove$", path)
                if m:
                    pid = int(m.group(1))
                    ctx.db.remove_from_playlist(pid, body.get("chat_id", ""))
                    self._send_json(200, {"ok": True, "playlists": ctx.db.list_playlists()})
                    return

                if path == "/api/download/start":
                    res = ctx.cache.start_batch_download(
                        mode=body.get("mode", "all"),
                        limit_n=body.get("limit_n", 20),
                        chat_ids=body.get("chat_ids"),
                        drive=body.get("drive", "ALL"),
                        sort_by=body.get("sort_by", "last_desc"),
                        include_attachments=bool(body.get("include_attachments", False)),
                        force=bool(body.get("force", False)),
                    )
                    self._send_json(200, res)
                    return

                if path == "/api/download/pause":
                    self._send_json(200, ctx.cache.pause_download())
                    return

                if path == "/api/download/resume":
                    self._send_json(200, ctx.cache.resume_download())
                    return

                if path == "/api/download/cancel":
                    self._send_json(200, ctx.cache.cancel_download())
                    return

                if path == "/api/gemini/models":
                    key = str(body.get("api_key") or load_settings().get("gemini_api_key") or "").strip()
                    models = ctx.gemini.list_remote_models(key)
                    self._send_json(200, {"ok": True, "models": models})
                    return

                if path == "/api/gemini/usage/reset":
                    snap = ctx.gemini.usage.reset_today()
                    self._send_json(200, snap)
                    return

                if path == "/api/chat_mode/cancel":
                    sid = str(body.get("stream_id") or "")
                    cancelled = False
                    with ctx.streams_lock:
                        ev = ctx.active_streams.get(sid)
                        if ev is not None:
                            ev.set()
                            cancelled = True
                    self._send_json(200, {"ok": cancelled})
                    return

                if path == "/api/chat_mode/send":
                    self._handle_chat_mode_send(body)
                    return

                m = re.match(r"^/api/chats/([^/]+)/extract_media$", path)
                if m:
                    cid = m.group(1)
                    item, chat_data = ctx.cache.extract_chat_media_now(cid)
                    self._send_json(
                        200,
                        {
                            "item": item,
                            "chat": chat_data,
                            "pins": ctx.db.get_pins(cid),
                            "tags": ctx.db.get_chat_tags(cid),
                            "playlists": ctx.db.get_item_playlists(cid),
                        },
                    )
                    return

                m = re.match(r"^/api/chats/([^/]+)/cache$", path)
                if m:
                    cid = m.group(1)
                    res = ctx.cache.cache_chat(
                        cid,
                        extract_media=body.get("extract_media"),
                        force=bool(body.get("force", False)),
                    )
                    self._send_json(200, res)
                    return

                m = re.match(r"^/api/chats/([^/]+)/evict_cache$", path)
                if m:
                    cid = m.group(1)
                    ok = ctx.cache.evict_chat_cache(cid)
                    self._send_json(200, {"ok": ok, "stats": ctx.db.get_stats()})
                    return

                m = re.match(r"^/api/chats/([^/]+)/rename_display$", path)
                if m:
                    cid = m.group(1)
                    item = ctx.db.set_display_name(cid, body.get("display_name", ""))
                    self._send_json(200, {"item": item})
                    return

                m = re.match(r"^/api/chats/([^/]+)/set_url$", path)
                if m:
                    cid = m.group(1)
                    url = str(body.get("url") or "").strip()
                    if url and not url.startswith(("http://", "https://")):
                        raise ValueError("URL must start with http:// or https://")
                    item = ctx.db.set_ai_studio_url(cid, url)
                    self._send_json(200, {"item": item})
                    return

                m = re.match(r"^/api/chats/([^/]+)/pin$", path)
                if m:
                    cid = m.group(1)
                    pinned = ctx.db.toggle_pin(
                        cid,
                        body.get("msg_index", 0),
                        body.get("preview", ""),
                        body.get("role", ""),
                    )
                    self._send_json(200, {"pinned": pinned, "pins": ctx.db.get_pins(cid)})
                    return

                m = re.match(r"^/api/chats/([^/]+)/tag$", path)
                if m:
                    cid = m.group(1)
                    res = ctx.db.toggle_tag(
                        cid,
                        body.get("msg_index", 0),
                        body.get("tag", ""),
                        body.get("preview", ""),
                        body.get("role", ""),
                        body.get("msg_time", ""),
                    )
                    self._send_json(200, res)
                    return

                m = re.match(r"^/api/chats/([^/]+)/branch$", path)
                if m:
                    cid = m.group(1)
                    new_item, new_data = ctx.cache.create_local_branch(cid, body.get("up_to_index", 0))
                    self._send_json(
                        200,
                        {
                            "item": new_item,
                            "chat": new_data,
                            "pins": ctx.db.get_pins(new_item["id"]),
                            "tags": ctx.db.get_chat_tags(new_item["id"]),
                            "playlists": ctx.db.get_item_playlists(new_item["id"]),
                            "stats": ctx.db.get_stats(),
                        },
                    )
                    return

                m = re.match(r"^/api/chats/([^/]+)/delete_messages$", path)
                if m:
                    cid = m.group(1)
                    indices = body.get("indices", [])
                    item, data, created_new = ctx.cache.delete_messages_with_local_copy(cid, indices)
                    self._send_json(
                        200,
                        {
                            "created_new": created_new,
                            "item": item,
                            "chat": data,
                            "pins": ctx.db.get_pins(item["id"]),
                            "tags": ctx.db.get_chat_tags(item["id"]),
                            "playlists": ctx.db.get_item_playlists(item["id"]),
                            "stats": ctx.db.get_stats(),
                        },
                    )
                    return

                m = re.match(r"^/api/chats/([^/]+)/delete_local$", path)
                if m:
                    cid = m.group(1)
                    ctx.cache.delete_local_chat(cid)
                    self._send_json(200, {"ok": True, "stats": ctx.db.get_stats()})
                    return

                m = re.match(r"^/api/chats/([^/]+)/save_md$", path)
                if m:
                    cid = m.group(1)
                    include_thoughts = bool(body.get("include_thoughts", True))
                    item, chat_data = ctx.cache.get_chat_data(cid, extract_media=False)
                    title = item.get("effective_name") or item["file_name"]
                    md = export_chat_to_markdown(chat_data, display_title=title, include_thoughts=include_thoughts)
                    suggested = _sanitize_filename(title) + ".md"
                    saved_path = self._save_via_dialog(suggested, md)
                    self._send_json(200, {"saved": bool(saved_path), "path": saved_path or ""})
                    return

                if path == "/api/os/reveal":
                    target_path = body.get("path", "")
                    if not target_path and body.get("chat_id"):
                        item = ctx.db.get_item(body["chat_id"])
                        if item:
                            target_path = item.get("source_path") or item.get("cache_path") or ""
                    ok = self._reveal_path(target_path)
                    self._send_json(200, {"ok": ok, "path": target_path})
                    return

                if path == "/api/os/open_url":
                    url = str(body.get("url") or "").strip()
                    if not url.startswith(("http://", "https://")):
                        raise ValueError("Only http/https URLs are allowed")
                    webbrowser.open(url)
                    self._send_json(200, {"ok": True})
                    return

                if path == "/api/os/toggle_fullscreen":
                    win = ctx.get_window()
                    if win is not None:
                        win.toggle_fullscreen()
                        self._send_json(200, {"ok": True})
                        return
                    self._send_json(200, {"ok": False})
                    return

                if path == "/api/os/pick_folder":
                    folder = self._pick_folder()
                    self._send_json(200, {"folder": folder or ""})
                    return

                self._send_json(404, {"error": "Not found"})
            except GeminiAPIError as exc:
                self._send_json(exc.status_code, {"error": str(exc), "api_status": exc.api_status})
            except FileNotFoundError as exc:
                self._send_json(404, {"error": str(exc)})
            except ValueError as exc:
                self._send_json(400, {"error": str(exc)})
            except Exception as exc:
                self._send_json(500, {"error": str(exc)})

        def _send_sse_event(self, payload):
            raw = f"data: {json.dumps(payload, ensure_ascii=False)}\n\n".encode("utf-8")
            self.wfile.write(raw)
            self.wfile.flush()

        def _handle_chat_mode_send(self, body):
            settings = load_settings()
            api_key = str(settings.get("gemini_api_key") or "").strip()
            if not api_key:
                raise GeminiAPIError("Gemini API key is not set. Open Settings -> API & Usage.", status_code=400)

            source_chat_id = str(body.get("source_chat_id") or "").strip()
            prompt_text = str(body.get("prompt") or "")
            raw_attachments = body.get("attachments") if isinstance(body.get("attachments"), list) else []
            if not prompt_text.strip() and not raw_attachments:
                raise ValueError("Message cannot be empty.")

            model = str(body.get("model") or settings.get("chat_default_model") or DEFAULT_MODEL).strip()
            stream_enabled = bool(body.get("stream", settings.get("chat_stream_enabled", True)))
            stream_id = str(body.get("stream_id") or uuid.uuid4().hex)
            system_instruction = str(body.get("system_instruction") or "")
            thinking_mode = str(body.get("thinking_mode") or "default").strip().lower()
            thinking_budget = body.get("thinking_budget")
            temperature = body.get("temperature")
            max_output_tokens = body.get("max_output_tokens")
            tools_cfg = body.get("tools") if isinstance(body.get("tools"), dict) else {}
            hidden_ctx_enabled = bool(body.get("hidden_context", False))

            run_settings_update = {
                "model": model,
                "thinkingLevel": thinking_mode,
                "thinkingBudget": thinking_budget,
                "temperature": temperature if temperature not in ("", None) else None,
                "maxOutputTokens": int(max_output_tokens) if max_output_tokens not in ("", None, 0, "0") else None,
                "enableCodeExecution": bool(tools_cfg.get("code_execution")),
                "enableSearchAsATool": bool(tools_cfg.get("google_search")),
                "enableBrowseAsATool": bool(tools_cfg.get("url_context")),
            }

            created_new = False
            if not source_chat_id:
                title = ctx.cache._derive_local_title(prompt_text)
                chat_item, chat_data = ctx.cache.create_empty_local_chat(
                    title=title,
                    run_settings=run_settings_update,
                    system_instruction=system_instruction,
                )
                created_new = True
            else:
                chat_item, chat_data, created_new = ctx.cache.clone_chat_to_local_copy(
                    source_chat_id,
                    run_settings_override=run_settings_update,
                    system_instruction_override=system_instruction,
                )

            chat_id = chat_item["id"]
            history_messages = list(chat_data.get("messages") or [])
            media_dir = ctx.cache._media_dir(chat_id)

            saved_atts, disk_items = ctx.cache.save_local_chat_attachments(chat_id, raw_attachments)
            new_user_parts = []
            for att_entry, full_path, upload_mime, orig_name in disk_items:
                part, uploaded = ctx.gemini.prepare_attachment_part(api_key, full_path, upload_mime, orig_name)
                if uploaded:
                    att_entry["fileUri"] = uploaded["fileUri"]
                    att_entry["fileApiName"] = uploaded["name"]
                new_user_parts.append(part)

            hidden_line = ""
            if hidden_ctx_enabled:
                hidden_line = build_hidden_context_line(
                    model=model,
                    thinking_mode=thinking_mode,
                    thinking_budget=thinking_budget,
                    tools_cfg=tools_cfg,
                    stream_enabled=stream_enabled,
                )

            contents = ctx.gemini.build_contents(
                history_messages=history_messages,
                new_user_text=prompt_text,
                new_user_parts=new_user_parts,
                hidden_context_line=hidden_line,
                media_dir=media_dir,
            )
            request_body = ctx.gemini.build_request_body(
                contents=contents,
                system_instruction=system_instruction,
                thinking_mode=thinking_mode,
                thinking_budget=thinking_budget,
                temperature=temperature,
                max_output_tokens=max_output_tokens,
                tools_cfg=tools_cfg,
            )

            user_msg_dict = {
                "role": "user",
                "text": prompt_text,
                "thought": "",
                "tokens": 0,
                "thoughtTokens": 0,
                "textTokens": 0,
                "createTime": utc_iso_now(),
                "finishReason": "",
                "attachments": saved_atts,
                "hiddenContextApplied": bool(hidden_line),
                "hiddenContextText": hidden_line,
            }

            chat_item, chat_data, appended_user = ctx.cache.append_messages_to_local_chat(
                chat_id=chat_id,
                new_messages=[user_msg_dict],
                run_settings_update=run_settings_update,
                system_instruction=system_instruction,
            )
            saved_user_msg = appended_user[0]

            if not stream_enabled:
                model_msg_dict = ctx.gemini.generate(
                    api_key=api_key,
                    model=model,
                    request_body=request_body,
                    chat_id=chat_id,
                    media_out_dir=media_dir,
                )
                chat_item, chat_data, appended_model = ctx.cache.append_messages_to_local_chat(
                    chat_id=chat_id,
                    new_messages=[model_msg_dict],
                )
                self._send_json(
                    200,
                    {
                        "ok": True,
                        "created_new": created_new,
                        "item": chat_item,
                        "chat": chat_data,
                        "pins": ctx.db.get_pins(chat_id),
                        "tags": ctx.db.get_chat_tags(chat_id),
                        "playlists": ctx.db.get_item_playlists(chat_id),
                        "user_message": saved_user_msg,
                        "model_message": appended_model[0],
                        "usage_snapshot": ctx.gemini.usage.get_snapshot(),
                    },
                )
                return

            cancel_event = threading.Event()
            with ctx.streams_lock:
                ctx.active_streams[stream_id] = cancel_event

            self.close_connection = True
            self.send_response(200)
            self.send_header("Content-Type", "text/event-stream; charset=utf-8")
            self.send_header("Cache-Control", "no-store")
            self.send_header("Connection", "close")
            self.end_headers()

            try:
                self._send_sse_event(
                    {
                        "event": "init",
                        "stream_id": stream_id,
                        "created_new": created_new,
                        "item": chat_item,
                        "chat": chat_data,
                        "pins": ctx.db.get_pins(chat_id),
                        "tags": ctx.db.get_chat_tags(chat_id),
                        "playlists": ctx.db.get_item_playlists(chat_id),
                        "user_message": saved_user_msg,
                        "hidden_context": hidden_line,
                    }
                )
                for ev in ctx.gemini.generate_stream(
                    api_key=api_key,
                    model=model,
                    request_body=request_body,
                    chat_id=chat_id,
                    media_out_dir=media_dir,
                    cancel_event=cancel_event,
                ):
                    etype = ev.get("event")
                    if etype in ("thought", "text", "tool"):
                        self._send_sse_event(ev)
                    elif etype == "cancelled":
                        partial = ev.get("partial") or {}
                        saved_partial = None
                        if partial.get("text") or partial.get("thought") or partial.get("attachments"):
                            partial["finishReason"] = "CANCELLED"
                            chat_item, chat_data, appended_model = ctx.cache.append_messages_to_local_chat(
                                chat_id=chat_id,
                                new_messages=[partial],
                            )
                            saved_partial = appended_model[0]
                        self._send_sse_event(
                            {
                                "event": "cancelled",
                                "item": chat_item,
                                "chat": chat_data,
                                "model_message": saved_partial,
                                "usage_snapshot": ctx.gemini.usage.get_snapshot(),
                            }
                        )
                    elif etype == "done":
                        model_msg_dict = ev["message"]
                        chat_item, chat_data, appended_model = ctx.cache.append_messages_to_local_chat(
                            chat_id=chat_id,
                            new_messages=[model_msg_dict],
                        )
                        self._send_sse_event(
                            {
                                "event": "done",
                                "item": chat_item,
                                "chat": chat_data,
                                "pins": ctx.db.get_pins(chat_id),
                                "tags": ctx.db.get_chat_tags(chat_id),
                                "playlists": ctx.db.get_item_playlists(chat_id),
                                "model_message": appended_model[0],
                                "usage_snapshot": ctx.gemini.usage.get_snapshot(),
                            }
                        )
            except GeminiAPIError as exc:
                try:
                    self._send_sse_event(
                        {
                            "event": "error",
                            "code": exc.status_code,
                            "status": exc.api_status,
                            "message": str(exc),
                            "usage_snapshot": ctx.gemini.usage.get_snapshot(),
                        }
                    )
                except OSError:
                    pass
            except (BrokenPipeError, ConnectionResetError, OSError):
                cancel_event.set()
            except Exception as exc:
                try:
                    self._send_sse_event(
                        {
                            "event": "error",
                            "code": 500,
                            "status": "INTERNAL",
                            "message": str(exc),
                            "usage_snapshot": ctx.gemini.usage.get_snapshot(),
                        }
                    )
                except OSError:
                    pass
            finally:
                with ctx.streams_lock:
                    ctx.active_streams.pop(stream_id, None)

        def _reveal_path(self, path):
            if not path:
                return False
            abs_path = os.path.abspath(path)
            if os.name == "nt":
                if os.path.isfile(abs_path):
                    subprocess.Popen(["explorer", "/select,", abs_path])
                    return True
                parent = abs_path if os.path.isdir(abs_path) else os.path.dirname(abs_path)
                if os.path.isdir(parent):
                    subprocess.Popen(["explorer", parent])
                    return True
                return False
            target = os.path.dirname(abs_path) if os.path.isfile(abs_path) else abs_path
            if os.path.isdir(target):
                webbrowser.open(f"file://{target}")
                return True
            return False

        def _pick_folder(self):
            win = ctx.get_window()
            if win is None:
                return ""
            import webview

            dialog_type = getattr(getattr(webview, "FileDialog", None), "FOLDER", None)
            if dialog_type is None:
                dialog_type = getattr(webview, "FOLDER_DIALOG", 20)
            res = win.create_file_dialog(dialog_type)
            if res and len(res) > 0:
                return str(res[0])
            return ""

        def _save_via_dialog(self, suggested_name, content):
            win = ctx.get_window()
            target_path = ""
            if win is not None:
                import webview

                dialog_type = getattr(getattr(webview, "FileDialog", None), "SAVE", None)
                if dialog_type is None:
                    dialog_type = getattr(webview, "SAVE_DIALOG", 30)
                res = win.create_file_dialog(
                    dialog_type,
                    save_filename=suggested_name,
                    file_types=("Markdown (*.md)", "All files (*.*)"),
                )
                if isinstance(res, str) and res:
                    target_path = res
                elif isinstance(res, (list, tuple)) and len(res) > 0 and res[0]:
                    target_path = str(res[0])
            if not target_path:
                return ""
            if not target_path.lower().endswith(".md"):
                target_path += ".md"
            with open(target_path, "w", encoding="utf-8") as f:
                f.write(content)
            return target_path

    return ReaderRequestHandler


class LocalServer:
    def __init__(self, ctx):
        self.ctx = ctx
        handler = make_handler(ctx)
        self.httpd = ThreadingHTTPServer(("127.0.0.1", 0), handler)
        self.port = self.httpd.server_address[1]
        self._thread = threading.Thread(target=self.httpd.serve_forever, daemon=True)

    def start(self):
        self._thread.start()
        return self.port

    def stop(self):
        try:
            self.httpd.shutdown()
            self.httpd.server_close()
        except OSError:
            pass
