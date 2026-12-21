import ctypes
import os
import string
import threading

from app.config import (
    SKIP_TOP_LEVEL_DIRS,
    TARGET_FOLDER_CANDIDATES,
    TARGET_FOLDER_NAME,
    extract_drive_letter,
    generate_chat_id,
    is_attachment_filename,
    load_settings,
    normalize_path,
)
from app.parser import parse_chat_file


def get_mounted_drives():
    drives = []
    if os.name == "nt":
        try:
            bitmask = ctypes.windll.kernel32.GetLogicalDrives()
            for idx, letter in enumerate(string.ascii_uppercase):
                if bitmask & (1 << idx):
                    drives.append(f"{letter}:\\")
            return drives
        except (AttributeError, OSError):
            pass
    for letter in string.ascii_uppercase:
        root = f"{letter}:\\"
        if os.path.exists(root):
            drives.append(root)
    return drives


def read_file_safely(path):
    before = os.stat(path)
    with open(path, "rb") as f:
        data = f.read()
    after = os.stat(path)
    if before.st_size != after.st_size or before.st_mtime_ns != after.st_mtime_ns:
        raise ValueError("File changed while being read during Drive sync. Please try again.")
    return data, after


class FolderScanner:
    def __init__(self, db):
        self.db = db
        self._scan_lock = threading.Lock()
        self._seed_lock = threading.Lock()
        self._seed_index = None
        self._seed_index_dir = ""
        self._seed_dir_mtime = -1.0
        self._meta_lock = threading.Lock()
        self._watch_stop = threading.Event()
        self._watch_thread = None

    def discover_target_folders(self):
        settings = load_settings()
        seed_norm = ""
        seed_dir = (settings.get("seed_folder") or "").strip()
        if seed_dir:
            seed_norm = normalize_path(seed_dir)

        folders = []
        seen = set()

        def try_add(candidate):
            try:
                if os.path.isdir(candidate):
                    norm = normalize_path(candidate)
                    if norm != seed_norm and norm not in seen:
                        seen.add(norm)
                        folders.append(os.path.abspath(candidate))
            except OSError:
                return

        for drive_root in get_mounted_drives():
            for rel in TARGET_FOLDER_CANDIDATES:
                try_add(os.path.join(drive_root, rel))
            try:
                with os.scandir(drive_root) as entries:
                    for entry in entries:
                        try:
                            if not entry.is_dir(follow_symlinks=False):
                                continue
                            if entry.name.lower() in SKIP_TOP_LEVEL_DIRS:
                                continue
                            try_add(os.path.join(entry.path, TARGET_FOLDER_NAME))
                        except OSError:
                            continue
            except OSError:
                continue

        for custom in settings.get("custom_folders", []):
            if not isinstance(custom, str) or not custom.strip():
                continue
            try_add(custom)

        return folders

    def scan_all(self):
        if not self._scan_lock.acquire(blocking=False):
            return {"status": "busy", "folders": [], "added": 0, "updated": 0, "total_seen": 0}
        try:
            self.invalidate_seed_index()
            folders = self.discover_target_folders()
            discovered_items = []
            seen_ids_by_folder = {}
            mounted_folders = []

            for folder in folders:
                folder_norm = normalize_path(folder)
                seen_ids = set()
                folder_ok = False
                drive_letter = extract_drive_letter(folder)
                try:
                    with os.scandir(folder) as entries:
                        folder_ok = True
                        for entry in entries:
                            try:
                                if not entry.is_file(follow_symlinks=False):
                                    continue
                                name = entry.name
                                if name.lower() in ("desktop.ini", "thumbs.db"):
                                    continue
                                st = entry.stat(follow_symlinks=False)
                                full_path = entry.path
                                cid = generate_chat_id(full_path)
                                seen_ids.add(cid)
                                item_type = "attachment" if is_attachment_filename(name) else "chat"
                                discovered_items.append(
                                    {
                                        "id": cid,
                                        "source_path": full_path,
                                        "drive_letter": drive_letter,
                                        "folder_path": folder,
                                        "file_name": name,
                                        "item_type": item_type,
                                        "file_size": st.st_size,
                                        "mtime": st.st_mtime,
                                        "origin_type": "drive",
                                    }
                                )
                            except OSError:
                                continue
                except OSError:
                    folder_ok = False

                if folder_ok:
                    mounted_folders.append(folder)
                    seen_ids_by_folder[folder_norm] = seen_ids

            counts = self.db.bulk_upsert_scanned_items(discovered_items)
            self.db.reconcile_scanned_folders(mounted_folders, seen_ids_by_folder)
            return {
                "status": "ok",
                "folders": mounted_folders,
                "added": counts["added"],
                "updated": counts["updated"],
                "total_seen": len(discovered_items),
            }
        finally:
            self._scan_lock.release()

    def invalidate_seed_index(self):
        with self._seed_lock:
            self._seed_index = None
            self._seed_index_dir = ""
            self._seed_dir_mtime = -1.0

    def _ensure_seed_index(self):
        settings = load_settings()
        seed_dir = (settings.get("seed_folder") or "").strip()
        with self._seed_lock:
            cur_mtime = -1.0
            if seed_dir:
                try:
                    if os.path.isdir(seed_dir):
                        cur_mtime = os.stat(seed_dir).st_mtime
                except OSError:
                    cur_mtime = -1.0
            if (
                self._seed_index is not None
                and self._seed_index_dir == seed_dir
                and abs(cur_mtime - self._seed_dir_mtime) < 0.001
            ):
                return self._seed_index

            index = {}
            if seed_dir and cur_mtime >= 0:
                def walk_seed(path, depth):
                    if depth > 2:
                        return
                    try:
                        with os.scandir(path) as entries:
                            for entry in entries:
                                nm = entry.name
                                if nm.startswith(".") or nm.lower() in ("desktop.ini", "thumbs.db"):
                                    continue
                                try:
                                    if entry.is_dir(follow_symlinks=False):
                                        walk_seed(entry.path, depth + 1)
                                    elif entry.is_file(follow_symlinks=False):
                                        st = entry.stat(follow_symlinks=False)
                                        key = (nm.lower(), int(st.st_size))
                                        index.setdefault(key, []).append((entry.path, float(st.st_mtime)))
                                except OSError:
                                    continue
                    except OSError:
                        return

                walk_seed(seed_dir, 0)

            self._seed_index = index
            self._seed_index_dir = seed_dir
            self._seed_dir_mtime = cur_mtime
            return self._seed_index

    def find_seed_match(self, file_name, file_size, mtime, mtime_tolerance=2.0):
        if not file_name:
            return None
        index = self._ensure_seed_index()
        if not index:
            return None
        key = (file_name.lower(), int(file_size))
        candidates = index.get(key)
        if not candidates:
            return None
        target_mtime = float(mtime or 0)
        for path, cand_mtime in candidates:
            if abs(cand_mtime - target_mtime) <= mtime_tolerance and os.path.isfile(path):
                return path
        return None

    def fill_prompt_metadata(self):
        if not self._meta_lock.acquire(blocking=False):
            return 0
        filled = 0
        try:
            missing = self.db.get_uncached_items_missing_times()
            if not missing:
                return 0
            for item in missing:
                match = self.find_seed_match(item["file_name"], item["file_size"], item["mtime"])
                if not match:
                    continue
                try:
                    _, meta = parse_chat_file(
                        match,
                        item["id"],
                        media_out_dir=None,
                        extract_media=False,
                    )
                    if meta.get("first_msg_time") or meta.get("last_msg_time"):
                        self.db.fill_item_metadata_only(item["id"], meta)
                        filled += 1
                except Exception:
                    continue
            return filled
        finally:
            self._meta_lock.release()

    def fill_prompt_metadata_async(self):
        threading.Thread(target=self.fill_prompt_metadata, daemon=True).start()

    def start_drive_watcher(self, on_change=None, interval_sec=5.0):
        if self._watch_thread and self._watch_thread.is_alive():
            return
        self._watch_stop.clear()

        def watch_loop():
            known = set(get_mounted_drives())
            while not self._watch_stop.wait(interval_sec):
                current = set(get_mounted_drives())
                if current != known:
                    added = current - known
                    known = current
                    if added:
                        try:
                            self.scan_all()
                            self.fill_prompt_metadata_async()
                            if on_change:
                                on_change(sorted(added))
                        except Exception:
                            pass

        self._watch_thread = threading.Thread(target=watch_loop, daemon=True)
        self._watch_thread.start()

    def stop_drive_watcher(self):
        self._watch_stop.set()
