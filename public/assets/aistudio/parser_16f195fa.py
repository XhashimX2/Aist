import base64
import datetime
import json
import os

from app.config import classify_file_kind, mime_to_extension


def _safe_int(value):
    try:
        return int(value or 0)
    except (ValueError, TypeError):
        return 0


def _iso_from_mtime(mtime):
    try:
        dt = datetime.datetime.fromtimestamp(float(mtime), tz=datetime.timezone.utc)
        return dt.strftime("%Y-%m-%dT%H:%M:%S.000Z")
    except (ValueError, OSError, TypeError):
        return ""


def _extract_inline_payloads(chunk, chat_id, media_out_dir, counter, extract_media):
    found = []
    candidates = []
    for key in ("inlineImage", "inlineData", "inlineAudio", "inlineVideo", "inlineFile"):
        val = chunk.get(key)
        if isinstance(val, dict) and val.get("data"):
            candidates.append(val)

    parts = chunk.get("parts")
    if isinstance(parts, list):
        for p in parts:
            if not isinstance(p, dict):
                continue
            for key in ("inlineData", "inlineImage"):
                val = p.get(key)
                if isinstance(val, dict) and val.get("data"):
                    candidates.append(val)

    for payload in candidates:
        mime = str(payload.get("mimeType") or "application/octet-stream")
        raw_b64 = payload.get("data")
        if not isinstance(raw_b64, str) or not raw_b64:
            continue
        ext = mime_to_extension(mime)
        idx = counter[0]
        counter[0] += 1
        local_name = f"asset_{idx}{ext}"
        kind = classify_file_kind(local_name, mime)
        size_bytes = 0
        saved = False

        if extract_media and media_out_dir:
            try:
                data_str = raw_b64.split(",", 1)[1] if raw_b64.startswith("data:") and "," in raw_b64 else raw_b64
                binary = base64.b64decode(data_str, validate=False)
                os.makedirs(media_out_dir, exist_ok=True)
                target_path = os.path.join(media_out_dir, local_name)
                with open(target_path, "wb") as f:
                    f.write(binary)
                size_bytes = len(binary)
                saved = True
            except (ValueError, OSError):
                saved = False
        else:
            size_bytes = int(len(raw_b64) * 3 / 4)

        found.append(
            {
                "type": kind,
                "source": "inline",
                "mimeType": mime,
                "name": payload.get("displayName") or payload.get("name") or local_name,
                "localFile": local_name if saved else "",
                "saved": saved,
                "size": size_bytes,
                "url": f"/api/media/{chat_id}/{local_name}" if saved else "",
            }
        )
    return found


def _extract_external_refs(chunk):
    refs = []
    sources = [chunk]
    parts = chunk.get("parts")
    if isinstance(parts, list):
        sources.extend(p for p in parts if isinstance(p, dict))

    for src in sources:
        if isinstance(src.get("youtubeVideo"), dict):
            yt = src["youtubeVideo"]
            vid_id = str(yt.get("id") or "").strip()
            if vid_id:
                refs.append(
                    {
                        "type": "youtube",
                        "source": "youtube",
                        "id": vid_id,
                        "name": yt.get("title") or f"YouTube Video ({vid_id})",
                        "url": f"https://www.youtube.com/watch?v={vid_id}",
                        "thumbnail": f"https://img.youtube.com/vi/{vid_id}/hqdefault.jpg",
                    }
                )

        drive_keys = (
            ("driveDocument", "file"),
            ("driveImage", "image"),
            ("driveAudio", "audio"),
            ("driveVideo", "video"),
            ("driveFile", "file"),
        )
        for key, fallback_kind in drive_keys:
            obj = src.get(key)
            if isinstance(obj, dict):
                doc_id = str(obj.get("id") or "").strip()
                name = str(obj.get("displayName") or obj.get("name") or obj.get("fileName") or key)
                mime = str(obj.get("mimeType") or "")
                kind = classify_file_kind(name, mime) if (mime or "." in name) else fallback_kind
                refs.append(
                    {
                        "type": kind,
                        "source": "drive",
                        "driveKey": key,
                        "id": doc_id,
                        "name": name,
                        "mimeType": mime,
                        "url": f"https://drive.google.com/file/d/{doc_id}/view" if doc_id else "",
                    }
                )

        file_data = src.get("fileData")
        if isinstance(file_data, dict):
            uri = str(file_data.get("fileUri") or "")
            mime = str(file_data.get("mimeType") or "")
            name = str(file_data.get("displayName") or os.path.basename(uri) or "Attached File")
            refs.append(
                {
                    "type": classify_file_kind(name, mime),
                    "source": "uri",
                    "name": name,
                    "mimeType": mime,
                    "url": uri if uri.startswith(("http://", "https://")) else "",
                }
            )

        exec_code = src.get("executableCode")
        if isinstance(exec_code, dict) and exec_code.get("code"):
            refs.append(
                {
                    "type": "tool_code",
                    "source": "tool",
                    "name": "Executable Code",
                    "lang": str(exec_code.get("language") or "python").lower(),
                    "code": str(exec_code.get("code"))[:200000],
                }
            )

        exec_res = src.get("codeExecutionResult")
        if isinstance(exec_res, dict) and exec_res.get("output"):
            outcome = str(exec_res.get("outcome") or "").strip()
            refs.append(
                {
                    "type": "tool_code",
                    "source": "tool",
                    "name": f"Code Output {outcome}".strip(),
                    "lang": "",
                    "code": str(exec_res.get("output"))[:200000],
                }
            )

        for fn_key in ("functionCall", "functionResponse"):
            fn_obj = src.get(fn_key)
            if isinstance(fn_obj, dict) and fn_obj:
                try:
                    dumped = json.dumps(fn_obj, ensure_ascii=False, indent=2)
                except (TypeError, ValueError):
                    dumped = str(fn_obj)
                refs.append(
                    {
                        "type": "tool_code",
                        "source": "tool",
                        "name": fn_key,
                        "lang": "json",
                        "code": dumped[:200000],
                    }
                )
    return refs


