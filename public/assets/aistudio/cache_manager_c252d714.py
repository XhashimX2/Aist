import base64
import json
import os
import re
import shutil
import threading
import time
import uuid

from app.config import (
    CACHE_DIR,
    LOCAL_CHATS_DIR,
    MEDIA_CACHE_DIR,
    ensure_dirs,
    load_settings,
    mime_to_extension,
)
from app.gemini_service import _classify_attachment_type, guess_upload_mime, utc_iso_now
from app.parser import build_search_text, parse_chat_file


class CacheManager:
    def __init__(self, db, scanner):
        ensure_dirs()
        self.db = db
        self.scanner = scanner
        self._chat_locks_guard = threading.Lock()
        self._chat_locks = {}

        self._dl_lock = threading.RLock()
        self._dl_thread = None
        self._dl_pause_event = threading.Event()
        self._dl_pause_event.set()
        self._dl_cancel_event = threading.Event()
        self._dl_status = self._empty_dl_status()

    def _empty_dl_status(self):
        return {
            "state": "idle",
            "total": 0,
            "completed": 0,
            "failed": 0,
            "skipped": 0,
            "seed_hits": 0,
            "current_name": "",
            "current_id": "",
            "include_attachments": False,
            "started_at": 0,
            "finished_at": 0,
            "errors": [],
        }

    def _get_chat_lock(self, chat_id):
        with self._chat_locks_guard:
            lock = self._chat_locks.get(chat_id)
            if lock is None:
                lock = threading.Lock()
                self._chat_locks[chat_id] = lock
            return lock

    def _cache_json_path(self, chat_id):
        return os.path.join(CACHE_DIR, f"{chat_id}.json")

    def _media_dir(self, chat_id):
        return os.path.join(MEDIA_CACHE_DIR, chat_id)

    def _write_json_atomic(self, target_path, data):
        os.makedirs(os.path.dirname(target_path), exist_ok=True)
        tmp_path = target_path + ".tmp"
        with open(tmp_path, "w", encoding="utf-8") as f:
            json.dump(data, f, ensure_ascii=False)
        os.replace(tmp_path, target_path)

    def _read_json(self, path):
        with open(path, "r", encoding="utf-8") as f:
            return json.load(f)

    def _is_item_outdated(self, item):
        if item.get("item_type") == "local_chat":
            return False
        if not item.get("is_cached"):
            return True
        if not item.get("drive_available"):
            return False
        if int(item.get("file_size", 0)) != int(item.get("cached_size", 0)):
            return True
        if abs(float(item.get("mtime", 0)) - float(item.get("cached_mtime", 0))) > 1.0:
            return True
        return False

    def _parse_with_sync_guard(self, read_path, chat_id, media_dir, extract_media):
        before = os.stat(read_path)
        chat_data, meta = parse_chat_file(
            read_path,
            chat_id,
            media_out_dir=media_dir if extract_media else None,
            extract_media=bool(extract_media),
        )
        after = os.stat(read_path)
        if before.st_size != after.st_size or before.st_mtime_ns != after.st_mtime_ns:
            raise ValueError("File changed while being read during Drive sync. Please refresh and retry.")
        return chat_data, meta, after

    def cache_chat(self, chat_id, extract_media=None, force=False):
        item = self.db.get_item(chat_id)
        if not item:
            raise FileNotFoundError("Chat not found")
        if item["item_type"] == "local_chat":
            return {"status": "local", "item": item, "seed_used": False}
        if item["item_type"] == "attachment":
            return self.cache_attachment_item(chat_id, force=force)

        if extract_media is None:
            settings = load_settings()
            extract_media = settings.get("attachment_load_mode") == "auto"

        lock = self._get_chat_lock(chat_id)
        with lock:
            item = self.db.get_item(chat_id)
            cache_path = item.get("cache_path") or self._cache_json_path(chat_id)
            if not force and item["is_cached"] and not self._is_item_outdated(item) and os.path.isfile(cache_path):
                if extract_media and item.get("media_count", 0) > 0:
                    data = self._read_json(cache_path)
                    if self._has_unsaved_inline_media(data) and self._can_access_source(item):
                        pass
                    else:
                        return {"status": "skipped", "item": item, "seed_used": False}
                else:
                    return {"status": "skipped", "item": item, "seed_used": False}

            seed_path = self.scanner.find_seed_match(item["file_name"], item["file_size"], item["mtime"])
            read_path = seed_path if seed_path else item["source_path"]
            origin_type = "seed" if seed_path else "drive"

            if not os.path.isfile(read_path):
                if item["is_cached"] and os.path.isfile(cache_path):
                    return {"status": "offline_cached", "item": item, "seed_used": False}
                raise FileNotFoundError(f"Source file not accessible: {item['source_path']}")

            media_dir = self._media_dir(chat_id)
            try:
                chat_data, meta, st_after = self._parse_with_sync_guard(
                    read_path, chat_id, media_dir, bool(extract_media)
                )
            except ValueError:
                if item["is_cached"] and not force and os.path.isfile(cache_path):
                    return {"status": "offline_cached", "item": item, "seed_used": False}
                raise

            self._write_json_atomic(cache_path, chat_data)
            self.db.update_item_cache_metadata(
                chat_id=chat_id,
                cache_path=cache_path,
                cached_size=st_after.st_size,
                cached_mtime=st_after.st_mtime,
                meta=meta,
                origin_type=origin_type,
            )
            updated_item = self.db.get_item(chat_id)
            return {
                "status": "cached",
                "item": updated_item,
                "seed_used": bool(seed_path),
            }

    def _can_access_source(self, item):
        if self.scanner.find_seed_match(item["file_name"], item["file_size"], item["mtime"]):
            return True
        return os.path.isfile(item.get("source_path") or "")

    def _has_unsaved_inline_media(self, chat_data):
        for msg in chat_data.get("messages", []):
            for att in msg.get("attachments", []):
                if att.get("source") == "inline" and not att.get("saved"):
                    return True
        return False

    def cache_attachment_item(self, item_id, force=False):
        item = self.db.get_item(item_id)
        if not item:
            raise FileNotFoundError("Attachment not found")
        att_dir = os.path.join(MEDIA_CACHE_DIR, "attachments")
        os.makedirs(att_dir, exist_ok=True)
        _, ext = os.path.splitext(item["file_name"])
        target_path = os.path.join(att_dir, f"{item_id}{ext}")

        if not force and item["is_cached"] and not self._is_item_outdated(item) and os.path.isfile(target_path):
            return {"status": "skipped", "item": item, "seed_used": False}

        seed_path = self.scanner.find_seed_match(item["file_name"], item["file_size"], item["mtime"])
        read_path = seed_path if seed_path else item["source_path"]
        if not os.path.isfile(read_path):
            if item["is_cached"] and os.path.isfile(target_path):
                return {"status": "offline_cached", "item": item, "seed_used": False}
            raise FileNotFoundError(f"Attachment not accessible: {item['source_path']}")

        before = os.stat(read_path)
        tmp_path = target_path + ".tmp"
        shutil.copy2(read_path, tmp_path)
        after = os.stat(read_path)
        if before.st_size != after.st_size or before.st_mtime_ns != after.st_mtime_ns:
            try:
                os.remove(tmp_path)
            except OSError:
                pass
            raise ValueError("Attachment changed during copy. Please refresh and retry.")

        os.replace(tmp_path, target_path)
        meta = {
            "model": "",
            "total_tokens": 0,
            "message_count": 0,
            "first_msg_time": "",
            "last_msg_time": "",
            "media_count": 1,
            "search_text": "",
        }
        self.db.update_item_cache_metadata(
            chat_id=item_id,
            cache_path=target_path,
            cached_size=after.st_size,
            cached_mtime=after.st_mtime,
            meta=meta,
            origin_type="seed" if seed_path else "drive",
        )
        return {"status": "cached", "item": self.db.get_item(item_id), "seed_used": bool(seed_path)}

    def get_chat_data(self, chat_id, extract_media=None, force_refresh=False):
        item = self.db.get_item(chat_id)
        if not item:
            raise FileNotFoundError("Chat not found")
        if item["item_type"] == "attachment":
            raise ValueError("Item is an attachment, not a chat")

        if item["item_type"] == "local_chat":
            path = item.get("cache_path") or item.get("source_path")
            if not path or not os.path.isfile(path):
                raise FileNotFoundError("Local chat file missing")
            data = self._read_json(path)
            return item, data

        if extract_media is None:
            settings = load_settings()
            extract_media = settings.get("attachment_load_mode") == "auto"

        cache_path = item.get("cache_path") or self._cache_json_path(chat_id)
        need_load = force_refresh or not item["is_cached"] or not os.path.isfile(cache_path) or self._is_item_outdated(item)
        if need_load:
            self.cache_chat(chat_id, extract_media=extract_media, force=force_refresh)
            item = self.db.get_item(chat_id)
            cache_path = item.get("cache_path") or self._cache_json_path(chat_id)

        data = self._read_json(cache_path)
        if extract_media and self._has_unsaved_inline_media(data) and self._can_access_source(item):
            self.cache_chat(chat_id, extract_media=True, force=True)
            item = self.db.get_item(chat_id)
            data = self._read_json(item.get("cache_path") or cache_path)
        return item, data

    def extract_chat_media_now(self, chat_id):
        item = self.db.get_item(chat_id)
        if not item:
            raise FileNotFoundError("Chat not found")
        if item["item_type"] == "local_chat":
            return self.get_chat_data(chat_id)
        self.cache_chat(chat_id, extract_media=True, force=True)
        return self.get_chat_data(chat_id, extract_media=True, force_refresh=False)

    def evict_chat_cache(self, chat_id):
        item = self.db.get_item(chat_id)
        if not item or item["item_type"] == "local_chat":
            return False
        cache_path = item.get("cache_path") or self._cache_json_path(chat_id)
        if os.path.isfile(cache_path):
            try:
                os.remove(cache_path)
            except OSError:
                pass
        media_dir = self._media_dir(chat_id)
        if os.path.isdir(media_dir):
            try:
                shutil.rmtree(media_dir)
            except OSError:
                pass
        self.db.clear_item_cache(chat_id)
        return True

    def get_media_file_path(self, chat_id, filename):
        safe_name = os.path.basename(filename)
        path = os.path.join(self._media_dir(chat_id), safe_name)
        if os.path.isfile(path):
            return path
        return None

    def _is_within_allowed_roots(self, target_path):
        if not target_path:
            return False
        norm_target = os.path.normcase(os.path.abspath(target_path))
        roots = [CACHE_DIR, MEDIA_CACHE_DIR, LOCAL_CHATS_DIR]
        roots.extend(self.scanner.discover_target_folders())
        seed_dir = (load_settings().get("seed_folder") or "").strip()
        if seed_dir:
            roots.append(seed_dir)
        for root in roots:
            try:
                norm_root = os.path.normcase(os.path.abspath(root))
                if os.path.commonpath([norm_target, norm_root]) == norm_root:
                    return True
            except ValueError:
                continue
        return False

    def get_attachment_file_path(self, item_id, auto_cache=True):
        item = self.db.get_item(item_id)
        if not item or item["item_type"] != "attachment":
            return None, None
        cache_path = item.get("cache_path")
        if item["is_cached"] and cache_path and os.path.isfile(cache_path) and self._is_within_allowed_roots(cache_path):
            return item, cache_path
        seed_path = self.scanner.find_seed_match(item["file_name"], item["file_size"], item["mtime"])
        if seed_path and os.path.isfile(seed_path) and self._is_within_allowed_roots(seed_path):
            if auto_cache:
                res = self.cache_attachment_item(item_id)
                return res["item"], res["item"].get("cache_path")
            return item, seed_path
        if os.path.isfile(item["source_path"]) and self._is_within_allowed_roots(item["source_path"]):
            if auto_cache:
                res = self.cache_attachment_item(item_id)
                return res["item"], res["item"].get("cache_path")
            return item, item["source_path"]
        return item, None

    def read_attachment_text(self, item_id, max_bytes=2 * 1024 * 1024):
        item, path = self.get_attachment_file_path(item_id, auto_cache=False)
        if not item:
            raise FileNotFoundError("Attachment not found")
        if not path:
            raise FileNotFoundError("Attachment file not accessible")
        file_size = os.path.getsize(path)
        truncated = file_size > max_bytes
        with open(path, "rb") as f:
            raw = f.read(max_bytes)
        try:
            content = raw.decode("utf-8-sig")
        except UnicodeDecodeError:
            content = raw.decode("utf-8", errors="replace")
        return {
            "id": item["id"],
            "name": item["effective_name"],
            "file_name": item["file_name"],
            "size": file_size,
            "truncated": truncated,
            "content": content,
        }

    def get_chat_media_gallery(self, chat_id):
        _, chat_data = self.get_chat_data(chat_id, extract_media=False)
        gallery = []
        for msg in chat_data.get("messages", []):
            for att_idx, att in enumerate(msg.get("attachments") or []):
                entry = dict(att)
                entry["msgIndex"] = msg.get("index", 0)
                entry["msgRole"] = msg.get("role", "user")
                entry["msgTime"] = msg.get("createTime", "")
                entry["attIndex"] = att_idx
                gallery.append(entry)
        return {"chat_id": chat_id, "items": gallery}

    def _make_unique_local_name(self, base_name):
        existing_res = self.db.list_items(
            drive="LOCAL",
            include_attachments=False,
            limit=10000,
        )
        existing_names = {it["file_name"].lower() for it in existing_res["items"]}
        if base_name.lower() not in existing_names:
            return base_name
        counter = 2
        while f"{base_name} ({counter})".lower() in existing_names:
            counter += 1
        return f"{base_name} ({counter})"

    def _copy_media_dir_if_exists(self, src_chat_id, dst_chat_id, messages):
        src_dir = self._media_dir(src_chat_id)
        dst_dir = self._media_dir(dst_chat_id)
        copied_any = False
        if os.path.isdir(src_dir):
            os.makedirs(dst_dir, exist_ok=True)
            for msg in messages:
                for att in msg.get("attachments") or []:
                    if att.get("source") == "inline" and att.get("localFile"):
                        fn = os.path.basename(att["localFile"])
                        src_file = os.path.join(src_dir, fn)
                        dst_file = os.path.join(dst_dir, fn)
                        if os.path.isfile(src_file):
                            shutil.copy2(src_file, dst_file)
                            copied_any = True
                        att["url"] = f"/api/media/{dst_chat_id}/{fn}"
        if not copied_any and os.path.isdir(dst_dir):
            try:
                os.rmdir(dst_dir)
            except OSError:
                pass

    def _recalc_chat_stats(self, chat_data):
        messages = chat_data.get("messages") or []
        total_tokens = 0
        total_media = 0
        timestamps = []
        for idx, msg in enumerate(messages):
            msg["index"] = idx
            total_tokens += int(msg.get("tokens") or 0)
            total_media += len(msg.get("attachments") or [])
            if msg.get("createTime"):
                timestamps.append(msg["createTime"])
        timestamps.sort()
        chat_data["totalTokens"] = total_tokens
        chat_data["messageCount"] = len(messages)
        chat_data["mediaCount"] = total_media
        if timestamps:
            chat_data["firstMsgTime"] = timestamps[0]
            chat_data["lastMsgTime"] = timestamps[-1]
        return total_tokens, total_media, build_search_text(messages)

    def create_local_branch(self, chat_id, up_to_index):
        src_item, src_data = self.get_chat_data(chat_id, extract_media=False)
        src_messages = src_data.get("messages") or []
        if not src_messages:
            raise ValueError("Cannot branch an empty chat")
        cut_idx = max(0, min(int(up_to_index), len(src_messages) - 1))
        sliced_messages = json.loads(json.dumps(src_messages[: cut_idx + 1]))
        index_map = {idx: idx for idx in range(len(sliced_messages))}

        new_id = f"local_{uuid.uuid4().hex}"
        base_label = src_item.get("effective_name") or src_item["file_name"]
        if base_label.lower().startswith("local "):
            branch_name = self._make_unique_local_name(f"Local Branch of {base_label[6:].strip()}")
        else:
            branch_name = self._make_unique_local_name(f"Local Branch of {base_label}")

        self._copy_media_dir_if_exists(chat_id, new_id, sliced_messages)

        new_data = {
            "id": new_id,
            "formatVersion": 1,
            "runSettings": dict(src_data.get("runSettings") or {}),
            "systemInstruction": src_data.get("systemInstruction") or "",
            "firstMsgTime": src_data.get("firstMsgTime") or "",
            "lastMsgTime": src_data.get("lastMsgTime") or "",
            "messages": sliced_messages,
        }
        total_tokens, total_media, search_text = self._recalc_chat_stats(new_data)
        target_path = os.path.join(LOCAL_CHATS_DIR, f"{new_id}.json")
        self._write_json_atomic(target_path, new_data)
        file_size = os.path.getsize(target_path)

        created = self.db.create_local_chat_item(
            {
                "id": new_id,
                "source_path": target_path,
                "folder_path": LOCAL_CHATS_DIR,
                "file_name": branch_name,
                "cache_path": target_path,
                "file_size": file_size,
                "mtime": time.time(),
                "model": (new_data.get("runSettings") or {}).get("model", ""),
                "total_tokens": total_tokens,
                "message_count": len(sliced_messages),
                "first_msg_time": new_data.get("firstMsgTime", ""),
                "last_msg_time": new_data.get("lastMsgTime", ""),
                "media_count": total_media,
                "ai_studio_url": src_item.get("ai_studio_url", ""),
                "parent_chat_id": chat_id,
                "search_text": search_text,
            }
        )
        self.db.copy_chat_relations(chat_id, new_id, index_map)
        return created, new_data

    def delete_messages_with_local_copy(self, chat_id, indices_to_delete):
        remove_set = {int(i) for i in indices_to_delete}
        if not remove_set:
            raise ValueError("No messages selected for deletion")

        src_item, src_data = self.get_chat_data(chat_id, extract_media=False)
        src_messages = src_data.get("messages") or []
        kept_messages = []
        index_map = {}
        for idx, msg in enumerate(src_messages):
            if idx not in remove_set:
                index_map[idx] = len(kept_messages)
                kept_messages.append(json.loads(json.dumps(msg)))

        if src_item["item_type"] == "local_chat":
            src_data["messages"] = kept_messages
            total_tokens, total_media, search_text = self._recalc_chat_stats(src_data)
            target_path = src_item.get("cache_path") or src_item["source_path"]
            self._write_json_atomic(target_path, src_data)
            file_size = os.path.getsize(target_path)
            self.db.update_item_cache_metadata(
                chat_id=chat_id,
                cache_path=target_path,
                cached_size=file_size,
                cached_mtime=time.time(),
                meta={
                    "model": (src_data.get("runSettings") or {}).get("model", ""),
                    "total_tokens": total_tokens,
                    "message_count": len(kept_messages),
                    "first_msg_time": src_data.get("firstMsgTime", ""),
                    "last_msg_time": src_data.get("lastMsgTime", ""),
                    "media_count": total_media,
                    "search_text": search_text,
                },
                origin_type="local",
            )
            self.db.remap_chat_marks(chat_id, index_map)
            return self.db.get_item(chat_id), src_data, False

        new_id = f"local_{uuid.uuid4().hex}"
        base_label = src_item.get("effective_name") or src_item["file_name"]
        local_name = self._make_unique_local_name(f"Local {base_label}")
        self._copy_media_dir_if_exists(chat_id, new_id, kept_messages)

        new_data = {
            "id": new_id,
            "formatVersion": 1,
            "runSettings": dict(src_data.get("runSettings") or {}),
            "systemInstruction": src_data.get("systemInstruction") or "",
            "firstMsgTime": src_data.get("firstMsgTime") or "",
            "lastMsgTime": src_data.get("lastMsgTime") or "",
            "messages": kept_messages,
        }
        total_tokens, total_media, search_text = self._recalc_chat_stats(new_data)
        target_path = os.path.join(LOCAL_CHATS_DIR, f"{new_id}.json")
        self._write_json_atomic(target_path, new_data)
        file_size = os.path.getsize(target_path)

        created = self.db.create_local_chat_item(
            {
                "id": new_id,
                "source_path": target_path,
                "folder_path": LOCAL_CHATS_DIR,
                "file_name": local_name,
                "cache_path": target_path,
                "file_size": file_size,
                "mtime": time.time(),
                "model": (new_data.get("runSettings") or {}).get("model", ""),
                "total_tokens": total_tokens,
                "message_count": len(kept_messages),
                "first_msg_time": new_data.get("firstMsgTime", ""),
                "last_msg_time": new_data.get("lastMsgTime", ""),
                "media_count": total_media,
                "ai_studio_url": src_item.get("ai_studio_url", ""),
                "parent_chat_id": chat_id,
                "search_text": search_text,
            }
        )
        self.db.copy_chat_relations(chat_id, new_id, index_map)
        return created, new_data, True

    def _derive_local_title(self, prompt_text=""):
        cleaned = re.sub(r"\s+", " ", str(prompt_text or "")).strip()
        if not cleaned:
            return self._make_unique_local_name("Local Chat")
        snippet = cleaned[:48].strip()
        if len(cleaned) > 48:
            snippet = snippet.rstrip(" .,;:") + "..."
        return self._make_unique_local_name(f"Local {snippet}")

    def create_empty_local_chat(self, title="", run_settings=None, system_instruction=""):
        new_id = f"local_{uuid.uuid4().hex}"
        local_name = self._make_unique_local_name(title) if title else self._make_unique_local_name("Local Chat")
        now_iso = utc_iso_now()
        new_data = {
            "id": new_id,
            "formatVersion": 1,
            "runSettings": dict(run_settings or {}),
            "systemInstruction": str(system_instruction or ""),
            "totalTokens": 0,
            "messageCount": 0,
            "firstMsgTime": now_iso,
            "lastMsgTime": now_iso,
            "mediaCount": 0,
            "messages": [],
        }
        target_path = os.path.join(LOCAL_CHATS_DIR, f"{new_id}.json")
        self._write_json_atomic(target_path, new_data)
        file_size = os.path.getsize(target_path)
        created = self.db.create_local_chat_item(
            {
                "id": new_id,
                "source_path": target_path,
                "folder_path": LOCAL_CHATS_DIR,
                "file_name": local_name,
                "cache_path": target_path,
                "file_size": file_size,
                "mtime": time.time(),
                "model": (new_data.get("runSettings") or {}).get("model", ""),
                "total_tokens": 0,
                "message_count": 0,
                "first_msg_time": now_iso,
                "last_msg_time": now_iso,
                "media_count": 0,
                "ai_studio_url": "",
                "parent_chat_id": "",
                "search_text": "",
            }
        )
        return created, new_data

    def clone_chat_to_local_copy(self, chat_id, run_settings_override=None, system_instruction_override=None):
        src_item, src_data = self.get_chat_data(chat_id, extract_media=False)
        if src_item["item_type"] == "local_chat":
            return src_item, src_data, False

        src_messages = json.loads(json.dumps(src_data.get("messages") or []))
        index_map = {idx: idx for idx in range(len(src_messages))}
        new_id = f"local_{uuid.uuid4().hex}"
        base_label = src_item.get("effective_name") or src_item["file_name"]
        local_name = self._make_unique_local_name(f"Local {base_label}")
        self._copy_media_dir_if_exists(chat_id, new_id, src_messages)

        merged_settings = dict(src_data.get("runSettings") or {})
        if isinstance(run_settings_override, dict):
            merged_settings.update(run_settings_override)

        sys_inst = (
            str(system_instruction_override)
            if system_instruction_override is not None
            else (src_data.get("systemInstruction") or "")
        )

        new_data = {
            "id": new_id,
            "formatVersion": 1,
            "runSettings": merged_settings,
            "systemInstruction": sys_inst,
            "firstMsgTime": src_data.get("firstMsgTime") or "",
            "lastMsgTime": src_data.get("lastMsgTime") or "",
            "messages": src_messages,
        }
        total_tokens, total_media, search_text = self._recalc_chat_stats(new_data)
        target_path = os.path.join(LOCAL_CHATS_DIR, f"{new_id}.json")
        self._write_json_atomic(target_path, new_data)
        file_size = os.path.getsize(target_path)

        created = self.db.create_local_chat_item(
            {
                "id": new_id,
                "source_path": target_path,
                "folder_path": LOCAL_CHATS_DIR,
                "file_name": local_name,
                "cache_path": target_path,
                "file_size": file_size,
                "mtime": time.time(),
                "model": merged_settings.get("model", ""),
                "total_tokens": total_tokens,
                "message_count": len(src_messages),
                "first_msg_time": new_data.get("firstMsgTime", ""),
                "last_msg_time": new_data.get("lastMsgTime", ""),
                "media_count": total_media,
                "ai_studio_url": src_item.get("ai_studio_url", ""),
                "parent_chat_id": chat_id,
                "search_text": search_text,
            }
        )
        self.db.copy_chat_relations(chat_id, new_id, index_map)
        return created, new_data, True

    def save_local_chat_attachments(self, chat_id, raw_attachments):
        if not raw_attachments:
            return [], []
        media_dir = self._media_dir(chat_id)
        os.makedirs(media_dir, exist_ok=True)
        saved_meta = []
        disk_items = []
        ts_ms = int(time.time() * 1000)
        for idx, raw in enumerate(raw_attachments):
            if not isinstance(raw, dict):
                continue
            orig_name = os.path.basename(str(raw.get("name") or f"attachment_{idx}"))
            b64_data = str(raw.get("dataBase64") or "")
            if not b64_data:
                continue
            if b64_data.startswith("data:") and "," in b64_data:
                b64_data = b64_data.split(",", 1)[1]
            binary = base64.b64decode(b64_data, validate=False)
            raw_mime = str(raw.get("mimeType") or "")
            upload_mime = guess_upload_mime(orig_name, raw_mime)
            _, ext = os.path.splitext(orig_name)
            if not ext:
                ext = mime_to_extension(raw_mime or upload_mime)
            local_name = f"up_{ts_ms}_{idx}{ext.lower()}"
            full_path = os.path.join(media_dir, local_name)
            with open(full_path, "wb") as f:
                f.write(binary)
            att_type = _classify_attachment_type(raw_mime or upload_mime, orig_name)
            att_entry = {
                "type": att_type,
                "source": "inline",
                "mimeType": raw_mime or upload_mime,
                "uploadMimeType": upload_mime,
                "name": orig_name,
                "localFile": local_name,
                "saved": True,
                "size": len(binary),
                "url": f"/api/media/{chat_id}/{local_name}",
            }
            saved_meta.append(att_entry)
            disk_items.append((att_entry, full_path, upload_mime, orig_name))
        return saved_meta, disk_items

    def append_messages_to_local_chat(self, chat_id, new_messages, run_settings_update=None, system_instruction=None):
        lock = self._get_chat_lock(chat_id)
        with lock:
            item = self.db.get_item(chat_id)
            if not item or item["item_type"] != "local_chat":
                raise ValueError("Target chat is not a local chat")
            target_path = item.get("cache_path") or item["source_path"]
            data = self._read_json(target_path)
            if isinstance(run_settings_update, dict):
                rs = dict(data.get("runSettings") or {})
                rs.update(run_settings_update)
                data["runSettings"] = rs
            if system_instruction is not None:
                data["systemInstruction"] = str(system_instruction)
            msgs = data.setdefault("messages", [])
            appended = []
            for m in new_messages:
                msg_copy = dict(m)
                msg_copy["index"] = len(msgs)
                msgs.append(msg_copy)
                appended.append(msg_copy)
            total_tokens, total_media, search_text = self._recalc_chat_stats(data)
            self._write_json_atomic(target_path, data)
            file_size = os.path.getsize(target_path)
            self.db.update_item_cache_metadata(
                chat_id=chat_id,
                cache_path=target_path,
                cached_size=file_size,
                cached_mtime=time.time(),
                meta={
                    "model": (data.get("runSettings") or {}).get("model", ""),
                    "total_tokens": total_tokens,
                    "message_count": len(msgs),
                    "first_msg_time": data.get("firstMsgTime", ""),
                    "last_msg_time": data.get("lastMsgTime", ""),
                    "media_count": total_media,
                    "search_text": search_text,
                },
                origin_type="local",
            )
            return self.db.get_item(chat_id), data, appended


    def delete_local_chat(self, chat_id):
        item = self.db.get_item(chat_id)
        if not item or item["item_type"] != "local_chat":
            raise ValueError("Only local chats can be deleted")
        path = item.get("cache_path") or item.get("source_path")
        if path and os.path.isfile(path):
            try:
                os.remove(path)
            except OSError:
                pass
        media_dir = self._media_dir(chat_id)
        if os.path.isdir(media_dir):
            try:
                shutil.rmtree(media_dir)
            except OSError:
                pass
        self.db.delete_item(chat_id)
        return True

    def start_batch_download(
        self,
        mode="all",
        limit_n=20,
        chat_ids=None,
        drive="ALL",
        sort_by="last_desc",
        include_attachments=False,
        force=False,
    ):
        with self._dl_lock:
            if self._dl_thread and self._dl_thread.is_alive():
                return {"started": False, "reason": "already_running", "status": dict(self._dl_status)}

            if mode == "manual" and chat_ids:
                targets = []
                for cid in chat_ids:
                    it = self.db.get_item(cid)
                    if it and it["item_type"] == "chat":
                        targets.append(it)
            elif mode == "last_n":
                targets = self.db.get_item_full_ids_for_download(
                    drive=drive,
                    sort_by=sort_by,
                    limit=max(1, int(limit_n or 20)),
                )
            else:
                targets = self.db.get_item_full_ids_for_download(
                    drive=drive,
                    sort_by=sort_by,
                    limit=None,
                )

            self._dl_cancel_event.clear()
            self._dl_pause_event.set()
            self._dl_status = {
                "state": "running",
                "total": len(targets),
                "completed": 0,
                "failed": 0,
                "skipped": 0,
                "seed_hits": 0,
                "current_name": "",
                "current_id": "",
                "include_attachments": bool(include_attachments),
                "started_at": time.time(),
                "finished_at": 0,
                "errors": [],
            }

            if not targets:
                self._dl_status["state"] = "completed"
                self._dl_status["finished_at"] = time.time()
                return {"started": True, "status": dict(self._dl_status)}

            self._dl_thread = threading.Thread(
                target=self._run_batch_worker,
                args=(targets, bool(include_attachments), bool(force)),
                daemon=True,
            )
            self._dl_thread.start()
            return {"started": True, "status": dict(self._dl_status)}

    def _run_batch_worker(self, targets, include_attachments, force):
        for target in targets:
            if self._dl_cancel_event.is_set():
                with self._dl_lock:
                    self._dl_status["state"] = "cancelled"
                    self._dl_status["finished_at"] = time.time()
                    self._dl_status["current_name"] = ""
                    self._dl_status["current_id"] = ""
                return

            while not self._dl_pause_event.is_set():
                if self._dl_cancel_event.is_set():
                    with self._dl_lock:
                        self._dl_status["state"] = "cancelled"
                        self._dl_status["finished_at"] = time.time()
                        self._dl_status["current_name"] = ""
                        self._dl_status["current_id"] = ""
                    return
                time.sleep(0.15)

            cid = target["id"]
            cname = target.get("file_name") or cid
            with self._dl_lock:
                self._dl_status["current_name"] = cname
                self._dl_status["current_id"] = cid

            try:
                res = self.cache_chat(cid, extract_media=include_attachments, force=force)
                with self._dl_lock:
                    if res.get("status") in ("skipped", "offline_cached", "local"):
                        self._dl_status["skipped"] += 1
                    else:
                        self._dl_status["completed"] += 1
                    if res.get("seed_used"):
                        self._dl_status["seed_hits"] += 1
            except Exception as exc:
                with self._dl_lock:
                    self._dl_status["failed"] += 1
                    errs = self._dl_status["errors"]
                    errs.append(f"{cname}: {exc}")
                    if len(errs) > 15:
                        self._dl_status["errors"] = errs[-15:]

        with self._dl_lock:
            self._dl_status["state"] = "completed"
            self._dl_status["finished_at"] = time.time()
            self._dl_status["current_name"] = ""
            self._dl_status["current_id"] = ""

    def pause_download(self):
        with self._dl_lock:
            if self._dl_status["state"] == "running":
                self._dl_pause_event.clear()
                self._dl_status["state"] = "paused"
            return dict(self._dl_status)

    def resume_download(self):
        with self._dl_lock:
            if self._dl_status["state"] == "paused":
                self._dl_pause_event.set()
                self._dl_status["state"] = "running"
            return dict(self._dl_status)

    def cancel_download(self):
        with self._dl_lock:
            if self._dl_status["state"] in ("running", "paused"):
                self._dl_cancel_event.set()
                self._dl_pause_event.set()
            return dict(self._dl_status)

    def get_download_status(self):
        with self._dl_lock:
            return dict(self._dl_status)
