import os
import secrets
import sys

import webview

from app.cache_manager import CacheManager
from app.config import APP_NAME, ensure_dirs
from app.database import Database
from app.gemini_service import GeminiService
from app.scanner import FolderScanner
from app.server import AppContext, LocalServer


def main():
    ensure_dirs()
    db = Database()
    scanner = FolderScanner(db)
    cache_manager = CacheManager(db, scanner)
    gemini_service = GeminiService()
    session_token = secrets.token_urlsafe(24)

    ctx = AppContext(db, scanner, cache_manager, session_token, gemini_service)
    server = LocalServer(ctx)
    port = server.start()

    scanner.start_drive_watcher(interval_sec=5.0)
    scanner.fill_prompt_metadata_async()

    url = f"http://127.0.0.1:{port}/?t={session_token}"
    window = webview.create_window(
        title=APP_NAME,
        url=url,
        width=1440,
        height=900,
        min_size=(920, 620),
        background_color="#191919",
        text_select=True,
    )
    ctx.set_window(window)

    def on_closing():
        scanner.stop_drive_watcher()
        cache_manager.cancel_download()

    window.events.closing += on_closing

    try:
        if os.name == "nt":
            webview.start(gui="edgechromium", debug=False)
        else:
            webview.start(debug=False)
    except Exception:
        webview.start(debug=False)
    finally:
        scanner.stop_drive_watcher()
        server.stop()


if __name__ == "__main__":
    sys.exit(main() or 0)