def _extract_chunk_text(chunk, is_thought_only=False):
    direct = chunk.get("text")
    if isinstance(direct, str) and direct:
        return direct
    parts = chunk.get("parts")
    if not isinstance(parts, list):
        return ""
    pieces = []
    for p in parts:
        if not isinstance(p, dict):
            continue
        p_text = p.get("text")
        if not isinstance(p_text, str) or not p_text:
            continue
        p_is_thought = bool(p.get("thought"))
        if is_thought_only and p_is_thought:
            pieces.append(p_text)
        elif not is_thought_only and not p_is_thought:
            pieces.append(p_text)
    return "".join(pieces)


def _extract_mixed_model_parts(chunk):
    parts = chunk.get("parts")
    if not isinstance(parts, list):
        return "", ""
    thought_pieces = []
    answer_pieces = []
    for p in parts:
        if not isinstance(p, dict):
            continue
        p_text = p.get("text")
        if not isinstance(p_text, str) or not p_text:
            continue
        if p.get("thought"):
            thought_pieces.append(p_text)
        else:
            answer_pieces.append(p_text)
    return "".join(thought_pieces), "".join(answer_pieces)


def build_search_text(messages):
    parts = []
    for msg in messages:
        txt = msg.get("text")
        if isinstance(txt, str) and txt.strip():
            parts.append(txt.strip())
    return "\n".join(parts).lower()


def _load_raw_json(source_path):
    try:
        with open(source_path, "r", encoding="utf-8-sig") as f:
            return json.load(f)
    except UnicodeDecodeError:
        with open(source_path, "r", encoding="utf-8", errors="replace") as f:
            return json.load(f)


