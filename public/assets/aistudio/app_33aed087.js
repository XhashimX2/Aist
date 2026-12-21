(function () {
  const state = {
    renderedTextHtml: {},
    renderedThoughtHtml: {},
    settings: {},
    fonts: [],
    tagColors: {},
    stats: {},
    drives: [],
    playlists: [],
    scanFolders: [],
    geminiCatalog: { default_model: "gemini-3.5-flash-lite", models: [], thinking_modes: [] },
    geminiUsage: null,
    items: [],
    totalItems: 0,
    listOffset: 0,
    listLimit: 600,
    driveFilter: "ALL",
    cachedFilter: "all",
    playlistFilter: "ALL",
    sortBy: "last_desc",
    searchQuery: "",
    searchInName: true,
    searchInContent: false,
    showAttachments: false,
    activeChatId: null,
    activeChatItem: null,
    activeChatData: null,
    activePins: [],
    activeTags: { by_msg: {}, counts: {} },
    activeMsgIndex: 0,
    editMode: false,
    selectedMsgIndices: new Set(),
    rangeStartIdx: null,
    lightboxZoom: 1,
    autoRefreshTimer: null,
    scrollHideTimer: null,
    searchDebounce: null,
    lazyObserver: null,
    hoveredMsgIndex: null,
  };

  function t(key) {
    const lang = (state.settings && state.settings.language) || "en";
    const dict = window.I18N[lang] || window.I18N.en;
    return dict[key] || window.I18N.en[key] || key;
  }

  function formatNumber(n) {
    return Number(n || 0).toLocaleString("en-US");
  }

  function formatBytes(bytes) {
    const b = Number(bytes || 0);
    if (b < 1024) return b + " B";
    if (b < 1024 * 1024) return (b / 1024).toFixed(1) + " KB";
    if (b < 1024 * 1024 * 1024) return (b / (1024 * 1024)).toFixed(2) + " MB";
    return (b / (1024 * 1024 * 1024)).toFixed(2) + " GB";
  }

  function formatDateTime(val) {
    if (!val && val !== 0) return "";
    let d;
    if (typeof val === "number") {
      d = new Date(val * 1000);
    } else {
      d = new Date(String(val));
    }
    if (isNaN(d.getTime())) return String(val);
    const pad = function (x) {
      return x < 10 ? "0" + x : String(x);
    };
    return (
      d.getFullYear() + "-" + pad(d.getMonth() + 1) + "-" + pad(d.getDate()) +
      " " + pad(d.getHours()) + ":" + pad(d.getMinutes()) + ":" + pad(d.getSeconds())
    );
  }

  function toast(msg) {
    const wrap = document.getElementById("toast-container");
    const el = document.createElement("div");
    el.className = "toast";
    el.textContent = msg;
    wrap.appendChild(el);
    setTimeout(function () {
      el.remove();
    }, 3200);
  }

  async function api(url, opts) {
    const cfg = opts || {};
    const fetchOpts = {
      method: cfg.method || "GET",
      credentials: "same-origin",
      headers: {},
    };
    if (cfg.body !== undefined) {
      fetchOpts.headers["Content-Type"] = "application/json";
      fetchOpts.body = JSON.stringify(cfg.body);
    }
    const resp = await fetch(url, fetchOpts);
    const data = await resp.json().catch(function () {
      return {};
    });
    if (!resp.ok) {
      throw new Error(data.error || "Request failed (" + resp.status + ")");
    }
    return data;
  }

  function applyIcons() {
    const I = window.SVG_ICONS;
    const set = function (id, d, size) {
      const el = document.getElementById(id);
      if (el) {
        const dot = el.querySelector(".dl-dot");
        el.replaceChildren(window.createSvgIcon(d, size || 18));
        if (dot) el.appendChild(dot);
      }
    };
    set("btn-toggle-left", I.sidebarLeft);
    set("btn-toggle-right", I.sidebarRight);
    set("btn-refresh", I.refresh);
    set("btn-search-toggle", I.search);
    set("btn-search-clear", I.close, 15);
    set("btn-tags-hub", I.tag);
    set("btn-downloads", I.download);
    set("btn-new-chat", I.plus);
    set("btn-chat-mode", I.chat);
    set("cm-btn-attach", I.attach, 17);
    set("btn-open-media", I.media);
    set("btn-edit-mode", I.checklist);
    set("btn-export-md", I.file);
    set("btn-chat-fullscreen", I.chatFs);
    set("btn-os-fullscreen", I.fullscreen);
    set("btn-settings", I.settings);
    set("btn-manage-playlists", I.playlist, 16);
    set("btn-scroll-top", I.arrowUp, 18);
    set("btn-scroll-bottom", I.arrowDown, 18);
    set("welcome-icon", I.spark, 44);
    set("lb-zoom-in", I.zoomIn);
    set("lb-zoom-out", I.zoomOut);
    set("lb-reset", I.refresh);
    set("lb-close", I.close);
    const pinIcon = document.getElementById("pinned-section-icon");
    if (pinIcon) pinIcon.replaceChildren(window.createPinOutlineSvg(13));
    const themeBtn = document.getElementById("btn-theme-toggle");
    if (themeBtn) {
      themeBtn.replaceChildren(
        window.createSvgIcon(state.settings.theme === "light" ? I.moon : I.sun, 18)
      );
    }
  }

  function applySettingsToDom() {
    const s = state.settings;
    const isAr = s.language === "ar";
    document.documentElement.lang = isAr ? "ar" : "en";
    document.documentElement.dir = isAr ? "rtl" : "ltr";
    document.documentElement.setAttribute("data-theme", s.theme || "dark");
    document.getElementById("btn-lang-toggle").textContent = isAr ? "EN" : "AR";

    const fontObj = state.fonts.find(function (f) {
      return f.id === s.font_id;
    }) || state.fonts[0];
    if (fontObj) {
      document.documentElement.style.setProperty("--chat-font-family", fontObj.css);
    }
    document.documentElement.style.setProperty("--chat-font-size", (s.font_size || 14) + "px");

    const leftEl = document.getElementById("sidebar-left");
    const rightEl = document.getElementById("sidebar-right");
    leftEl.classList.toggle("collapsed", s.show_sidebar_left === false);
    rightEl.classList.toggle("collapsed", s.show_sidebar_right === false);
    document.body.classList.toggle(
      "expanded-reader",
      s.show_sidebar_left === false || s.show_sidebar_right === false
    );

    state.showAttachments = !!s.show_attachments_in_list;
    document.getElementById("chk-show-attachments").checked = state.showAttachments;

    document.querySelectorAll("[data-i18n]").forEach(function (el) {
      el.textContent = t(el.getAttribute("data-i18n"));
    });
    document.querySelectorAll("[data-i18n-title]").forEach(function (el) {
      el.title = t(el.getAttribute("data-i18n-title"));
    });
    document.querySelectorAll("[data-i18n-placeholder]").forEach(function (el) {
      el.placeholder = t(el.getAttribute("data-i18n-placeholder"));
    });

    applyIcons();
    renderDriveDropdown();
    renderSortDropdown();
    renderCacheDropdown();
    renderPlaylistDropdown();
    setupAutoRefresh();
  }

  function setupAutoRefresh() {
    if (state.autoRefreshTimer) {
      clearInterval(state.autoRefreshTimer);
      state.autoRefreshTimer = null;
    }
    if (state.settings.auto_refresh) {
      const ms = Math.max(10, Number(state.settings.auto_refresh_interval_sec || 30)) * 1000;
      state.autoRefreshTimer = setInterval(function () {
        runScan(true);
      }, ms);
    }
  }

  function renderDriveDropdown() {
    const sel = document.getElementById("filter-drive");
    const prev = state.driveFilter;
    sel.replaceChildren();
    const allOpt = document.createElement("option");
    allOpt.value = "ALL";
    allOpt.textContent = t("allDrives");
    sel.appendChild(allOpt);
    for (const d of state.drives) {
      const opt = document.createElement("option");
      opt.value = d.drive_letter;
      if (d.drive_letter === "LOCAL") {
        opt.textContent = t("localDrive") + " (" + d.chat_count + ")";
      } else {
        const offline = d.any_available ? "" : " [" + t("offlineDrive") + "]";
        opt.textContent = d.drive_letter + ": (" + d.chat_count + ")" + offline;
      }
      sel.appendChild(opt);
    }
    const exists = Array.from(sel.options).some(function (o) {
      return o.value === prev;
    });
    sel.value = exists ? prev : "ALL";
    state.driveFilter = sel.value;
  }

  function renderSortDropdown() {
    const sel = document.getElementById("filter-sort");
    sel.replaceChildren();
    const opts = [
      ["last_desc", t("sortLastDesc")],
      ["last_asc", t("sortLastAsc")],
      ["first_desc", t("sortFirstDesc")],
      ["first_asc", t("sortFirstAsc")],
      ["name_asc", t("sortNameAsc")],
    ];
    for (const pair of opts) {
      const o = document.createElement("option");
      o.value = pair[0];
      o.textContent = pair[1];
      sel.appendChild(o);
    }
    sel.value = state.sortBy;
  }

  function renderCacheDropdown() {
    const sel = document.getElementById("filter-cached");
    sel.replaceChildren();
    const opts = [
      ["all", t("allCacheStates")],
      ["cached", t("cachedOnly")],
      ["uncached", t("uncachedOnly")],
    ];
    for (const pair of opts) {
      const o = document.createElement("option");
      o.value = pair[0];
      o.textContent = pair[1];
      sel.appendChild(o);
    }
    sel.value = state.cachedFilter;
  }

  function renderPlaylistDropdown() {
    const sel = document.getElementById("filter-playlist");
    const prev = state.playlistFilter;
    sel.replaceChildren();
    const allOpt = document.createElement("option");
    allOpt.value = "ALL";
    allOpt.textContent = t("allPlaylists");
    sel.appendChild(allOpt);
    for (const p of state.playlists) {
      const o = document.createElement("option");
      o.value = String(p.id);
      o.textContent = p.name + " (" + (p.item_count || 0) + ")";
      sel.appendChild(o);
    }
    const exists = Array.from(sel.options).some(function (o) {
      return o.value === String(prev);
    });
    sel.value = exists ? String(prev) : "ALL";
    state.playlistFilter = sel.value;
  }

  async function updateSettings(patch) {
    const prevRenderSettings =
      (patch.show_thoughts !== undefined && patch.show_thoughts !== state.settings.show_thoughts) ||
      (patch.auto_expand_thoughts !== undefined && patch.auto_expand_thoughts !== state.settings.auto_expand_thoughts) ||
      (patch.smart_collapse_code !== undefined && patch.smart_collapse_code !== state.settings.smart_collapse_code) ||
      (patch.language !== undefined && patch.language !== state.settings.language);
    const prevShowAtt = state.settings.show_attachments_in_list;
    const res = await api("/api/settings", { method: "POST", body: patch });
    state.settings = res.settings;
    state.scanFolders = res.scan_folders || state.scanFolders;
    applySettingsToDom();
    if (patch.default_sort) {
      state.sortBy = patch.default_sort;
      renderSortDropdown();
      reloadList(false);
    }
    if (patch.show_attachments_in_list !== undefined && patch.show_attachments_in_list !== prevShowAtt) {
      reloadList(false);
    }
    if (prevRenderSettings && state.activeChatData) {
      renderActiveChat();
    }
  }

  async function runScan(silent) {
    const btn = document.getElementById("btn-refresh");
    if (!silent) btn.style.opacity = "0.5";
    try {
      const res = await api("/api/scan", { method: "POST", body: {} });
      state.stats = res.stats || state.stats;
      state.drives = res.drives || state.drives;
      state.scanFolders = res.scan_folders || state.scanFolders;
      renderDriveDropdown();
      await reloadList(false);
      if (!silent) {
        const sc = res.scan || {};
        toast(t("scanDone") + ": +" + (sc.added || 0) + " / ~" + (sc.updated || 0) + " (" + (sc.total_seen || 0) + ")");
      }
    } catch (e) {
      if (!silent) toast(e.message || "Scan error");
    } finally {
      if (!silent) btn.style.opacity = "";
    }
  }

  async function refreshPlaylistsOnly() {
    const res = await api("/api/playlists");
    state.playlists = res.playlists || [];
    renderPlaylistDropdown();
    reloadList(false);
  }

  async function reloadList(append) {
    if (!append) state.listOffset = 0;
    const params = new URLSearchParams({
      drive: state.driveFilter,
      include_attachments: state.showAttachments ? "1" : "0",
      cached_filter: state.cachedFilter,
      playlist_id: state.playlistFilter,
      q: state.searchQuery,
      search_in_name: state.searchInName ? "1" : "0",
      search_in_content: state.searchInContent ? "1" : "0",
      sort_by: state.sortBy,
      limit: String(state.listLimit),
      offset: String(state.listOffset),
    });
    const res = await api("/api/items?" + params.toString());
    if (append) {
      state.items = state.items.concat(res.items || []);
    } else {
      state.items = res.items || [];
    }
    state.totalItems = res.total || 0;
    renderChatList();
    const sStat = document.getElementById("search-status");
    if (state.searchQuery.trim()) {
      sStat.textContent = formatNumber(state.totalItems) + " matches";
    } else {
      sStat.textContent = "";
    }
  }

  function showTooltipForItem(item, evt) {
    const tip = document.getElementById("chat-tooltip");
    const lines = [
      ["File", item.file_name],
      ["Drive", item.drive_letter + (item.drive_available ? "" : " (" + t("offlineDrive") + ")")],
      ["Type", item.item_type],
      ["Size", formatBytes(item.file_size)],
      ["Modified", formatDateTime(item.mtime)],
      ["Cached", item.is_cached ? "Yes (" + item.origin_type + ")" : "No"],
    ];
    if (item.model) lines.push(["Model", item.model]);
    if (item.total_tokens) lines.push(["Tokens", formatNumber(item.total_tokens)]);
    if (item.message_count) lines.push(["Messages", String(item.message_count)]);
    if (item.first_msg_time) lines.push(["First Msg", formatDateTime(item.first_msg_time)]);
    if (item.last_msg_time) lines.push(["Last Msg", formatDateTime(item.last_msg_time)]);
    if (item.playlists && item.playlists.length) {
      lines.push(["Playlists", item.playlists.map(function (p) { return p.name; }).join(", ")]);
    }
    if (item.ai_studio_url) lines.push(["URL", item.ai_studio_url]);
    if (item.needs_update) lines.push(["Status", t("outdated")]);

    tip.replaceChildren();
    const title = document.createElement("div");
    title.className = "tooltip-title";
    title.textContent = item.effective_name || item.file_name;
    tip.appendChild(title);
    const grid = document.createElement("div");
    grid.className = "tooltip-grid";
    for (const pair of lines) {
      const k = document.createElement("div");
      k.className = "tooltip-k";
      k.textContent = pair[0];
      const v = document.createElement("div");
      v.className = "tooltip-v";
      v.textContent = pair[1];
      grid.appendChild(k);
      grid.appendChild(v);
    }
    tip.appendChild(grid);
    tip.classList.remove("hidden");
    positionFloatingBox(tip, evt.clientX + 14, evt.clientY + 14);
  }

  function hideTooltip() {
    document.getElementById("chat-tooltip").classList.add("hidden");
  }

  function positionFloatingBox(el, x, y) {
    const pad = 10;
    const rect = el.getBoundingClientRect();
    let left = x;
    let top = y;
    if (left + rect.width > window.innerWidth - pad) {
      left = Math.max(pad, window.innerWidth - rect.width - pad);
    }
    if (top + rect.height > window.innerHeight - pad) {
      top = Math.max(pad, window.innerHeight - rect.height - pad);
    }
    el.style.left = left + "px";
    el.style.top = top + "px";
  }

  function renderChatList() {
    const listEl = document.getElementById("chat-list");
    listEl.replaceChildren();
    document.getElementById("list-summary-text").textContent = formatNumber(state.totalItems);

    if (!state.items.length) {
      const empty = document.createElement("div");
      empty.className = "list-empty";
      empty.textContent = t("noItems");
      listEl.appendChild(empty);
      document.getElementById("chat-list-footer").classList.add("hidden");
      return;
    }

    const frag = document.createDocumentFragment();
    for (const item of state.items) {
      const btn = document.createElement("button");
      btn.type = "button";
      const cls = ["chat-item"];
      if (item.is_cached) cls.push("cached");
      if (item.item_type === "local_chat") cls.push("local-item");
      if (item.id === state.activeChatId) cls.push("active");
      btn.className = cls.join(" ");

      const nameEl = document.createElement("span");
      nameEl.className = "chat-item-name";
      nameEl.dir = window.detectBlockDir(item.effective_name || item.file_name);
      nameEl.textContent = item.effective_name || item.file_name;
      btn.appendChild(nameEl);

      if (item.needs_update) {
        const dot = document.createElement("span");
        dot.className = "chat-item-dot";
        dot.title = t("outdated");
        btn.appendChild(dot);
      }

      btn.addEventListener("click", function () {
        if (item.item_type === "attachment") {
          handleAttachmentItemClick(item);
        } else {
          openChat(item.id);
        }
      });
      btn.addEventListener("mouseenter", function (e) {
        showTooltipForItem(item, e);
      });
      btn.addEventListener("mousemove", function (e) {
        const tip = document.getElementById("chat-tooltip");
        if (!tip.classList.contains("hidden")) {
          positionFloatingBox(tip, e.clientX + 14, e.clientY + 14);
        }
      });
      btn.addEventListener("mouseleave", hideTooltip);
      btn.addEventListener("contextmenu", function (e) {
        e.preventDefault();
        hideTooltip();
        openChatContextMenu(item, e.clientX, e.clientY);
      });
      frag.appendChild(btn);
    }
    listEl.appendChild(frag);

    const footer = document.getElementById("chat-list-footer");
    footer.classList.toggle("hidden", state.items.length >= state.totalItems);
  }

  function handleAttachmentItemClick(item) {
    const nm = (item.file_name || "").toLowerCase();
    const isImg = /\.(png|jpe?g|gif|webp|bmp|svg|avif)$/.test(nm);
    if (isImg) {
      openLightbox("/api/attachment/" + encodeURIComponent(item.id) + "/raw", item.effective_name || item.file_name);
    } else {
      window.Modals.openFileReader(appApi, item.id);
    }
  }

  async function prepareServerMarkdown(chat) {
    state.renderedTextHtml = {};
    state.renderedThoughtHtml = {};
    const msgs = (chat && chat.messages) || [];
    if (!msgs.length) return;
    const payload = [];
    const mapping = [];
    for (let i = 0; i < msgs.length; i++) {
      const m = msgs[i];
      const idx = Number(m.index !== undefined ? m.index : i);
      if (m.text && m.text.trim()) {
        mapping.push({ kind: "text", idx: idx });
        payload.push(m.text);
      }
      if (m.thought && m.thought.trim()) {
        mapping.push({ kind: "thought", idx: idx });
        payload.push(m.thought);
      }
    }
    if (!payload.length) return;
    try {
      const res = await api("/api/render_markdown", {
        method: "POST",
        body: { texts: payload },
      });
      if (res && Array.isArray(res.html)) {
        for (let k = 0; k < mapping.length; k++) {
          const slot = mapping[k];
          if (slot.kind === "text") state.renderedTextHtml[slot.idx] = res.html[k];
          else state.renderedThoughtHtml[slot.idx] = res.html[k];
        }
      }
    } catch (_) {
      state.renderedTextHtml = {};
      state.renderedThoughtHtml = {};
    }
  }

  async function openChat(chatId, jumpIdx) {
    state.activeChatId = chatId;
    state.editMode = false;
    state.selectedMsgIndices.clear();
    state.rangeStartIdx = null;
    updateEditBar();
    renderChatList();

    document.getElementById("reader-welcome").classList.add("hidden");
    document.getElementById("reader-content").classList.add("hidden");
    document.getElementById("reader-loading").classList.remove("hidden");
    document.getElementById("reader-banner").classList.add("hidden");

    try {
      const res = await api("/api/chats/" + encodeURIComponent(chatId));
      state.activeChatItem = res.item;
      state.activeChatData = res.chat;
      state.activePins = res.pins || [];
      state.activeTags = res.tags || { by_msg: {}, counts: {} };
      state.activeMsgIndex = 0;

      document.getElementById("btn-open-media").disabled = false;
      document.getElementById("btn-edit-mode").disabled = false;
      document.getElementById("btn-export-md").disabled = false;
      setTitleBarText(res.item.effective_name || res.item.file_name);

      await prepareServerMarkdown(res.chat);
      renderActiveChat();
      if (window.ChatMode) window.ChatMode.onExternalChatOpened();
      const idxItem = state.items.find(function (x) {
        return x.id === chatId;
      });
      if (idxItem) {
        idxItem.is_cached = 1;
        idxItem.needs_update = false;
        idxItem.total_tokens = res.item.total_tokens;
        idxItem.message_count = res.item.message_count;
        renderChatList();
      }
      if (typeof jumpIdx === "number" && jumpIdx >= 0) {
        setTimeout(function () {
          jumpToMessage(jumpIdx);
        }, 60);
      } else {
        document.getElementById("reader-scroll").scrollTop = 0;
      }
    } catch (e) {
      toast(e.message || "Failed to load chat");
      document.getElementById("reader-welcome").classList.remove("hidden");
    } finally {
      document.getElementById("reader-loading").classList.add("hidden");
    }
  }

  async function extractMediaForActiveChat() {
    if (!state.activeChatId) return;
    toast("Extracting inline media...");
    try {
      const res = await api("/api/chats/" + encodeURIComponent(state.activeChatId) + "/extract_media", {
        method: "POST",
        body: {},
      });
      state.activeChatItem = res.item;
      state.activeChatData = res.chat;
      await prepareServerMarkdown(res.chat);
      renderActiveChat();
    } catch (e) {
      toast(e.message || "Media extraction failed");
    }
  }

  function setTitleBarText(txt) {
    const span = document.getElementById("chat-title-text");
    span.textContent = txt || "AI Studio Local Reader";
    span.dir = window.detectBlockDir(txt || "");
  }

  function setupLazyObserverIfNeeded(hasUnsaved) {
    if (state.lazyObserver) {
      state.lazyObserver.disconnect();
      state.lazyObserver = null;
    }
    if (hasUnsaved && state.settings.attachment_load_mode === "lazy_scroll") {
      let fired = false;
      state.lazyObserver = new IntersectionObserver(
        function (entries) {
          if (fired) return;
          for (const en of entries) {
            if (en.isIntersecting) {
              fired = true;
              state.lazyObserver.disconnect();
              extractMediaForActiveChat();
              break;
            }
          }
        },
        { root: document.getElementById("reader-scroll"), threshold: 0.1 }
      );
    }
  }

  function buildAttachmentElement(att) {
    if (att.type === "image" && att.url) {
      const wrap = document.createElement("div");
      wrap.className = "att-image-card";
      const img = document.createElement("img");
      img.src = att.url;
      img.alt = att.name || "image";
      img.loading = "lazy";
      wrap.appendChild(img);
      wrap.addEventListener("click", function () {
        openLightbox(att.url, att.name || "Image");
      });
      return wrap;
    }
    if (att.source === "inline" && !att.saved) {
      const chip = document.createElement("button");
      chip.type = "button";
      chip.className = "att-chip lazy-inline-trigger";
      chip.appendChild(window.createSvgIcon(window.SVG_ICONS.media, 16));
      const sp = document.createElement("span");
      sp.className = "att-chip-name";
      sp.textContent = (att.name || att.type) + " — Click to load";
      chip.appendChild(sp);
      chip.addEventListener("click", function () {
        extractMediaForActiveChat();
      });
      return chip;
    }
    if (att.type === "audio" && att.url) {
      const box = document.createElement("div");
      box.className = "att-audio-box";
      const lbl = document.createElement("span");
      lbl.className = "muted-text";
      lbl.textContent = att.name || "Audio";
      const audio = document.createElement("audio");
      audio.controls = true;
      audio.src = att.url;
      box.appendChild(lbl);
      box.appendChild(audio);
      return box;
    }
    if (att.type === "video" && att.url) {
      const box = document.createElement("div");
      box.className = "att-video-box";
      const video = document.createElement("video");
      video.controls = true;
      video.src = att.url;
      box.appendChild(video);
      return box;
    }
    if (att.type === "tool_code" && att.code) {
      const box = document.createElement("div");
      box.className = "aifr-code-container";
      box.style.width = "100%";
      box.dir = "ltr";
      const hdr = document.createElement("div");
      hdr.className = "aifr-code-header";
      const title = document.createElement("span");
      title.className = "aifr-code-title";
      title.textContent = att.name || "Code";
      const actions = document.createElement("div");
      actions.className = "aifr-code-actions";
      const copyBtn = document.createElement("button");
      copyBtn.type = "button";
      copyBtn.className = "icon-btn small";
      copyBtn.title = "Copy";
      copyBtn.appendChild(window.createSvgIcon(window.SVG_ICONS.copy, 16));
      copyBtn.addEventListener("click", function (ev) {
        ev.stopPropagation();
        window.copyTextSafe(att.code).then(function () {
          toast(t("copied"));
        });
      });
      const pre = document.createElement("pre");
      pre.className = "aifr-code-pre";
      pre.style.display = "none";
      pre.textContent = att.code;
      hdr.addEventListener("click", function () {
        pre.style.display = pre.style.display === "none" ? "block" : "none";
      });
      actions.appendChild(copyBtn);
      hdr.appendChild(title);
      hdr.appendChild(actions);
      box.appendChild(hdr);
      box.appendChild(pre);
      return box;
    }
    const chip = document.createElement("button");
    chip.type = "button";
    chip.className = "att-chip";
    chip.appendChild(window.createSvgIcon(att.type === "youtube" ? window.SVG_ICONS.video : window.SVG_ICONS.file, 16));
    const nm = document.createElement("span");
    nm.className = "att-chip-name";
    if (att.type === "youtube") {
      nm.textContent = t("youtubeVideo") + ": " + (att.id || att.name);
    } else if (att.source === "drive") {
      nm.textContent = (att.name || att.driveKey || "Drive File") + (att.id ? " (" + att.id.slice(0, 8) + "...)" : "");
    } else {
      nm.textContent = att.name || att.type;
    }
    chip.appendChild(nm);
    if (att.url) {
      chip.title = att.url;
      chip.addEventListener("click", function () {
        openExternalUrl(att.url);
      });
    } else {
      chip.title = t("driveIdOnly");
    }
    return chip;
  }

  function renderActiveChat() {
    const contentEl = document.getElementById("reader-content");
    const chat = state.activeChatData;
    const item = state.activeChatItem;
    if (!chat || !item) return;

    const messages = chat.messages || [];
    const hasUnsavedInline = messages.some(function (m) {
      return (m.attachments || []).some(function (a) {
        return a.source === "inline" && !a.saved;
      });
    });

    const banner = document.getElementById("reader-banner");
    const bannerTxt = document.getElementById("reader-banner-text");
    const bannerAct = document.getElementById("reader-banner-actions");
    bannerAct.replaceChildren();
    if (hasUnsavedInline) {
      bannerTxt.textContent = t("mediaLazyHint");
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "btn-secondary small";
      btn.textContent = t("loadMediaBtn");
      btn.addEventListener("click", extractMediaForActiveChat);
      bannerAct.appendChild(btn);
      banner.classList.remove("hidden");
    } else if (!item.drive_available && item.item_type !== "local_chat") {
      bannerTxt.textContent = t("offlineDrive") + " (" + item.drive_letter + ":) — Reading from local cache.";
      banner.classList.remove("hidden");
    } else {
      banner.classList.add("hidden");
    }

    setupLazyObserverIfNeeded(hasUnsavedInline);
    contentEl.replaceChildren();

    const metaBar = document.createElement("div");
    metaBar.className = "chat-meta-header";
    const metaItems = [];
    if (chat.runSettings && chat.runSettings.model) metaItems.push(chat.runSettings.model);
    metaItems.push(formatNumber(chat.totalTokens || 0) + " " + t("tokens"));
    metaItems.push(messages.length + " " + t("messages"));
    if (chat.firstMsgTime) metaItems.push("Start: " + formatDateTime(chat.firstMsgTime));
    if (chat.lastMsgTime) metaItems.push("Last: " + formatDateTime(chat.lastMsgTime));
    metaItems.push(item.drive_letter + (item.origin_type === "seed" ? " (mirror)" : ""));
    for (const mi of metaItems) {
      const sp = document.createElement("span");
      sp.textContent = mi;
      metaBar.appendChild(sp);
    }
    contentEl.appendChild(metaBar);

    if (chat.systemInstruction && chat.systemInstruction.trim()) {
      const box = document.createElement("div");
      box.className = "sys-inst-box";
      const hdr = document.createElement("div");
      hdr.className = "sys-inst-header";
      hdr.textContent = t("systemInstruction");
      const body = document.createElement("div");
      body.className = "sys-inst-body hidden";
      body.dir = window.detectBlockDir(chat.systemInstruction);
      body.textContent = chat.systemInstruction;
      hdr.addEventListener("click", function () {
        body.classList.toggle("hidden");
      });
      box.appendChild(hdr);
      box.appendChild(body);
      contentEl.appendChild(box);
    }

    const mdOpts = {
      smartCollapseCode: state.settings.smart_collapse_code !== false,
    };

    const frag = document.createDocumentFragment();
    for (let i = 0; i < messages.length; i++) {
      const msg = messages[i];
      const msgIdx = Number(msg.index !== undefined ? msg.index : i);
      const card = document.createElement("article");
      card.className = "msg-card role-" + msg.role;
      card.dataset.msgIndex = String(msgIdx);
      if (state.editMode && state.selectedMsgIndices.has(msgIdx)) {
        card.classList.add("selected-for-delete");
      }

      const header = document.createElement("div");
      header.className = "msg-header";
      const hStart = document.createElement("div");
      hStart.className = "msg-header-start";

      if (state.editMode) {
        const cb = document.createElement("input");
        cb.type = "checkbox";
        cb.className = "msg-select-checkbox";
        cb.checked = state.selectedMsgIndices.has(msgIdx);
        cb.addEventListener("change", function () {
          if (cb.checked) state.selectedMsgIndices.add(msgIdx);
          else state.selectedMsgIndices.delete(msgIdx);
          card.classList.toggle("selected-for-delete", cb.checked);
          updateEditBar();
          renderIndex();
        });
        hStart.appendChild(cb);
      }

      const roleLbl = document.createElement("span");
      roleLbl.className = "msg-role-label";
      roleLbl.textContent = msg.role === "user" ? t("userRole") : t("modelRole");
      hStart.appendChild(roleLbl);

      const numSpan = document.createElement("span");
      numSpan.className = "msg-meta-item";
      numSpan.textContent = "#" + (msgIdx + 1);
      hStart.appendChild(numSpan);

      if (msg.createTime) {
        const timeSpan = document.createElement("span");
        timeSpan.className = "msg-meta-item";
        timeSpan.textContent = formatDateTime(msg.createTime);
        hStart.appendChild(timeSpan);
      }

      if (msg.modelUsed) {
        const mdlSpan = document.createElement("span");
        mdlSpan.className = "msg-meta-badge";
        mdlSpan.textContent = msg.modelUsed;
        hStart.appendChild(mdlSpan);
      }

      if (msg.tokens) {
        const tokSpan = document.createElement("span");
        tokSpan.className = "msg-meta-item";
        tokSpan.textContent = formatNumber(msg.tokens) + " " + t("tokens");
        hStart.appendChild(tokSpan);
      }

      if (msg.role === "model" && msg.usage) {
        const bits = [];
        if (msg.inputTokens) bits.push("In:" + formatNumber(msg.inputTokens));
        if (msg.thoughtTokens) bits.push("Think:" + formatNumber(msg.thoughtTokens));
        if (msg.textTokens) bits.push("Out:" + formatNumber(msg.textTokens));
        if (msg.cachedTokens) bits.push("Cache:" + formatNumber(msg.cachedTokens));
        if (bits.length) {
          const dSpan = document.createElement("span");
          dSpan.className = "msg-meta-item";
          dSpan.textContent = bits.join(" • ");
          hStart.appendChild(dSpan);
        }
      }

      if (msg.latencyMs) {
        const latSpan = document.createElement("span");
        latSpan.className = "msg-meta-item";
        latSpan.textContent = (Number(msg.latencyMs) / 1000).toFixed(2) + "s";
        hStart.appendChild(latSpan);
      }

      if (msg.finishReason && msg.finishReason !== "STOP") {
        const frSpan = document.createElement("span");
        frSpan.className = "msg-meta-badge";
        frSpan.textContent = msg.finishReason;
        hStart.appendChild(frSpan);
      }

      if (msg.hiddenContextApplied) {
        const hcBadge = document.createElement("span");
        hcBadge.className = "msg-meta-badge";
        hcBadge.textContent = t("cmBtnHiddenMeta");
        hcBadge.title = msg.hiddenContextText || "";
        hStart.appendChild(hcBadge);
      }

      const tagsWrap = document.createElement("span");
      tagsWrap.className = "msg-tags-wrap";
      tagsWrap.dataset.tagsFor = String(msgIdx);
      const msgTags = (state.activeTags.by_msg && state.activeTags.by_msg[String(msgIdx)]) || [];
      for (const tg of msgTags) {
        const b = document.createElement("span");
        b.className = "tag-badge";
        b.style.background = tg.color;
        b.textContent = tg.tag.toUpperCase();
        b.title = "Click to remove tag";
        b.addEventListener("click", function (ev) {
          ev.stopPropagation();
          toggleMessageTag(msgIdx, tg.tag);
        });
        tagsWrap.appendChild(b);
      }
      hStart.appendChild(tagsWrap);

      const hActions = document.createElement("div");
      hActions.className = "msg-header-actions";
      const copyBtn = document.createElement("button");
      copyBtn.type = "button";
      copyBtn.className = "icon-btn small";
      copyBtn.title = t("copyContent");
      copyBtn.appendChild(window.createSvgIcon(window.SVG_ICONS.copy, 15));
      copyBtn.addEventListener("click", function (ev) {
        ev.stopPropagation();
        window.copyTextSafe(msg.text || msg.thought || "").then(function () {
          toast(t("copied"));
        });
      });
      const moreBtn = document.createElement("button");
      moreBtn.type = "button";
      moreBtn.className = "icon-btn small";
      moreBtn.appendChild(window.createSvgIcon(window.SVG_ICONS.more, 16));
      moreBtn.addEventListener("click", function (ev) {
        ev.stopPropagation();
        const r = moreBtn.getBoundingClientRect();
        openMessageContextMenu(msg, r.left, r.bottom + 4);
      });
      hActions.appendChild(copyBtn);
      hActions.appendChild(moreBtn);

      header.appendChild(hStart);
      header.appendChild(hActions);
      card.appendChild(header);

      if (msg.attachments && msg.attachments.length) {
        const attWrap = document.createElement("div");
        attWrap.className = "msg-attachments";
        for (const att of msg.attachments) {
          const attEl = buildAttachmentElement(att);
          if (state.lazyObserver && attEl.classList.contains("lazy-inline-trigger")) {
            state.lazyObserver.observe(attEl);
          }
          attWrap.appendChild(attEl);
        }
        card.appendChild(attWrap);
      }

      if (state.settings.show_thoughts && msg.thought && msg.thought.trim()) {
        card.appendChild(
          window.createThoughtPanelElement(
            msg.thought,
            t("thoughts"),
            !!state.settings.auto_expand_thoughts,
            mdOpts,
            state.renderedThoughtHtml[msgIdx] || ""
          )
        );
      }

      if (msg.text && msg.text.trim()) {
        const bodyDiv = document.createElement("div");
        bodyDiv.className = "md-body";
        const preHtml = state.renderedTextHtml[msgIdx];
        if (preHtml) {
          bodyDiv.innerHTML = preHtml;
          window.hydrateServerMarkdown(bodyDiv, mdOpts);
        } else {
          window.renderMarkdownBlocks(bodyDiv, msg.text, mdOpts);
        }
        card.appendChild(bodyDiv);
      }

      if (
        (msg.grounding && ((msg.grounding.queries && msg.grounding.queries.length) || (msg.grounding.sources && msg.grounding.sources.length))) ||
        (msg.urlContext && msg.urlContext.length)
      ) {
        const srcBox = document.createElement("div");
        srcBox.className = "msg-sources-box";
        if (msg.grounding && msg.grounding.queries && msg.grounding.queries.length) {
          const qLine = document.createElement("div");
          qLine.className = "muted-text";
          qLine.textContent = t("cmSearchQueries") + ": " + msg.grounding.queries.join(" • ");
          srcBox.appendChild(qLine);
        }
        if (msg.grounding && msg.grounding.sources && msg.grounding.sources.length) {
          const sTitle = document.createElement("div");
          sTitle.className = "msg-sources-title";
          sTitle.textContent = t("cmSources");
          srcBox.appendChild(sTitle);
          const links = document.createElement("div");
          links.className = "msg-sources-links";
          for (const src of msg.grounding.sources) {
            const chip = document.createElement("button");
            chip.type = "button";
            chip.className = "msg-source-chip";
            chip.textContent = src.title || src.uri;
            chip.title = src.uri;
            chip.addEventListener("click", function (ev) {
              ev.stopPropagation();
              openExternalUrl(src.uri);
            });
            links.appendChild(chip);
          }
          srcBox.appendChild(links);
        }
        if (msg.urlContext && msg.urlContext.length) {
          const uTitle = document.createElement("div");
          uTitle.className = "msg-sources-title";
          uTitle.textContent = t("cmUrlContext");
          srcBox.appendChild(uTitle);
          const uLinks = document.createElement("div");
          uLinks.className = "msg-sources-links";
          for (const u of msg.urlContext) {
            const chip = document.createElement("button");
            chip.type = "button";
            chip.className = "msg-source-chip";
            const st = String(u.status || "").replace(/^URL_RETRIEVAL_STATUS_/, "");
            chip.textContent = (st ? "[" + st + "] " : "") + u.url;
            chip.title = u.url;
            chip.addEventListener("click", function (ev) {
              ev.stopPropagation();
              openExternalUrl(u.url);
            });
            uLinks.appendChild(chip);
          }
          srcBox.appendChild(uLinks);
        }
        card.appendChild(srcBox);
      }

      card.addEventListener("mouseenter", function () {
        state.hoveredMsgIndex = msgIdx;
      });
      card.addEventListener("click", function () {
        setActiveMsgIndex(msgIdx);
      });
      card.addEventListener("contextmenu", function (ev) {
        const selText = window.getSelection ? window.getSelection().toString() : "";
        if (selText && selText.length > 0) return;
        ev.preventDefault();
        setActiveMsgIndex(msgIdx);
        openMessageContextMenu(msg, ev.clientX, ev.clientY);
      });

      frag.appendChild(card);
    }

    contentEl.appendChild(frag);
    contentEl.classList.remove("hidden");
    renderIndex();
  }

  function updateMessageTagDom(msgIdx) {
    const wrap = document.querySelector('.msg-tags-wrap[data-tags-for="' + msgIdx + '"]');
    if (!wrap) return;
    wrap.replaceChildren();
    const list = (state.activeTags.by_msg && state.activeTags.by_msg[String(msgIdx)]) || [];
    for (const tg of list) {
      const b = document.createElement("span");
      b.className = "tag-badge";
      b.style.background = tg.color;
      b.textContent = tg.tag.toUpperCase();
      b.addEventListener("click", function (ev) {
        ev.stopPropagation();
        toggleMessageTag(msgIdx, tg.tag);
      });
      wrap.appendChild(b);
    }
  }

  function setActiveMsgIndex(msgIdx) {
    state.activeMsgIndex = msgIdx;
    document.querySelectorAll(".msg-card.active-nav").forEach(function (el) {
      el.classList.remove("active-nav");
    });
    const el = document.querySelector('.msg-card[data-msg-index="' + msgIdx + '"]');
    if (el) el.classList.add("active-nav");
  }

  function jumpToMessage(msgIdx) {
    const el = document.querySelector('.msg-card[data-msg-index="' + msgIdx + '"]');
    if (!el) return;
    setActiveMsgIndex(msgIdx);
    el.scrollIntoView({ behavior: "auto", block: "start" });
    el.classList.add("flash-highlight");
    setTimeout(function () {
      el.classList.remove("flash-highlight");
    }, 950);
  }

  function renderIndex() {
    const statsEl = document.getElementById("index-stats");
    const tagCountsEl = document.getElementById("index-tag-counts");
    const pinnedSec = document.getElementById("index-pinned-section");
    const pinnedList = document.getElementById("index-pinned-list");
    const mainList = document.getElementById("index-list");
    const filter = document.getElementById("index-filter").value || "all";

    mainList.replaceChildren();
    pinnedList.replaceChildren();
    tagCountsEl.replaceChildren();

    if (!state.activeChatData) {
      statsEl.textContent = "";
      tagCountsEl.classList.add("hidden");
      pinnedSec.classList.add("hidden");
      return;
    }

    const msgs = state.activeChatData.messages || [];
    statsEl.textContent = msgs.length + " " + t("messages") + " • " + formatNumber(state.activeChatData.totalTokens || 0) + " " + t("tokens");

    const counts = state.activeTags.counts || {};
    const keys = Object.keys(counts).sort();
    if (keys.length) {
      tagCountsEl.classList.remove("hidden");
      for (const k of keys) {
        const badge = document.createElement("span");
        badge.className = "tag-badge";
        badge.style.background = state.tagColors[k] || "#94a3b8";
        badge.textContent = k.toUpperCase() + ":" + counts[k];
        badge.addEventListener("click", function () {
          const hit = msgs.find(function (m) {
            const arr = (state.activeTags.by_msg && state.activeTags.by_msg[String(m.index)]) || [];
            return arr.some(function (x) {
              return x.tag === k;
            });
          });
          if (hit) jumpToMessage(hit.index);
        });
        tagCountsEl.appendChild(badge);
      }
    } else {
      tagCountsEl.classList.add("hidden");
    }

    if (state.activePins.length) {
      pinnedSec.classList.remove("hidden");
      for (const p of state.activePins) {
        const row = buildIndexRow(
          {
            index: p.msg_index,
            role: p.role || "user",
            text: p.preview || "",
          },
          true
        );
        pinnedList.appendChild(row);
      }
    } else {
      pinnedSec.classList.add("hidden");
    }

    const frag = document.createDocumentFragment();
    for (const msg of msgs) {
      if (filter !== "all" && msg.role !== filter) continue;
      frag.appendChild(buildIndexRow(msg, false));
    }
    mainList.appendChild(frag);
  }

  function buildIndexRow(msg, isPinRow) {
    const idx = Number(msg.index);
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "index-item";

    if (!isPinRow && state.editMode) {
      const cb = document.createElement("input");
      cb.type = "checkbox";
      cb.checked = state.selectedMsgIndices.has(idx);
      cb.addEventListener("click", function (ev) {
        ev.stopPropagation();
        if (cb.checked) state.selectedMsgIndices.add(idx);
        else state.selectedMsgIndices.delete(idx);
        const card = document.querySelector('.msg-card[data-msg-index="' + idx + '"]');
        if (card) card.classList.toggle("selected-for-delete", cb.checked);
        updateEditBar();
      });
      btn.appendChild(cb);
    } else if (isPinRow) {
      btn.appendChild(window.createPinOutlineSvg(13));
    }

    const body = document.createElement("div");
    body.className = "index-item-body";
    const top = document.createElement("div");
    top.className = "index-item-top";
    const lbl = document.createElement("span");
    lbl.textContent = "#" + (idx + 1) + " • " + (msg.role === "user" ? t("userRole") : t("modelRole"));
    const tagWrap = document.createElement("span");
    tagWrap.className = "index-item-tags";
    const tList = (state.activeTags.by_msg && state.activeTags.by_msg[String(idx)]) || [];
    for (const tg of tList) {
      const dot = document.createElement("span");
      dot.className = "tag-dot";
      dot.style.background = tg.color;
      dot.title = tg.tag.toUpperCase();
      tagWrap.appendChild(dot);
    }
    top.appendChild(lbl);
    top.appendChild(tagWrap);

    const prev = document.createElement("div");
    prev.className = "index-item-preview";
    const rawPreview = (msg.text || msg.thought || "(Attachment)").replace(/\s+/g, " ").trim();
    prev.dir = window.detectBlockDir(rawPreview);
    prev.textContent = rawPreview.slice(0, 110);

    body.appendChild(top);
    body.appendChild(prev);
    btn.appendChild(body);
    btn.addEventListener("click", function () {
      jumpToMessage(idx);
    });
    return btn;
  }

  function updateEditBar() {
    document.getElementById("edit-bar").classList.toggle("hidden", !state.editMode);
    document.getElementById("edit-selected-count").textContent = String(state.selectedMsgIndices.size);
    document.getElementById("btn-edit-mode").classList.toggle("active", state.editMode);
  }

  async function togglePin(msg) {
    if (!state.activeChatId) return;
    const preview = (msg.text || msg.thought || "").replace(/\s+/g, " ").trim().slice(0, 180);
    const res = await api("/api/chats/" + encodeURIComponent(state.activeChatId) + "/pin", {
      method: "POST",
      body: { msg_index: msg.index, preview: preview, role: msg.role },
    });
    state.activePins = res.pins || [];
    renderIndex();
    toast(res.pinned ? "Pinned to index" : "Unpinned");
  }

  async function toggleMessageTag(msgIdx, letter) {
    if (!state.activeChatId || !state.activeChatData) return;
    const msg = (state.activeChatData.messages || []).find(function (m) {
      return Number(m.index) === Number(msgIdx);
    });
    if (!msg) return;
    const preview = (msg.text || msg.thought || "").replace(/\s+/g, " ").trim().slice(0, 200);
    try {
      const res = await api("/api/chats/" + encodeURIComponent(state.activeChatId) + "/tag", {
        method: "POST",
        body: {
          msg_index: msgIdx,
          tag: letter.toLowerCase(),
          preview: preview,
          role: msg.role,
          msg_time: msg.createTime || "",
        },
      });
      state.activeTags = res.chat_tags || state.activeTags;
      updateMessageTagDom(msgIdx);
      renderIndex();
      toast((res.active ? "Added tag " : "Removed tag ") + letter.toUpperCase() + " on #" + (msgIdx + 1));
    } catch (e) {
      toast(e.message || "Tag error");
    }
  }

  async function applyMessageDelete(indices) {
    if (!state.activeChatId || !indices.length) return;
    try {
      const res = await api("/api/chats/" + encodeURIComponent(state.activeChatId) + "/delete_messages", {
        method: "POST",
        body: { indices: indices },
      });
      state.activeChatId = res.item.id;
      state.activeChatItem = res.item;
      state.activeChatData = res.chat;
      state.activePins = res.pins || [];
      state.activeTags = res.tags || { by_msg: {}, counts: {} };
      state.editMode = false;
      state.selectedMsgIndices.clear();
      state.rangeStartIdx = null;
      updateEditBar();
      setTitleBarText(res.item.effective_name || res.item.file_name);
      await prepareServerMarkdown(res.chat);
      renderActiveChat();
      await refreshDrivesAndList();
      if (res.created_new) {
        toast(t("localCopyCreated") + " " + res.item.file_name);
      } else {
        toast("Messages deleted from local chat");
      }
    } catch (e) {
      toast(e.message || "Delete failed");
    }
  }

  async function createLocalBranch(upToIndex) {
    if (!state.activeChatId) return;
    try {
      const res = await api("/api/chats/" + encodeURIComponent(state.activeChatId) + "/branch", {
        method: "POST",
        body: { up_to_index: upToIndex },
      });
      state.activeChatId = res.item.id;
      state.activeChatItem = res.item;
      state.activeChatData = res.chat;
      state.activePins = [];
      state.activeTags = { by_msg: {}, counts: {} };
      setTitleBarText(res.item.effective_name || res.item.file_name);
      await prepareServerMarkdown(res.chat);
      renderActiveChat();
      await refreshDrivesAndList();
      toast(t("localBranchCreated") + " " + res.item.file_name);
    } catch (e) {
      toast(e.message || "Branch failed");
    }
  }

  async function refreshDrivesAndList() {
    const dRes = await api("/api/drives");
    state.drives = dRes.drives || [];
    renderDriveDropdown();
    await reloadList(false);
  }

  function closeContextMenu() {
    const m = document.getElementById("context-menu");
    m.classList.add("hidden");
    m.replaceChildren();
  }

  function showMenuItems(items, x, y) {
    const menu = document.getElementById("context-menu");
    menu.replaceChildren();
    for (const it of items) {
      if (it.sep) {
        const s = document.createElement("div");
        s.className = "ctx-sep";
        menu.appendChild(s);
        continue;
      }
      if (it.customEl) {
        menu.appendChild(it.customEl);
        continue;
      }
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "ctx-item" + (it.danger ? " danger" : "");
      btn.textContent = it.label;
      btn.addEventListener("click", function () {
        closeContextMenu();
        it.action();
      });
      menu.appendChild(btn);
    }
    menu.classList.remove("hidden");
    positionFloatingBox(menu, x, y);
  }

  function openChatContextMenu(item, x, y) {
    const menuItems = [
      {
        label: t("chatDetails"),
        action: function () {
          window.Modals.openChatDetails(appApi, item.id);
        },
      },
      {
        label: t("revealInExplorer"),
        action: function () {
          revealPath(item.id);
        },
      },
    ];
    if (item.ai_studio_url) {
      menuItems.push({
        label: t("openOnWeb"),
        action: function () {
          openExternalUrl(item.ai_studio_url);
        },
      });
    }
    if (item.item_type !== "attachment") {
      menuItems.push(
        { sep: true },
        {
          label: t("showBranches"),
          action: function () {
            window.Modals.openBranches(appApi, item.id);
          },
        },
        {
          label: t("playlistsMenu"),
          action: function () {
            window.Modals.openPlaylists(appApi, item.id);
          },
        },
        {
          label: t("exportMd"),
          action: function () {
            exportMarkdownForChat(item.id);
          },
        }
      );
    }
    if (item.item_type === "chat") {
      menuItems.push(
        { sep: true },
        {
          label: t("cacheNow"),
          action: async function () {
            try {
              await api("/api/chats/" + encodeURIComponent(item.id) + "/cache", {
                method: "POST",
                body: { force: true },
              });
              toast("Cached successfully");
              reloadList(false);
            } catch (e) {
              toast(e.message);
            }
          },
        }
      );
      if (item.is_cached) {
        menuItems.push({
          label: t("evictCache"),
          danger: true,
          action: async function () {
            await api("/api/chats/" + encodeURIComponent(item.id) + "/evict_cache", { method: "POST", body: {} });
            toast("Removed from local cache");
            reloadList(false);
          },
        });
      }
    }
    if (item.item_type === "local_chat") {
      menuItems.push(
        { sep: true },
        {
          label: t("deleteLocalChat"),
          danger: true,
          action: async function () {
            await api("/api/chats/" + encodeURIComponent(item.id) + "/delete_local", { method: "POST", body: {} });
            if (state.activeChatId === item.id) {
              state.activeChatId = null;
              state.activeChatData = null;
              state.activeChatItem = null;
              document.getElementById("reader-content").classList.add("hidden");
              document.getElementById("reader-welcome").classList.remove("hidden");
              setTitleBarText("AI Studio Local Reader");
              renderIndex();
            }
            await refreshDrivesAndList();
            toast("Local chat deleted");
          },
        }
      );
    }
    showMenuItems(menuItems, x, y);
  }

  function openMessageContextMenu(msg, x, y) {
    const idx = Number(msg.index);
    const msgs = (state.activeChatData && state.activeChatData.messages) || [];
    const isPinned = state.activePins.some(function (p) {
      return Number(p.msg_index) === idx;
    });

    const tagGrid = document.createElement("div");
    tagGrid.style.display = "flex";
    tagGrid.style.flexWrap = "wrap";
    tagGrid.style.gap = "3px";
    tagGrid.style.padding = "6px 8px";
    "abcdefghijklmnopqrstuvwxyz".split("").forEach(function (ch) {
      const b = document.createElement("button");
      b.type = "button";
      b.className = "tag-badge";
      b.style.border = "none";
      b.style.background = state.tagColors[ch] || "#666";
      b.textContent = ch.toUpperCase();
      b.addEventListener("click", function () {
        closeContextMenu();
        toggleMessageTag(idx, ch);
      });
      tagGrid.appendChild(b);
    });

    const items = [
      {
        label: t("copyContent"),
        action: function () {
          window.copyTextSafe(msg.text || "").then(function () {
            toast(t("copied"));
          });
        },
      },
      {
        label: t("copyFull"),
        action: function () {
          const full =
            (msg.role === "user" ? "User" : "Model") +
            (msg.createTime ? " (" + formatDateTime(msg.createTime) + ")" : "") +
            "\n\n" +
            (msg.thought ? "[Thoughts]\n" + msg.thought + "\n\n" : "") +
            (msg.text || "");
          window.copyTextSafe(full).then(function () {
            toast(t("copied"));
          });
        },
      },
      {
        label: isPinned ? t("unpinMessage") : t("pinMessage"),
        action: function () {
          togglePin(msg);
        },
      },
      { sep: true },
      { customEl: tagGrid },
      { sep: true },
      {
        label: t("branchHere"),
        action: function () {
          createLocalBranch(idx);
        },
      },
      {
        label: t("selectMessagesMode"),
        action: function () {
          state.editMode = true;
          state.selectedMsgIndices.add(idx);
          updateEditBar();
          renderActiveChat();
        },
      },
      { sep: true },
      {
        label: t("deleteMessage"),
        danger: true,
        action: function () {
          applyMessageDelete([idx]);
        },
      },
      {
        label: t("deleteAbove"),
        danger: true,
        action: function () {
          const arr = msgs.filter(function (m) { return Number(m.index) <= idx; }).map(function (m) { return m.index; });
          applyMessageDelete(arr);
        },
      },
      {
        label: t("deleteBelow"),
        danger: true,
        action: function () {
          const arr = msgs.filter(function (m) { return Number(m.index) >= idx; }).map(function (m) { return m.index; });
          applyMessageDelete(arr);
        },
      },
    ];

    if (state.rangeStartIdx === null) {
      items.push({
        label: t("rangeStart") + " (#" + (idx + 1) + ")",
        action: function () {
          state.rangeStartIdx = idx;
          toast("Range start marked at #" + (idx + 1));
        },
      });
    } else {
      const a = Math.min(state.rangeStartIdx, idx);
      const b = Math.max(state.rangeStartIdx, idx);
      items.push({
        label: t("rangeDeleteToHere") + " (#" + (a + 1) + " - #" + (b + 1) + ")",
        danger: true,
        action: function () {
          const arr = msgs.filter(function (m) { return Number(m.index) >= a && Number(m.index) <= b; }).map(function (m) { return m.index; });
          applyMessageDelete(arr);
        },
      });
    }
    showMenuItems(items, x, y);
  }

  async function exportMarkdownForChat(chatId) {
    try {
      const res = await api("/api/chats/" + encodeURIComponent(chatId) + "/save_md", {
        method: "POST",
        body: { include_thoughts: true },
      });
      if (res.saved) toast("Saved: " + res.path);
    } catch (e) {
      toast(e.message || "Export failed");
    }
  }

  async function revealPath(chatId) {
    try {
      const res = await api("/api/os/reveal", { method: "POST", body: { chat_id: chatId } });
      if (!res.ok) toast("Path not currently accessible");
    } catch (e) {
      toast(e.message);
    }
  }

  async function openExternalUrl(url) {
    try {
      await api("/api/os/open_url", { method: "POST", body: { url: url } });
    } catch (e) {
      toast(e.message);
    }
  }

  function openLightbox(src, caption) {
    state.lightboxZoom = 1;
    const lb = document.getElementById("lightbox");
    const img = document.getElementById("lightbox-img");
    img.src = src;
    img.style.transform = "scale(1)";
    document.getElementById("lightbox-caption").textContent = caption || "";
    document.getElementById("lb-zoom-val").textContent = "100%";
    lb.classList.remove("hidden");
  }

  function setLightboxZoom(z) {
    state.lightboxZoom = Math.max(0.25, Math.min(5, z));
    document.getElementById("lightbox-img").style.transform = "scale(" + state.lightboxZoom + ")";
    document.getElementById("lb-zoom-val").textContent = Math.round(state.lightboxZoom * 100) + "%";
  }

  function closeLightbox() {
    document.getElementById("lightbox").classList.add("hidden");
    document.getElementById("lightbox-img").src = "";
  }

  function toggleChatFullscreen() {
    document.body.classList.toggle("chat-fullscreen");
  }

  async function toggleOsFullscreen() {
    await api("/api/os/toggle_fullscreen", { method: "POST", body: {} });
  }

  function updateDlDot(active) {
    document.getElementById("dl-badge-dot").classList.toggle("hidden", !active);
  }

  function bindEvents() {
    document.getElementById("btn-toggle-left").addEventListener("click", function () {
      updateSettings({ show_sidebar_left: state.settings.show_sidebar_left === false });
    });
    document.getElementById("btn-toggle-right").addEventListener("click", function () {
      updateSettings({ show_sidebar_right: state.settings.show_sidebar_right === false });
    });
    document.getElementById("btn-refresh").addEventListener("click", function () {
      runScan(false);
    });
    document.getElementById("btn-lang-toggle").addEventListener("click", function () {
      updateSettings({ language: state.settings.language === "ar" ? "en" : "ar" });
    });
    document.getElementById("btn-theme-toggle").addEventListener("click", function () {
      updateSettings({ theme: state.settings.theme === "light" ? "dark" : "light" });
    });
    document.getElementById("btn-settings").addEventListener("click", function () {
      window.Modals.openSettings(appApi);
    });
    document.getElementById("btn-downloads").addEventListener("click", function () {
      window.Modals.openDownloads(appApi);
    });
    document.getElementById("btn-new-chat").addEventListener("click", function () {
      if (window.ChatMode) window.ChatMode.enterNewChat();
    });
    document.getElementById("btn-chat-mode").addEventListener("click", function () {
      if (window.ChatMode) window.ChatMode.toggleChatMode();
    });
    document.getElementById("btn-tags-hub").addEventListener("click", function () {
      window.Modals.openTagsHub(appApi);
    });
    document.getElementById("btn-open-media").addEventListener("click", function () {
      if (state.activeChatId) window.Modals.openMediaGallery(appApi, state.activeChatId);
    });
    document.getElementById("btn-export-md").addEventListener("click", function () {
      if (state.activeChatId) exportMarkdownForChat(state.activeChatId);
    });
    document.getElementById("btn-chat-fullscreen").addEventListener("click", toggleChatFullscreen);
    document.getElementById("btn-os-fullscreen").addEventListener("click", toggleOsFullscreen);
    document.getElementById("btn-manage-playlists").addEventListener("click", function () {
      window.Modals.openPlaylists(appApi, null);
    });

    document.getElementById("btn-edit-mode").addEventListener("click", function () {
      if (!state.activeChatData) return;
      state.editMode = !state.editMode;
      if (!state.editMode) state.selectedMsgIndices.clear();
      updateEditBar();
      renderActiveChat();
    });
    document.getElementById("btn-edit-select-all").addEventListener("click", function () {
      if (!state.activeChatData) return;
      for (const m of state.activeChatData.messages || []) {
        state.selectedMsgIndices.add(Number(m.index));
      }
      updateEditBar();
      renderActiveChat();
    });
    document.getElementById("btn-edit-clear").addEventListener("click", function () {
      state.selectedMsgIndices.clear();
      updateEditBar();
      renderActiveChat();
    });
    document.getElementById("btn-edit-delete-selected").addEventListener("click", function () {
      const arr = Array.from(state.selectedMsgIndices);
      if (!arr.length) return toast("Select messages first");
      applyMessageDelete(arr);
    });
    document.getElementById("btn-edit-exit").addEventListener("click", function () {
      state.editMode = false;
      state.selectedMsgIndices.clear();
      updateEditBar();
      renderActiveChat();
    });

    const searchBtn = document.getElementById("btn-search-toggle");
    const searchPop = document.getElementById("search-popover");
    const searchInput = document.getElementById("search-input");
    searchBtn.addEventListener("click", function (ev) {
      ev.stopPropagation();
      searchPop.classList.toggle("hidden");
      if (!searchPop.classList.contains("hidden")) searchInput.focus();
    });
    searchPop.addEventListener("click", function (ev) {
      ev.stopPropagation();
    });
    document.getElementById("btn-search-clear").addEventListener("click", function () {
      searchInput.value = "";
      state.searchQuery = "";
      reloadList(false);
    });
    searchInput.addEventListener("input", function () {
      clearTimeout(state.searchDebounce);
      state.searchDebounce = setTimeout(function () {
        state.searchQuery = searchInput.value;
        reloadList(false);
      }, 220);
    });
    document.getElementById("chk-search-name").addEventListener("change", function (e) {
      state.searchInName = e.target.checked;
      if (state.searchQuery.trim()) reloadList(false);
    });
    document.getElementById("chk-search-content").addEventListener("change", function (e) {
      state.searchInContent = e.target.checked;
      if (state.searchQuery.trim()) reloadList(false);
    });

    document.getElementById("filter-drive").addEventListener("change", function (e) {
      state.driveFilter = e.target.value;
      reloadList(false);
    });
    document.getElementById("filter-sort").addEventListener("change", function (e) {
      state.sortBy = e.target.value;
      reloadList(false);
    });
    document.getElementById("filter-cached").addEventListener("change", function (e) {
      state.cachedFilter = e.target.value;
      reloadList(false);
    });
    document.getElementById("filter-playlist").addEventListener("change", function (e) {
      state.playlistFilter = e.target.value;
      reloadList(false);
    });
    document.getElementById("chk-show-attachments").addEventListener("change", function (e) {
      state.showAttachments = e.target.checked;
      updateSettings({ show_attachments_in_list: e.target.checked });
    });
    document.getElementById("btn-load-more").addEventListener("click", function () {
      state.listOffset += state.listLimit;
      reloadList(true);
    });
    document.getElementById("index-filter").addEventListener("change", renderIndex);

    const titleBtn = document.getElementById("chat-title-btn");
    const titleInput = document.getElementById("chat-title-input");
    titleBtn.addEventListener("click", function () {
      if (!state.activeChatItem) return;
      titleInput.value = state.activeChatItem.effective_name || state.activeChatItem.file_name;
      titleBtn.classList.add("hidden");
      titleInput.classList.remove("hidden");
      titleInput.focus();
      titleInput.select();
    });
    async function commitTitle() {
      if (titleInput.classList.contains("hidden")) return;
      titleInput.classList.add("hidden");
      titleBtn.classList.remove("hidden");
      if (!state.activeChatItem) return;
      const val = titleInput.value.trim();
      const orig = state.activeChatItem.file_name;
      const toSave = val === orig ? "" : val;
      try {
        const res = await api("/api/chats/" + encodeURIComponent(state.activeChatItem.id) + "/rename_display", {
          method: "POST",
          body: { display_name: toSave },
        });
        state.activeChatItem = res.item;
        setTitleBarText(res.item.effective_name || res.item.file_name);
        reloadList(false);
      } catch (e) {
        toast(e.message);
      }
    }
    titleInput.addEventListener("keydown", function (e) {
      if (e.key === "Enter") commitTitle();
      if (e.key === "Escape") {
        titleInput.classList.add("hidden");
        titleBtn.classList.remove("hidden");
      }
    });
    titleInput.addEventListener("blur", commitTitle);

    const readerScroll = document.getElementById("reader-scroll");
    const floatWrap = document.getElementById("scroll-float");
    let hoveringFloat = false;
    function showFloatTemporarily() {
      if (document.body.classList.contains("chat-fullscreen")) return;
      floatWrap.classList.add("visible");
      clearTimeout(state.scrollHideTimer);
      state.scrollHideTimer = setTimeout(function () {
        if (!hoveringFloat) floatWrap.classList.remove("visible");
      }, 2200);
    }
    readerScroll.addEventListener("scroll", showFloatTemporarily, { passive: true });
    floatWrap.addEventListener("mouseenter", function () {
      hoveringFloat = true;
      clearTimeout(state.scrollHideTimer);
    });
    floatWrap.addEventListener("mouseleave", function () {
      hoveringFloat = false;
      showFloatTemporarily();
    });
    document.getElementById("btn-scroll-top").addEventListener("click", function () {
      readerScroll.scrollTo({ top: 0, behavior: "smooth" });
    });
    document.getElementById("btn-scroll-bottom").addEventListener("click", function () {
      readerScroll.scrollTo({ top: readerScroll.scrollHeight, behavior: "smooth" });
    });

    document.getElementById("lb-zoom-in").addEventListener("click", function () {
      setLightboxZoom(state.lightboxZoom + 0.25);
    });
    document.getElementById("lb-zoom-out").addEventListener("click", function () {
      setLightboxZoom(state.lightboxZoom - 0.25);
    });
    document.getElementById("lb-reset").addEventListener("click", function () {
      setLightboxZoom(1);
    });
    document.getElementById("lb-close").addEventListener("click", closeLightbox);
    document.getElementById("lightbox-stage").addEventListener("wheel", function (e) {
      e.preventDefault();
      setLightboxZoom(state.lightboxZoom + (e.deltaY < 0 ? 0.15 : -0.15));
    });
    document.getElementById("lightbox-stage").addEventListener("click", function (e) {
      if (e.target.id === "lightbox-stage") closeLightbox();
    });

    document.addEventListener("click", function () {
      closeContextMenu();
      searchPop.classList.add("hidden");
    });

    document.addEventListener("keydown", function (e) {
      const tag = (document.activeElement && document.activeElement.tagName) || "";
      const isTyping = tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT";

      if (e.code === "F11") {
        e.preventDefault();
        toggleOsFullscreen();
        return;
      }
      if (e.code === "Escape") {
        if (!document.getElementById("lightbox").classList.contains("hidden")) {
          closeLightbox();
          return;
        }
        if (!document.getElementById("modal-root").classList.contains("hidden")) {
          window.Modals.close();
          return;
        }
        if (document.body.classList.contains("chat-fullscreen")) {
          document.body.classList.remove("chat-fullscreen");
          return;
        }
        closeContextMenu();
        searchPop.classList.add("hidden");
        return;
      }
      if (e.ctrlKey && e.altKey && e.code === "KeyF") {
        e.preventDefault();
        toggleChatFullscreen();
        return;
      }
      if (e.ctrlKey && !e.altKey && (e.code === "Equal" || e.code === "NumpadAdd")) {
        e.preventDefault();
        updateSettings({ font_size: Math.min(28, Number(state.settings.font_size || 14) + 1) });
        return;
      }
      if (e.ctrlKey && !e.altKey && (e.code === "Minus" || e.code === "NumpadSubtract")) {
        e.preventDefault();
        updateSettings({ font_size: Math.max(10, Number(state.settings.font_size || 14) - 1) });
        return;
      }
      if (isTyping) return;

      if (e.altKey && !e.ctrlKey && (e.code === "Digit1" || e.code === "Numpad1")) {
        if (!state.activeChatData) return;
        e.preventDefault();
        const prevIdx = Math.max(0, state.activeMsgIndex - 1);
        jumpToMessage(prevIdx);
        return;
      }
      if (e.altKey && !e.ctrlKey && (e.code === "Digit2" || e.code === "Numpad2")) {
        if (!state.activeChatData) return;
        e.preventDefault();
        const maxIdx = Math.max(0, (state.activeChatData.messages || []).length - 1);
        const nextIdx = Math.min(maxIdx, state.activeMsgIndex + 1);
        jumpToMessage(nextIdx);
        return;
      }
      if (e.altKey && !e.ctrlKey && /^Key[A-Z]$/.test(e.code)) {
        if (!state.activeChatData) return;
        e.preventDefault();
        const letter = e.code.slice(3).toLowerCase();
        const targetIdx = state.hoveredMsgIndex !== null ? state.hoveredMsgIndex : state.activeMsgIndex;
        toggleMessageTag(targetIdx, letter);
      }
    });
  }

  const appApi = {
    state: state,
    t: t,
    api: api,
    toast: toast,
    formatNumber: formatNumber,
    formatBytes: formatBytes,
    formatDateTime: formatDateTime,
    updateSettings: updateSettings,
    runScan: runScan,
    reloadList: reloadList,
    renderPlaylistDropdown: renderPlaylistDropdown,
    refreshPlaylistsOnly: refreshPlaylistsOnly,
    openChat: openChat,
    jumpToMessage: jumpToMessage,
    extractMediaForActiveChat: extractMediaForActiveChat,
    setTitleBarText: setTitleBarText,
    renderChatList: renderChatList,
    renderIndex: renderIndex,
    prepareServerMarkdown: prepareServerMarkdown,
    renderActiveChat: renderActiveChat,
    refreshDrivesAndList: refreshDrivesAndList,
    openLightbox: openLightbox,
    openExternalUrl: openExternalUrl,
    revealPath: revealPath,
    updateDlDot: updateDlDot,
  };
  window.App = appApi;

  async function init() {
    bindEvents();
    try {
      const boot = await api("/api/bootstrap");
      state.settings = boot.settings || {};
      state.fonts = boot.fonts || [];
      state.tagColors = boot.tag_colors || {};
      state.stats = boot.stats || {};
      state.drives = boot.drives || [];
      state.playlists = boot.playlists || [];
      state.scanFolders = boot.scan_folders || [];
      state.geminiCatalog = boot.gemini_catalog || state.geminiCatalog;
      state.geminiUsage = boot.gemini_usage || null;
      state.sortBy = state.settings.default_sort || "last_desc";
      applySettingsToDom();
      if (window.ChatMode) window.ChatMode.init(appApi);
      const dl = boot.download_status || {};
      updateDlDot(dl.state === "running" || dl.state === "paused");
      await reloadList(false);
      if ((state.stats.drive_chats || 0) === 0 && (state.stats.local_chats || 0) === 0) {
        await runScan(false);
      }
    } catch (e) {
      toast("Startup error: " + (e.message || e));
    }
  }

  document.addEventListener("DOMContentLoaded", init);
})();
