import os
import sqlite3
import threading
import time

from app.config import DB_PATH, TAG_COLORS, ensure_dirs, strip_branch_prefixes


class Database:
    def __init__(self, db_path=DB_PATH):
        ensure_dirs()
        self.db_path = db_path
        self._lock = threading.RLock()
        self._init_schema()

    def _connect(self):
        conn = sqlite3.connect(self.db_path, timeout=30, check_same_thread=False)
        conn.row_factory = sqlite3.Row
        conn.execute("PRAGMA journal_mode=WAL")
        conn.execute("PRAGMA synchronous=NORMAL")
        conn.execute("PRAGMA foreign_keys=ON")
        return conn

    def _init_schema(self):
        with self._lock:
            conn = self._connect()
            try:
                conn.executescript(
                    """
                    CREATE TABLE IF NOT EXISTS items (
                        id TEXT PRIMARY KEY,
                        source_path TEXT UNIQUE NOT NULL,
                        drive_letter TEXT NOT NULL,
                        folder_path TEXT NOT NULL,
                        file_name TEXT NOT NULL,
                        display_name TEXT,
                        item_type TEXT NOT NULL,
                        file_size INTEGER DEFAULT 0,
                        mtime REAL DEFAULT 0,
                        is_cached INTEGER DEFAULT 0,
                        cached_size INTEGER DEFAULT 0,
                        cached_mtime REAL DEFAULT 0,
                        cache_path TEXT,
                        drive_available INTEGER DEFAULT 1,
                        model TEXT DEFAULT '',
                        total_tokens INTEGER DEFAULT 0,
                        message_count INTEGER DEFAULT 0,
                        first_msg_time TEXT DEFAULT '',
                        last_msg_time TEXT DEFAULT '',
                        has_media INTEGER DEFAULT 0,
                        media_count INTEGER DEFAULT 0,
                        ai_studio_url TEXT DEFAULT '',
                        parent_chat_id TEXT DEFAULT '',
                        origin_type TEXT DEFAULT 'drive',
                        search_text TEXT DEFAULT '',
                        created_at REAL DEFAULT 0,
                        updated_at REAL DEFAULT 0
                    );

                    CREATE INDEX IF NOT EXISTS idx_items_type ON items(item_type);
                    CREATE INDEX IF NOT EXISTS idx_items_drive ON items(drive_letter);
                    CREATE INDEX IF NOT EXISTS idx_items_cached ON items(is_cached);
                    CREATE INDEX IF NOT EXISTS idx_items_last_time ON items(last_msg_time);
                    CREATE INDEX IF NOT EXISTS idx_items_first_time ON items(first_msg_time);
                    CREATE INDEX IF NOT EXISTS idx_items_name ON items(file_name);

                    CREATE TABLE IF NOT EXISTS playlists (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        name TEXT UNIQUE NOT NULL,
                        color TEXT DEFAULT '',
                        sort_order INTEGER DEFAULT 0,
                        created_at REAL DEFAULT 0
                    );

                    CREATE TABLE IF NOT EXISTS playlist_items (
                        playlist_id INTEGER NOT NULL,
                        chat_id TEXT NOT NULL,
                        added_at REAL DEFAULT 0,
                        PRIMARY KEY (playlist_id, chat_id),
                        FOREIGN KEY (playlist_id) REFERENCES playlists(id) ON DELETE CASCADE,
                        FOREIGN KEY (chat_id) REFERENCES items(id) ON DELETE CASCADE
                    );

                    CREATE TABLE IF NOT EXISTS pinned_messages (
                        chat_id TEXT NOT NULL,
                        msg_index INTEGER NOT NULL,
                        preview TEXT DEFAULT '',
                        role TEXT DEFAULT '',
                        created_at REAL DEFAULT 0,
                        PRIMARY KEY (chat_id, msg_index),
                        FOREIGN KEY (chat_id) REFERENCES items(id) ON DELETE CASCADE
                    );

                    CREATE TABLE IF NOT EXISTS message_tags (
                        chat_id TEXT NOT NULL,
                        msg_index INTEGER NOT NULL,
                        tag TEXT NOT NULL,
                        preview TEXT DEFAULT '',
                        role TEXT DEFAULT '',
                        msg_time TEXT DEFAULT '',
                        created_at REAL DEFAULT 0,
                        PRIMARY KEY (chat_id, msg_index, tag),
                        FOREIGN KEY (chat_id) REFERENCES items(id) ON DELETE CASCADE
                    );

                    CREATE INDEX IF NOT EXISTS idx_tags_tag ON message_tags(tag);
                    CREATE INDEX IF NOT EXISTS idx_tags_chat ON message_tags(chat_id);
                    """
                )
                conn.commit()
            finally:
                conn.close()

    def _row_to_item_dict(self, row):
        d = dict(row)
        d.pop("search_text", None)
        d["effective_name"] = d["display_name"] if d.get("display_name") else d["file_name"]
        d["needs_update"] = bool(
            d["item_type"] == "chat"
            and d["is_cached"]
            and d["drive_available"]
            and (
                d["file_size"] != d["cached_size"]
                or abs(float(d["mtime"] or 0) - float(d["cached_mtime"] or 0)) > 1.0
            )
        )
        return d

    def bulk_upsert_scanned_items(self, items_list):
        if not items_list:
            return {"added": 0, "updated": 0}
        now = time.time()
        added = 0
        updated = 0
        with self._lock:
            conn = self._connect()
            try:
                existing_rows = conn.execute(
                    "SELECT id, file_size, mtime, drive_available, item_type FROM items WHERE origin_type != 'local'"
                ).fetchall()
                existing_map = {r["id"]: dict(r) for r in existing_rows}

                to_insert = []
                to_update = []
                for item in items_list:
                    cid = item["id"]
                    if cid not in existing_map:
                        added += 1
                        to_insert.append(
                            (
                                cid,
                                item["source_path"],
                                item["drive_letter"],
                                item["folder_path"],
                                item["file_name"],
                                item["item_type"],
                                int(item["file_size"]),
                                float(item["mtime"]),
                                1,
                                item.get("origin_type", "drive"),
                                now,
                                now,
                            )
                        )
                    else:
                        ex = existing_map[cid]
                        changed = (
                            ex["file_size"] != int(item["file_size"])
                            or abs(float(ex["mtime"] or 0) - float(item["mtime"] or 0)) > 1.0
                            or ex["drive_available"] != 1
                            or ex["item_type"] != item["item_type"]
                        )
                        if changed:
                            updated += 1
                            to_update.append(
                                (
                                    item["drive_letter"],
                                    item["folder_path"],
                                    item["file_name"],
                                    item["item_type"],
                                    int(item["file_size"]),
                                    float(item["mtime"]),
                                    1,
                                    now,
                                    cid,
                                )
                            )

                if to_insert:
                    conn.executemany(
                        """
                        INSERT INTO items (
                            id, source_path, drive_letter, folder_path, file_name,
                            item_type, file_size, mtime, drive_available, origin_type,
                            created_at, updated_at
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        """,
                        to_insert,
                    )
                if to_update:
                    conn.executemany(
                        """
                        UPDATE items SET
                            drive_letter = ?, folder_path = ?, file_name = ?,
                            item_type = ?, file_size = ?, mtime = ?,
                            drive_available = ?, updated_at = ?
                        WHERE id = ?
                        """,
                        to_update,
                    )
                conn.commit()
            finally:
                conn.close()
        return {"added": added, "updated": updated}

    def reconcile_scanned_folders(self, mounted_folders, seen_ids_by_folder):
        if not mounted_folders:
            return
        norm_mounted = {os.path.normcase(os.path.abspath(f)) for f in mounted_folders}
        with self._lock:
            conn = self._connect()
            try:
                rows = conn.execute(
                    "SELECT id, folder_path, is_cached, drive_available FROM items WHERE origin_type != 'local'"
                ).fetchall()
                to_delete = []
                to_mark_offline = []
                for row in rows:
                    folder_norm = os.path.normcase(os.path.abspath(row["folder_path"]))
                    if folder_norm in norm_mounted:
                        seen_ids = seen_ids_by_folder.get(folder_norm, set())
                        if row["id"] not in seen_ids:
                            if row["is_cached"]:
                                if row["drive_available"] != 0:
                                    to_mark_offline.append((row["id"],))
                            else:
                                to_delete.append((row["id"],))
                    else:
                        if row["drive_available"] != 0:
                            to_mark_offline.append((row["id"],))

                if to_delete:
                    conn.executemany("DELETE FROM items WHERE id = ?", to_delete)
                if to_mark_offline:
                    conn.executemany("UPDATE items SET drive_available = 0 WHERE id = ?", to_mark_offline)
                conn.commit()
            finally:
                conn.close()

    def get_uncached_items_missing_times(self):
        with self._lock:
            conn = self._connect()
            try:
                rows = conn.execute(
                    """
                    SELECT id, file_name, file_size, mtime
                    FROM items
                    WHERE item_type = 'chat' AND (first_msg_time IS NULL OR first_msg_time = '')
                    """
                ).fetchall()
                return [dict(r) for r in rows]
            finally:
                conn.close()

    def fill_item_metadata_only(self, chat_id, meta):
        with self._lock:
            conn = self._connect()
            try:
                conn.execute(
                    """
                    UPDATE items SET
                        model = ?,
                        total_tokens = ?,
                        message_count = ?,
                        first_msg_time = ?,
                        last_msg_time = ?,
                        has_media = ?,
                        media_count = ?
                    WHERE id = ? AND is_cached = 0
                    """,
                    (
                        meta.get("model", ""),
                        int(meta.get("total_tokens", 0)),
                        int(meta.get("message_count", 0)),
                        meta.get("first_msg_time", ""),
                        meta.get("last_msg_time", ""),
                        1 if meta.get("media_count", 0) > 0 else 0,
                        int(meta.get("media_count", 0)),
                        chat_id,
                    ),
                )
                conn.commit()
            finally:
                conn.close()

    def create_local_chat_item(self, item_data):
        now = time.time()
        with self._lock:
            conn = self._connect()
            try:
                conn.execute(
                    """
                    INSERT OR REPLACE INTO items (
                        id, source_path, drive_letter, folder_path, file_name,
                        display_name, item_type, file_size, mtime, is_cached,
                        cached_size, cached_mtime, cache_path, drive_available,
                        model, total_tokens, message_count, first_msg_time,
                        last_msg_time, has_media, media_count, ai_studio_url,
                        parent_chat_id, origin_type, search_text, created_at, updated_at
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    (
                        item_data["id"],
                        item_data["source_path"],
                        "LOCAL",
                        item_data["folder_path"],
                        item_data["file_name"],
                        None,
                        "local_chat",
                        int(item_data.get("file_size", 0)),
                        float(item_data.get("mtime", now)),
                        1,
                        int(item_data.get("file_size", 0)),
                        float(item_data.get("mtime", now)),
                        item_data["cache_path"],
                        1,
                        item_data.get("model", ""),
                        int(item_data.get("total_tokens", 0)),
                        int(item_data.get("message_count", 0)),
                        item_data.get("first_msg_time", ""),
                        item_data.get("last_msg_time", ""),
                        1 if item_data.get("media_count", 0) > 0 else 0,
                        int(item_data.get("media_count", 0)),
                        item_data.get("ai_studio_url", ""),
                        item_data.get("parent_chat_id", ""),
                        "local",
                        item_data.get("search_text", ""),
                        now,
                        now,
                    ),
                )
                conn.commit()
            finally:
                conn.close()
        return self.get_item(item_data["id"])

    def copy_chat_relations(self, src_chat_id, dst_chat_id, index_map):
        now = time.time()
        with self._lock:
            conn = self._connect()
            try:
                old_pins = conn.execute(
                    "SELECT msg_index, preview, role FROM pinned_messages WHERE chat_id = ?",
                    (src_chat_id,),
                ).fetchall()
                for row in old_pins:
                    old_idx = int(row["msg_index"])
                    if old_idx in index_map:
                        conn.execute(
                            "INSERT OR REPLACE INTO pinned_messages (chat_id, msg_index, preview, role, created_at) VALUES (?, ?, ?, ?, ?)",
                            (dst_chat_id, int(index_map[old_idx]), row["preview"], row["role"], now),
                        )

                old_tags = conn.execute(
                    "SELECT msg_index, tag, preview, role, msg_time FROM message_tags WHERE chat_id = ?",
                    (src_chat_id,),
                ).fetchall()
                for row in old_tags:
                    old_idx = int(row["msg_index"])
                    if old_idx in index_map:
                        conn.execute(
                            """
                            INSERT OR REPLACE INTO message_tags
                            (chat_id, msg_index, tag, preview, role, msg_time, created_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?)
                            """,
                            (
                                dst_chat_id,
                                int(index_map[old_idx]),
                                row["tag"],
                                row["preview"],
                                row["role"],
                                row["msg_time"],
                                now,
                            ),
                        )

                conn.execute(
                    """
                    INSERT OR IGNORE INTO playlist_items (playlist_id, chat_id, added_at)
                    SELECT playlist_id, ?, ?
                    FROM playlist_items
                    WHERE chat_id = ?
                    """,
                    (dst_chat_id, now, src_chat_id),
                )
                conn.commit()
            finally:
                conn.close()

    def remap_chat_marks(self, chat_id, index_map):
        with self._lock:
            conn = self._connect()
            try:
                old_pins = conn.execute(
                    "SELECT msg_index, preview, role, created_at FROM pinned_messages WHERE chat_id = ?",
                    (chat_id,),
                ).fetchall()
                old_tags = conn.execute(
                    "SELECT msg_index, tag, preview, role, msg_time, created_at FROM message_tags WHERE chat_id = ?",
                    (chat_id,),
                ).fetchall()
                conn.execute("DELETE FROM pinned_messages WHERE chat_id = ?", (chat_id,))
                conn.execute("DELETE FROM message_tags WHERE chat_id = ?", (chat_id,))
                for row in old_pins:
                    old_idx = int(row["msg_index"])
                    if old_idx in index_map:
                        conn.execute(
                            "INSERT OR REPLACE INTO pinned_messages (chat_id, msg_index, preview, role, created_at) VALUES (?, ?, ?, ?, ?)",
                            (chat_id, int(index_map[old_idx]), row["preview"], row["role"], row["created_at"]),
                        )
                for row in old_tags:
                    old_idx = int(row["msg_index"])
                    if old_idx in index_map:
                        conn.execute(
                            """
                            INSERT OR REPLACE INTO message_tags
                            (chat_id, msg_index, tag, preview, role, msg_time, created_at)
                            VALUES (?, ?, ?, ?, ?, ?, ?)
                            """,
                            (
                                chat_id,
                                int(index_map[old_idx]),
                                row["tag"],
                                row["preview"],
                                row["role"],
                                row["msg_time"],
                                row["created_at"],
                            ),
                        )
                conn.commit()
            finally:
                conn.close()

    def update_item_cache_metadata(self, chat_id, cache_path, cached_size, cached_mtime, meta, origin_type=None):
        now = time.time()
        with self._lock:
            conn = self._connect()
            try:
                if origin_type:
                    conn.execute(
                        """
                        UPDATE items SET
                            is_cached = 1,
                            cache_path = ?,
                            cached_size = ?,
                            cached_mtime = ?,
                            model = ?,
                            total_tokens = ?,
                            message_count = ?,
                            first_msg_time = ?,
                            last_msg_time = ?,
                            has_media = ?,
                            media_count = ?,
                            search_text = ?,
                            origin_type = ?,
                            updated_at = ?
                        WHERE id = ?
                        """,
                        (
                            cache_path,
                            int(cached_size),
                            float(cached_mtime),
                            meta.get("model", ""),
                            int(meta.get("total_tokens", 0)),
                            int(meta.get("message_count", 0)),
                            meta.get("first_msg_time", ""),
                            meta.get("last_msg_time", ""),
                            1 if meta.get("media_count", 0) > 0 else 0,
                            int(meta.get("media_count", 0)),
                            meta.get("search_text", ""),
                            origin_type,
                            now,
                            chat_id,
                        ),
                    )
                else:
                    conn.execute(
                        """
                        UPDATE items SET
                            is_cached = 1,
                            cache_path = ?,
                            cached_size = ?,
                            cached_mtime = ?,
                            model = ?,
                            total_tokens = ?,
                            message_count = ?,
                            first_msg_time = ?,
                            last_msg_time = ?,
                            has_media = ?,
                            media_count = ?,
                            search_text = ?,
                            updated_at = ?
                        WHERE id = ?
                        """,
                        (
                            cache_path,
                            int(cached_size),
                            float(cached_mtime),
                            meta.get("model", ""),
                            int(meta.get("total_tokens", 0)),
                            int(meta.get("message_count", 0)),
                            meta.get("first_msg_time", ""),
                            meta.get("last_msg_time", ""),
                            1 if meta.get("media_count", 0) > 0 else 0,
                            int(meta.get("media_count", 0)),
                            meta.get("search_text", ""),
                            now,
                            chat_id,
                        ),
                    )
                conn.commit()
            finally:
                conn.close()

    def clear_item_cache(self, chat_id):
        now = time.time()
        with self._lock:
            conn = self._connect()
            try:
                conn.execute(
                    """
                    UPDATE items SET
                        is_cached = 0,
                        cache_path = NULL,
                        cached_size = 0,
                        cached_mtime = 0,
                        search_text = '',
                        updated_at = ?
                    WHERE id = ? AND origin_type != 'local'
                    """,
                    (now, chat_id),
                )
                conn.commit()
            finally:
                conn.close()

    def get_item(self, chat_id):
        with self._lock:
            conn = self._connect()
            try:
                row = conn.execute("SELECT * FROM items WHERE id = ?", (chat_id,)).fetchone()
                if not row:
                    return None
                return self._row_to_item_dict(row)
            finally:
                conn.close()

    def get_item_full_ids_for_download(self, drive=None, cached_only=False, uncached_only=False, sort_by="last_desc", limit=None):
        clauses = ["item_type = 'chat'"]
        params = []
        if drive and drive != "ALL":
            clauses.append("drive_letter = ?")
            params.append(drive)
        if cached_only:
            clauses.append("is_cached = 1")
        if uncached_only:
            clauses.append("is_cached = 0")
        where_sql = " AND ".join(clauses)
        order_sql = self._build_order_sql(sort_by)
        limit_sql = f" LIMIT {int(limit)}" if limit else ""
        with self._lock:
            conn = self._connect()
            try:
                rows = conn.execute(
                    f"SELECT id, file_name, file_size, mtime, is_cached, drive_available FROM items WHERE {where_sql} ORDER BY {order_sql}{limit_sql}",
                    params,
                ).fetchall()
                return [dict(r) for r in rows]
            finally:
                conn.close()

    def _build_order_sql(self, sort_by):
        if sort_by == "last_asc":
            return "COALESCE(NULLIF(last_msg_time, ''), datetime(mtime, 'unixepoch')) ASC, LOWER(file_name) ASC"
        if sort_by == "first_desc":
            return "COALESCE(NULLIF(first_msg_time, ''), datetime(mtime, 'unixepoch')) DESC, LOWER(file_name) ASC"
        if sort_by == "first_asc":
            return "COALESCE(NULLIF(first_msg_time, ''), datetime(mtime, 'unixepoch')) ASC, LOWER(file_name) ASC"
        if sort_by == "name_asc":
            return "LOWER(COALESCE(NULLIF(display_name, ''), file_name)) ASC"
        return "COALESCE(NULLIF(last_msg_time, ''), datetime(mtime, 'unixepoch')) DESC, LOWER(file_name) ASC"

    def list_items(
        self,
        drive="ALL",
        include_attachments=False,
        only_attachments=False,
        cached_filter="all",
        playlist_id=None,
        search_query="",
        search_in_name=True,
        search_in_content=False,
        sort_by="last_desc",
        limit=1000,
        offset=0,
    ):
        clauses = []
        params = []
        if only_attachments:
            clauses.append("i.item_type = 'attachment'")
        elif not include_attachments:
            clauses.append("i.item_type IN ('chat', 'local_chat')")

        if drive and drive != "ALL":
            clauses.append("i.drive_letter = ?")
            params.append(drive)

        if cached_filter == "cached":
            clauses.append("i.is_cached = 1")
        elif cached_filter == "uncached":
            clauses.append("i.is_cached = 0")

        join_sql = ""
        if playlist_id is not None and str(playlist_id) != "" and str(playlist_id) != "ALL":
            join_sql = " JOIN playlist_items pi ON pi.chat_id = i.id AND pi.playlist_id = ?"
            params.insert(0, int(playlist_id))

        q = (search_query or "").strip().lower()
        if q and (search_in_name or search_in_content):
            sub_clauses = []
            like_val = f"%{q}%"
            if search_in_name:
                sub_clauses.append("(LOWER(i.file_name) LIKE ? OR LOWER(COALESCE(i.display_name, '')) LIKE ?)")
                params.extend([like_val, like_val])
            if search_in_content:
                sub_clauses.append("(i.is_cached = 1 AND i.search_text LIKE ?)")
                params.append(like_val)
            clauses.append("(" + " OR ".join(sub_clauses) + ")")

        where_sql = (" WHERE " + " AND ".join(clauses)) if clauses else ""
        order_sql = self._build_order_sql(sort_by).replace("file_name", "i.file_name").replace(
            "display_name", "i.display_name"
        ).replace("last_msg_time", "i.last_msg_time").replace("first_msg_time", "i.first_msg_time").replace(
            "mtime", "i.mtime"
        )

        with self._lock:
            conn = self._connect()
            try:
                count_row = conn.execute(
                    f"SELECT COUNT(*) AS cnt FROM items i{join_sql}{where_sql}",
                    params,
                ).fetchone()
                total = count_row["cnt"] if count_row else 0

                rows = conn.execute(
                    f"SELECT i.* FROM items i{join_sql}{where_sql} ORDER BY {order_sql} LIMIT ? OFFSET ?",
                    params + [int(limit), int(offset)],
                ).fetchall()
                items = [self._row_to_item_dict(r) for r in rows]

                if items:
                    ids = [it["id"] for it in items]
                    placeholders = ",".join("?" for _ in ids)
                    pl_rows = conn.execute(
                        f"""
                        SELECT pi.chat_id, p.id, p.name, p.color
                        FROM playlist_items pi
                        JOIN playlists p ON p.id = pi.playlist_id
                        WHERE pi.chat_id IN ({placeholders})
                        """,
                        ids,
                    ).fetchall()
                    pl_map = {}
                    for pr in pl_rows:
                        pl_map.setdefault(pr["chat_id"], []).append(
                            {"id": pr["id"], "name": pr["name"], "color": pr["color"]}
                        )
                    for it in items:
                        it["playlists"] = pl_map.get(it["id"], [])
                return {"items": items, "total": total}
            finally:
                conn.close()

    def get_drives_summary(self):
        with self._lock:
            conn = self._connect()
            try:
                rows = conn.execute(
                    """
                    SELECT
                        drive_letter,
                        SUM(CASE WHEN item_type IN ('chat', 'local_chat') THEN 1 ELSE 0 END) AS chat_count,
                        SUM(CASE WHEN item_type = 'attachment' THEN 1 ELSE 0 END) AS attachment_count,
                        SUM(CASE WHEN item_type IN ('chat', 'local_chat') AND is_cached = 1 THEN 1 ELSE 0 END) AS cached_count,
                        MAX(drive_available) AS any_available
                    FROM items
                    GROUP BY drive_letter
                    ORDER BY CASE WHEN drive_letter = 'LOCAL' THEN 0 ELSE 1 END, drive_letter ASC
                    """
                ).fetchall()
                return [dict(r) for r in rows]
            finally:
                conn.close()

    def set_display_name(self, chat_id, display_name):
        cleaned = (display_name or "").strip()
        val = cleaned if cleaned else None
        with self._lock:
            conn = self._connect()
            try:
                conn.execute(
                    "UPDATE items SET display_name = ?, updated_at = ? WHERE id = ?",
                    (val, time.time(), chat_id),
                )
                conn.commit()
            finally:
                conn.close()
        return self.get_item(chat_id)

    def set_ai_studio_url(self, chat_id, url):
        cleaned = (url or "").strip()
        with self._lock:
            conn = self._connect()
            try:
                conn.execute(
                    "UPDATE items SET ai_studio_url = ?, updated_at = ? WHERE id = ?",
                    (cleaned, time.time(), chat_id),
                )
                conn.commit()
            finally:
                conn.close()
        return self.get_item(chat_id)

    def delete_item(self, chat_id):
        with self._lock:
            conn = self._connect()
            try:
                conn.execute("DELETE FROM items WHERE id = ?", (chat_id,))
                conn.commit()
            finally:
                conn.close()

    def get_branches(self, chat_id):
        target = self.get_item(chat_id)
        if not target:
            return []
        base_name = strip_branch_prefixes(target["file_name"])
        if not base_name:
            return [target]
        with self._lock:
            conn = self._connect()
            try:
                rows = conn.execute(
                    "SELECT * FROM items WHERE item_type IN ('chat', 'local_chat') ORDER BY COALESCE(NULLIF(last_msg_time, ''), datetime(mtime, 'unixepoch')) DESC"
                ).fetchall()
                matched = []
                for row in rows:
                    r_base = strip_branch_prefixes(row["file_name"])
                    if r_base == base_name or row["parent_chat_id"] == chat_id or row["id"] == target.get("parent_chat_id"):
                        item = self._row_to_item_dict(row)
                        item["is_current"] = item["id"] == chat_id
                        matched.append(item)
                return matched
            finally:
                conn.close()

    def list_playlists(self):
        with self._lock:
            conn = self._connect()
            try:
                rows = conn.execute(
                    """
                    SELECT p.*, COUNT(pi.chat_id) AS item_count
                    FROM playlists p
                    LEFT JOIN playlist_items pi ON pi.playlist_id = p.id
                    GROUP BY p.id
                    ORDER BY p.sort_order ASC, LOWER(p.name) ASC
                    """
                ).fetchall()
                return [dict(r) for r in rows]
            finally:
                conn.close()

    def create_playlist(self, name, color="#6366f1"):
        cleaned = (name or "").strip()
        if not cleaned:
            raise ValueError("Playlist name cannot be empty")
        with self._lock:
            conn = self._connect()
            try:
                cur = conn.execute(
                    "INSERT INTO playlists (name, color, created_at) VALUES (?, ?, ?)",
                    (cleaned, color or "#6366f1", time.time()),
                )
                conn.commit()
                row = conn.execute("SELECT * FROM playlists WHERE id = ?", (cur.lastrowid,)).fetchone()
                d = dict(row)
                d["item_count"] = 0
                return d
            finally:
                conn.close()

    def rename_playlist(self, playlist_id, name, color=None):
        cleaned = (name or "").strip()
        if not cleaned:
            raise ValueError("Playlist name cannot be empty")
        with self._lock:
            conn = self._connect()
            try:
                if color is not None:
                    conn.execute(
                        "UPDATE playlists SET name = ?, color = ? WHERE id = ?",
                        (cleaned, color, int(playlist_id)),
                    )
                else:
                    conn.execute(
                        "UPDATE playlists SET name = ? WHERE id = ?",
                        (cleaned, int(playlist_id)),
                    )
                conn.commit()
            finally:
                conn.close()
        return self.list_playlists()

    def delete_playlist(self, playlist_id):
        with self._lock:
            conn = self._connect()
            try:
                conn.execute("DELETE FROM playlists WHERE id = ?", (int(playlist_id),))
                conn.commit()
            finally:
                conn.close()

    def add_to_playlist(self, playlist_id, chat_id):
        with self._lock:
            conn = self._connect()
            try:
                conn.execute(
                    "INSERT OR IGNORE INTO playlist_items (playlist_id, chat_id, added_at) VALUES (?, ?, ?)",
                    (int(playlist_id), chat_id, time.time()),
                )
                conn.commit()
            finally:
                conn.close()

    def remove_from_playlist(self, playlist_id, chat_id):
        with self._lock:
            conn = self._connect()
            try:
                conn.execute(
                    "DELETE FROM playlist_items WHERE playlist_id = ? AND chat_id = ?",
                    (int(playlist_id), chat_id),
                )
                conn.commit()
            finally:
                conn.close()

    def get_item_playlists(self, chat_id):
        with self._lock:
            conn = self._connect()
            try:
                rows = conn.execute(
                    """
                    SELECT p.* FROM playlists p
                    JOIN playlist_items pi ON pi.playlist_id = p.id
                    WHERE pi.chat_id = ?
                    ORDER BY LOWER(p.name) ASC
                    """,
                    (chat_id,),
                ).fetchall()
                return [dict(r) for r in rows]
            finally:
                conn.close()

    def toggle_pin(self, chat_id, msg_index, preview="", role=""):
        msg_idx = int(msg_index)
        with self._lock:
            conn = self._connect()
            try:
                existing = conn.execute(
                    "SELECT 1 FROM pinned_messages WHERE chat_id = ? AND msg_index = ?",
                    (chat_id, msg_idx),
                ).fetchone()
                if existing:
                    conn.execute(
                        "DELETE FROM pinned_messages WHERE chat_id = ? AND msg_index = ?",
                        (chat_id, msg_idx),
                    )
                    pinned = False
                else:
                    conn.execute(
                        "INSERT INTO pinned_messages (chat_id, msg_index, preview, role, created_at) VALUES (?, ?, ?, ?, ?)",
                        (chat_id, msg_idx, (preview or "")[:240], role or "", time.time()),
                    )
                    pinned = True
                conn.commit()
                return pinned
            finally:
                conn.close()

    def get_pins(self, chat_id):
        with self._lock:
            conn = self._connect()
            try:
                rows = conn.execute(
                    "SELECT msg_index, preview, role, created_at FROM pinned_messages WHERE chat_id = ? ORDER BY msg_index ASC",
                    (chat_id,),
                ).fetchall()
                return [dict(r) for r in rows]
            finally:
                conn.close()

    def toggle_tag(self, chat_id, msg_index, tag, preview="", role="", msg_time=""):
        tag_clean = (tag or "").strip().lower()
        if len(tag_clean) != 1 or tag_clean not in TAG_COLORS:
            raise ValueError("Tag must be a single English letter a-z")
        msg_idx = int(msg_index)
        with self._lock:
            conn = self._connect()
            try:
                existing = conn.execute(
                    "SELECT 1 FROM message_tags WHERE chat_id = ? AND msg_index = ? AND tag = ?",
                    (chat_id, msg_idx, tag_clean),
                ).fetchone()
                if existing:
                    conn.execute(
                        "DELETE FROM message_tags WHERE chat_id = ? AND msg_index = ? AND tag = ?",
                        (chat_id, msg_idx, tag_clean),
                    )
                    active = False
                else:
                    conn.execute(
                        """
                        INSERT INTO message_tags (chat_id, msg_index, tag, preview, role, msg_time, created_at)
                        VALUES (?, ?, ?, ?, ?, ?, ?)
                        """,
                        (chat_id, msg_idx, tag_clean, (preview or "")[:280], role or "", msg_time or "", time.time()),
                    )
                    active = True
                conn.commit()
                return {
                    "active": active,
                    "tag": tag_clean,
                    "color": TAG_COLORS[tag_clean],
                    "chat_tags": self.get_chat_tags(chat_id),
                }
            finally:
                conn.close()

    def get_chat_tags(self, chat_id):
        with self._lock:
            conn = self._connect()
            try:
                rows = conn.execute(
                    "SELECT msg_index, tag, preview, role, msg_time FROM message_tags WHERE chat_id = ? ORDER BY msg_index ASC, tag ASC",
                    (chat_id,),
                ).fetchall()
                by_msg = {}
                counts = {}
                for r in rows:
                    idx = str(r["msg_index"])
                    tag = r["tag"]
                    by_msg.setdefault(idx, []).append({"tag": tag, "color": TAG_COLORS.get(tag, "#94a3b8")})
                    counts[tag] = counts.get(tag, 0) + 1
                return {"by_msg": by_msg, "counts": counts}
            finally:
                conn.close()

    def get_all_tagged_messages(self, tag_filter=None):
        params = []
        where_sql = ""
        if tag_filter and len(tag_filter) == 1 and tag_filter.lower() in TAG_COLORS:
            where_sql = " WHERE t.tag = ?"
            params.append(tag_filter.lower())
        with self._lock:
            conn = self._connect()
            try:
                rows = conn.execute(
                    f"""
                    SELECT
                        t.chat_id, t.msg_index, t.tag, t.preview, t.role, t.msg_time, t.created_at,
                        COALESCE(NULLIF(i.display_name, ''), i.file_name) AS chat_name,
                        i.drive_letter, i.is_cached
                    FROM message_tags t
                    JOIN items i ON i.id = t.chat_id
                    {where_sql}
                    ORDER BY t.created_at DESC
                    """,
                    params,
                ).fetchall()
                items = []
                for r in rows:
                    d = dict(r)
                    d["color"] = TAG_COLORS.get(d["tag"], "#94a3b8")
                    items.append(d)
                count_rows = conn.execute(
                    "SELECT tag, COUNT(*) AS cnt FROM message_tags GROUP BY tag ORDER BY tag ASC"
                ).fetchall()
                counts = [
                    {"tag": r["tag"], "count": r["cnt"], "color": TAG_COLORS.get(r["tag"], "#94a3b8")}
                    for r in count_rows
                ]
                return {"items": items, "counts": counts}
            finally:
                conn.close()

    def get_stats(self):
        with self._lock:
            conn = self._connect()
            try:
                row = conn.execute(
                    """
                    SELECT
                        SUM(CASE WHEN item_type = 'chat' THEN 1 ELSE 0 END) AS drive_chats,
                        SUM(CASE WHEN item_type = 'local_chat' THEN 1 ELSE 0 END) AS local_chats,
                        SUM(CASE WHEN item_type = 'attachment' THEN 1 ELSE 0 END) AS attachments,
                        SUM(CASE WHEN item_type IN ('chat', 'local_chat') AND is_cached = 1 THEN 1 ELSE 0 END) AS cached_chats,
                        SUM(CASE WHEN item_type = 'chat' AND is_cached = 1 AND drive_available = 1 AND (file_size != cached_size OR ABS(mtime - cached_mtime) > 1.0) THEN 1 ELSE 0 END) AS outdated_chats
                    FROM items
                    """
                ).fetchone()
                tag_row = conn.execute("SELECT COUNT(*) AS cnt FROM message_tags").fetchone()
                pl_row = conn.execute("SELECT COUNT(*) AS cnt FROM playlists").fetchone()
                return {
                    "drive_chats": int(row["drive_chats"] or 0),
                    "local_chats": int(row["local_chats"] or 0),
                    "attachments": int(row["attachments"] or 0),
                    "cached_chats": int(row["cached_chats"] or 0),
                    "outdated_chats": int(row["outdated_chats"] or 0),
                    "tagged_messages": int(tag_row["cnt"] or 0),
                    "playlists": int(pl_row["cnt"] or 0),
                }
            finally:
                conn.close()