def parse_chat_file(source_path, chat_id, media_out_dir=None, extract_media=True):
    raw = _load_raw_json(source_path)
    if not isinstance(raw, dict):
        raise ValueError("Invalid chat JSON format")

    stat = os.stat(source_path)
    fallback_time = _iso_from_mtime(stat.st_mtime)

    run_settings = raw.get("runSettings") if isinstance(raw.get("runSettings"), dict) else {}
    model_name = str(run_settings.get("model") or "").strip()
    sys_inst_obj = raw.get("systemInstruction")
    system_instruction = ""
    if isinstance(sys_inst_obj, dict) and isinstance(sys_inst_obj.get("text"), str):
        system_instruction = sys_inst_obj["text"]
    elif isinstance(sys_inst_obj, str):
        system_instruction = sys_inst_obj

    clean_run_settings = {
        "model": model_name,
        "temperature": run_settings.get("temperature"),
        "topP": run_settings.get("topP"),
        "topK": run_settings.get("topK"),
        "maxOutputTokens": run_settings.get("maxOutputTokens"),
        "thinkingBudget": run_settings.get("thinkingBudget"),
        "thinkingLevel": run_settings.get("thinkingLevel"),
        "enableCodeExecution": bool(run_settings.get("enableCodeExecution")),
        "enableSearchAsATool": bool(run_settings.get("enableSearchAsATool")),
        "enableBrowseAsATool": bool(run_settings.get("enableBrowseAsATool")),
    }

    chunked_prompt = raw.get("chunkedPrompt") if isinstance(raw.get("chunkedPrompt"), dict) else {}
    raw_chunks = chunked_prompt.get("chunks") if isinstance(chunked_prompt.get("chunks"), list) else []

    messages = []
    media_counter = [0]
    total_tokens = 0
    total_media_count = 0
    timestamps = []
    pending_thought = None
    pending_user_attachments = []
    pending_user_tokens = 0
    pending_user_time = ""

    def flush_pending_thought():
        nonlocal pending_thought
        if pending_thought is not None:
            messages.append(
                {
                    "index": len(messages),
                    "role": "model",
                    "text": "",
                    "thought": pending_thought["thought"],
                    "tokens": pending_thought["tokens"],
                    "thoughtTokens": pending_thought["tokens"],
                    "textTokens": 0,
                    "createTime": pending_thought["createTime"],
                    "finishReason": "",
                    "attachments": pending_thought["attachments"],
                }
            )
            pending_thought = None

    def flush_pending_user_attachments():
        nonlocal pending_user_attachments, pending_user_tokens, pending_user_time
        if pending_user_attachments:
            messages.append(
                {
                    "index": len(messages),
                    "role": "user",
                    "text": "",
                    "thought": "",
                    "tokens": pending_user_tokens,
                    "thoughtTokens": 0,
                    "textTokens": pending_user_tokens,
                    "createTime": pending_user_time,
                    "finishReason": "",
                    "attachments": pending_user_attachments,
                }
            )
            pending_user_attachments = []
            pending_user_tokens = 0
            pending_user_time = ""

    for chunk in raw_chunks:
        if not isinstance(chunk, dict):
            continue
        role = str(chunk.get("role") or "user").lower()
        if role not in ("user", "model"):
            role = "model" if role == "assistant" else "user"

        is_thought = bool(chunk.get("isThought"))
        tokens = _safe_int(chunk.get("tokenCount"))
        create_time = str(chunk.get("createTime") or "").strip()
        finish_reason = str(chunk.get("finishReason") or "").strip()

        total_tokens += tokens
        if create_time:
            timestamps.append(create_time)

        inline_atts = _extract_inline_payloads(chunk, chat_id, media_out_dir, media_counter, extract_media)
        ext_atts = _extract_external_refs(chunk)
        attachments = inline_atts + ext_atts
        total_media_count += len(attachments)

        if role == "model":
            flush_pending_user_attachments()
            if is_thought:
                thought_text = _extract_chunk_text(chunk, is_thought_only=True)
                if not thought_text:
                    thought_text = chunk.get("text") or ""
                if pending_thought is None:
                    pending_thought = {
                        "thought": thought_text,
                        "tokens": tokens,
                        "createTime": create_time,
                        "attachments": list(attachments),
                    }
                else:
                    if thought_text:
                        pending_thought["thought"] = (pending_thought["thought"] + "\n\n" + thought_text).strip()
                    pending_thought["tokens"] += tokens
                    pending_thought["attachments"].extend(attachments)
                    if not pending_thought["createTime"] and create_time:
                        pending_thought["createTime"] = create_time
                continue

            mixed_thought, mixed_answer = _extract_mixed_model_parts(chunk)
            answer_text = chunk.get("text") if isinstance(chunk.get("text"), str) and chunk.get("text") else mixed_answer
            thought_text = mixed_thought if not isinstance(chunk.get("text"), str) else ""

            combined_thought = ""
            thought_tokens = 0
            combined_atts = list(attachments)
            msg_time = create_time

            if pending_thought is not None:
                combined_thought = pending_thought["thought"]
                thought_tokens = pending_thought["tokens"]
                if pending_thought["attachments"]:
                    combined_atts = pending_thought["attachments"] + combined_atts
                if not msg_time and pending_thought["createTime"]:
                    msg_time = pending_thought["createTime"]
                pending_thought = None

            if thought_text:
                combined_thought = (combined_thought + "\n\n" + thought_text).strip() if combined_thought else thought_text

            if not answer_text and not combined_thought and not combined_atts:
                continue

            messages.append(
                {
                    "index": len(messages),
                    "role": "model",
                    "text": answer_text,
                    "thought": combined_thought,
                    "tokens": thought_tokens + tokens,
                    "thoughtTokens": thought_tokens,
                    "textTokens": tokens,
                    "createTime": msg_time,
                    "finishReason": finish_reason,
                    "attachments": combined_atts,
                }
            )
        else:
            flush_pending_thought()
            text = _extract_chunk_text(chunk, is_thought_only=False)
            if attachments and not text.strip():
                pending_user_attachments.extend(attachments)
                pending_user_tokens += tokens
                if not pending_user_time and create_time:
                    pending_user_time = create_time
                continue

            combined_atts = pending_user_attachments + attachments if pending_user_attachments else attachments
            combined_tokens = pending_user_tokens + tokens
            msg_time = pending_user_time or create_time
            pending_user_attachments = []
            pending_user_tokens = 0
            pending_user_time = ""

            if not text and not combined_atts:
                continue

            messages.append(
                {
                    "index": len(messages),
                    "role": "user",
                    "text": text,
                    "thought": "",
                    "tokens": combined_tokens,
                    "thoughtTokens": 0,
                    "textTokens": combined_tokens,
                    "createTime": msg_time,
                    "finishReason": "",
                    "attachments": combined_atts,
                }
            )

    flush_pending_thought()
    flush_pending_user_attachments()

    timestamps_sorted = sorted(t for t in timestamps if t)
    first_msg_time = timestamps_sorted[0] if timestamps_sorted else fallback_time
    last_msg_time = timestamps_sorted[-1] if timestamps_sorted else fallback_time

    chat_data = {
        "id": chat_id,
        "formatVersion": 1,
        "runSettings": clean_run_settings,
        "systemInstruction": system_instruction,
        "totalTokens": total_tokens,
        "messageCount": len(messages),
        "firstMsgTime": first_msg_time,
        "lastMsgTime": last_msg_time,
        "mediaCount": total_media_count,
        "messages": messages,
    }

    meta = {
        "model": model_name,
        "total_tokens": total_tokens,
        "message_count": len(messages),
        "first_msg_time": first_msg_time,
        "last_msg_time": last_msg_time,
        "media_count": total_media_count,
        "search_text": build_search_text(messages),
    }
    return chat_data, meta


def export_chat_to_markdown(chat_data, display_title="Chat Export", include_thoughts=True):
    lines = [f"# {display_title}", ""]
    run_settings = chat_data.get("runSettings") or {}
    if run_settings.get("model"):
        lines.append(f"- **Model:** `{run_settings['model']}`")
    lines.append(f"- **Total Tokens:** {chat_data.get('totalTokens', 0)}")
    lines.append(f"- **Messages:** {len(chat_data.get('messages', []))}")
    if chat_data.get("firstMsgTime"):
        lines.append(f"- **First Message:** `{chat_data['firstMsgTime']}`")
    if chat_data.get("lastMsgTime"):
        lines.append(f"- **Last Message:** `{chat_data['lastMsgTime']}`")
    lines.append("")

    sys_inst = (chat_data.get("systemInstruction") or "").strip()
    if sys_inst:
        lines.extend(["## System Instruction", "", sys_inst, "", "---", ""])

    for idx, msg in enumerate(chat_data.get("messages", []), start=1):
        role_label = "User" if msg.get("role") == "user" else "Model"
        header_parts = [f"## {idx}. {role_label}"]
        meta_bits = []
        if msg.get("createTime"):
            meta_bits.append(msg["createTime"])
        if msg.get("tokens"):
            meta_bits.append(f"{msg['tokens']} tokens")
        if meta_bits:
            header_parts.append(f"({ ' | '.join(meta_bits) })")
        lines.append(" ".join(header_parts))
        lines.append("")

        attachments = msg.get("attachments") or []
        if attachments:
            lines.append("**Attachments:**")
            for att in attachments:
                name = att.get("name") or att.get("type") or "attachment"
                url = att.get("url") or ""
                if url:
                    lines.append(f"- [{name}]({url})")
                else:
                    lines.append(f"- {name}")
            lines.append("")

        if include_thoughts and msg.get("thought"):
            lines.extend(
                [
                    "<details>",
                    "<summary>Thoughts</summary>",
                    "",
                    msg["thought"].strip(),
                    "",
                    "</details>",
                    "",
                ]
            )

        body = (msg.get("text") or "").strip()
        if body:
            lines.extend([body, ""])

        lines.extend(["---", ""])

    return "\n".join(lines).strip() + "\n"
