window.ChatMode = (function () {
  let app = null;
  let active = false;
  let isDraftNew = false;
  let pendingAttachments = [];
  let isSending = false;
  let activeStreamId = "";
  let activeAbortCtrl = null;
  let dragDepth = 0;

  const uiState = {
    model: "gemini-3.5-flash-lite",
    customModel: "",
    thinkingMode: "default",
    thinkingBudget: 1024,
    temperature: "",
    maxOutputTokens: "",
    systemInstruction: "",
    stream: true,
    toolSearch: false,
    toolUrlContext: false,
    toolCodeExecution: false,
    hiddenContext: false,
    sysOpen: false,
  };

  function el(id) {
    return document.getElementById(id);
  }

  function t(k) {
    return app ? app.t(k) : k;
  }

  function syncFromSettings() {
    const s = (app && app.state && app.state.settings) || {};
    const catalog = (app && app.state && app.state.geminiCatalog) || {};
    uiState.model = s.chat_default_model || catalog.default_model || "gemini-3.5-flash-lite";
    uiState.stream = s.chat_stream_enabled !== false;
    uiState.thinkingMode = s.chat_thinking_mode || "default";
    uiState.thinkingBudget = s.chat_thinking_budget !== undefined ? Number(s.chat_thinking_budget) : 1024;
    uiState.temperature = s.chat_temperature !== undefined && s.chat_temperature !== null ? String(s.chat_temperature) : "";
    uiState.maxOutputTokens = s.chat_max_output_tokens ? String(s.chat_max_output_tokens) : "";
    uiState.toolSearch = !!s.chat_tool_search;
    uiState.toolUrlContext = !!s.chat_tool_url_context;
    uiState.toolCodeExecution = !!s.chat_tool_code_execution;
    uiState.hiddenContext = !!s.chat_hidden_context;
  }

  function populateSelectors() {
    const catalog = (app && app.state && app.state.geminiCatalog) || {};
    const models = catalog.models || [];
    const thinkModes = catalog.thinking_modes || [];

    const modelSel = el("cm-model");
    if (modelSel) {
      modelSel.replaceChildren();
      let found = false;
      for (const m of models) {
        const opt = document.createElement("option");
        opt.value = m.id;
        opt.textContent = m.label + " (" + m.rpd + "/d)";
        modelSel.appendChild(opt);
        if (m.id === uiState.model) found = true;
      }
      const customOpt = document.createElement("option");
      customOpt.value = "__custom__";
      customOpt.textContent = t("customModelOption");
      modelSel.appendChild(customOpt);

      if (found) {
        modelSel.value = uiState.model;
      } else {
        modelSel.value = "__custom__";
        uiState.customModel = uiState.model;
      }
    }

    const customInput = el("cm-custom-model");
    if (customInput) {
      customInput.value = uiState.customModel || "";
      customInput.classList.toggle("hidden", !modelSel || modelSel.value !== "__custom__");
    }

    const thinkSel = el("cm-thinking");
    if (thinkSel) {
      thinkSel.replaceChildren();
      for (const tm of thinkModes) {
        const opt = document.createElement("option");
        opt.value = tm.id;
        opt.textContent = tm.label;
        thinkSel.appendChild(opt);
      }
      thinkSel.value = uiState.thinkingMode;
    }

    const budgetEl = el("cm-thinking-budget");
    if (budgetEl) {
      budgetEl.value = String(uiState.thinkingBudget || 0);
      budgetEl.classList.toggle("hidden", uiState.thinkingMode !== "budget");
    }

    const sysEl = el("cm-sys-input");
    if (sysEl) sysEl.value = uiState.systemInstruction || "";
    const tempEl = el("cm-temp-input");
    if (tempEl) tempEl.value = uiState.temperature;
    const maxEl = el("cm-max-tokens-input");
    if (maxEl) maxEl.value = uiState.maxOutputTokens;
    const sysPanel = el("cm-sys-panel");
    if (sysPanel) sysPanel.classList.toggle("hidden", !uiState.sysOpen);

    syncChipButtons();
  }

  function syncChipButtons() {
    const toggle = function (id, on) {
      const btn = el(id);
      if (btn) btn.classList.toggle("active", !!on);
    };
    toggle("cm-btn-stream", uiState.stream);
    toggle("cm-btn-search", uiState.toolSearch);
    toggle("cm-btn-url", uiState.toolUrlContext);
    toggle("cm-btn-code", uiState.toolCodeExecution);
    toggle("cm-btn-hidden-ctx", uiState.hiddenContext);
    toggle("cm-btn-sys", uiState.sysOpen || !!uiState.systemInstruction.trim());
    toggle("btn-chat-mode", active);

    const draftBadge = el("cm-draft-badge");
    if (draftBadge) {
      const item = app && app.state ? app.state.activeChatItem : null;
      if (isDraftNew) {
        draftBadge.textContent = t("cmDraftNew");
        draftBadge.classList.remove("hidden");
      } else if (item && item.item_type === "chat") {
        draftBadge.textContent = t("cmDraftBranchNotice");
        draftBadge.classList.remove("hidden");
      } else if (item && item.item_type === "local_chat") {
        draftBadge.textContent = t("cmLocalActive");
        draftBadge.classList.remove("hidden");
      } else {
        draftBadge.classList.add("hidden");
      }
    }

    const statusHint = el("cm-status-hint-text");
    if (statusHint) {
      const modeTxt = uiState.stream ? t("cmStreamOn") : t("cmStreamOff");
      const metaTxt = uiState.hiddenContext ? " • " + t("cmHiddenCtxOn") : "";
      statusHint.textContent = modeTxt + metaTxt + " • " + t("cmSendHint");
    }
  }

  function getSelectedModelId() {
    const sel = el("cm-model");
    if (!sel) return uiState.model || "gemini-3.5-flash-lite";
    if (sel.value === "__custom__") {
      return (el("cm-custom-model").value || "").trim() || "gemini-3.5-flash-lite";
    }
    return sel.value;
  }

  function showError(msg, showSettingsBtn) {
    const bar = el("cm-error-bar");
    const txt = el("cm-error-text");
    const sBtn = el("cm-error-open-settings");
    if (!bar || !txt) return;
    txt.textContent = String(msg || "");
    if (sBtn) sBtn.classList.toggle("hidden", !showSettingsBtn);
    bar.classList.remove("hidden");
  }

  function hideError() {
    const bar = el("cm-error-bar");
    if (bar) bar.classList.add("hidden");
  }

  function autoResizeInput() {
    const ta = el("cm-input");
    if (!ta) return;
    ta.style.height = "auto";
    ta.style.height = Math.min(190, Math.max(26, ta.scrollHeight)) + "px";
  }

  function renderPendingAttachments() {
    const strip = el("cm-attachments");
    if (!strip) return;
    strip.replaceChildren();
    if (!pendingAttachments.length) {
      strip.classList.add("hidden");
      return;
    }
    strip.classList.remove("hidden");
    pendingAttachments.forEach(function (att, idx) {
      const card = document.createElement("div");
      card.className = "cm-att-preview";
      if (att.previewUrl) {
        const img = document.createElement("img");
        img.className = "cm-att-thumb";
        img.src = att.previewUrl;
        card.appendChild(img);
      } else {
        card.appendChild(window.createSvgIcon(window.SVG_ICONS.file, 20));
      }
      const info = document.createElement("div");
      info.className = "cm-att-info";
      const nm = document.createElement("div");
      nm.className = "cm-att-name";
      nm.textContent = att.name;
      const sz = document.createElement("div");
      sz.className = "cm-att-size";
      sz.textContent = app.formatBytes(att.size) + (att.size > 15 * 1024 * 1024 ? " (Files API)" : "");
      info.appendChild(nm);
      info.appendChild(sz);

      const rm = document.createElement("button");
      rm.type = "button";
      rm.className = "cm-att-remove";
      rm.title = "Remove";
      rm.appendChild(window.createSvgIcon(window.SVG_ICONS.close, 15));
      rm.addEventListener("click", function () {
        pendingAttachments.splice(idx, 1);
        renderPendingAttachments();
      });

      card.appendChild(info);
      card.appendChild(rm);
      strip.appendChild(card);
    });
  }

  function addFiles(fileList) {
    if (!fileList || !fileList.length) return;
    Array.from(fileList).forEach(function (file) {
      const reader = new FileReader();
      reader.onload = function () {
        const dataUrl = String(reader.result || "");
        const commaIdx = dataUrl.indexOf(",");
        const base64 = commaIdx >= 0 ? dataUrl.slice(commaIdx + 1) : dataUrl;
        const isImg = (file.type || "").startsWith("image/") && !file.name.toLowerCase().endsWith(".svg");
        pendingAttachments.push({
          name: file.name || "file",
          mimeType: file.type || "",
          size: file.size || 0,
          dataBase64: base64,
          previewUrl: isImg ? dataUrl : "",
        });
        renderPendingAttachments();
      };
      reader.readAsDataURL(file);
    });
  }

  function showModeShells() {
    el("chat-mode-bar").classList.toggle("hidden", !active);
    el("chat-composer").classList.toggle("hidden", !active);
    syncChipButtons();
  }

  function applyChatContextToControls() {
    if (isDraftNew) {
      uiState.systemInstruction = "";
      populateSelectors();
      return;
    }
    const data = app && app.state ? app.state.activeChatData : null;
    if (data) {
      uiState.systemInstruction = data.systemInstruction || "";
      const rs = data.runSettings || {};
      if (rs.model) {
        const shortModel = String(rs.model).replace(/^models\//, "");
        uiState.model = shortModel;
        const catalog = (app && app.state && app.state.geminiCatalog) || {};
        const exists = (catalog.models || []).some(function (m) {
          return m.id === shortModel;
        });
        uiState.customModel = exists ? "" : shortModel;
      }
      if (rs.temperature !== undefined && rs.temperature !== null && rs.temperature !== "") {
        uiState.temperature = String(rs.temperature);
      }
      if (rs.maxOutputTokens) {
        uiState.maxOutputTokens = String(rs.maxOutputTokens);
      }
      if (rs.thinkingLevel && ["default", "off", "minimal", "low", "medium", "high", "extra_high", "budget"].includes(String(rs.thinkingLevel).toLowerCase())) {
        uiState.thinkingMode = String(rs.thinkingLevel).toLowerCase();
      }
      if (rs.thinkingBudget !== undefined && rs.thinkingBudget !== null) {
        uiState.thinkingBudget = Number(rs.thinkingBudget) || 0;
      }
    }
    populateSelectors();
  }

  function enterNewChat() {
    if (isSending) return;
    active = true;
    isDraftNew = true;
    pendingAttachments = [];
    hideError();
    renderPendingAttachments();
    syncFromSettings();
    uiState.systemInstruction = "";
    uiState.customModel = "";

    app.state.activeChatId = null;
    app.state.activeChatItem = null;
    app.state.activeChatData = null;
    app.state.activePins = [];
    app.state.activeTags = { by_msg: {}, counts: {} };
    app.setTitleBarText(t("newChat"));
    el("btn-open-media").disabled = true;
    el("btn-edit-mode").disabled = true;
    el("btn-export-md").disabled = true;
    el("reader-banner").classList.add("hidden");
    el("reader-welcome").classList.add("hidden");
    el("reader-loading").classList.add("hidden");

    const content = el("reader-content");
    content.replaceChildren();
    const empty = document.createElement("div");
    empty.className = "reader-welcome";
    empty.style.minHeight = "260px";
    const h2 = document.createElement("h2");
    h2.textContent = t("cmNewChatTitle");
    const p = document.createElement("p");
    p.textContent = t("cmNewChatSub");
    empty.appendChild(h2);
    empty.appendChild(p);
    content.appendChild(empty);
    content.classList.remove("hidden");

    app.renderChatList();
    app.renderIndex();
    showModeShells();
    populateSelectors();
    el("cm-input").focus();
  }

  function enterFromCurrentChat() {
    if (isSending) return;
    if (!app.state.activeChatData) {
      enterNewChat();
      return;
    }
    active = true;
    isDraftNew = false;
    hideError();
    syncFromSettings();
    applyChatContextToControls();
    showModeShells();
    el("cm-input").focus();
  }

  function toggleChatMode() {
    if (isSending) return;
    if (active) {
      exitChatMode();
    } else {
      enterFromCurrentChat();
    }
  }

  function exitChatMode() {
    if (isSending) return;
    active = false;
    isDraftNew = false;
    hideError();
    showModeShells();
    if (!app.state.activeChatData) {
      el("reader-content").classList.add("hidden");
      el("reader-welcome").classList.remove("hidden");
      app.setTitleBarText("AI Studio Local Reader");
    }
  }

  function onExternalChatOpened() {
    if (!active) return;
    isDraftNew = false;
    hideError();
    applyChatContextToControls();
    showModeShells();
  }

  function setSendingState(sending) {
    isSending = sending;
    const btn = el("cm-send-btn");
    const txt = el("cm-send-btn-text");
    const input = el("cm-input");
    if (btn && txt) {
      if (sending) {
        btn.classList.add("stop");
        txt.textContent = uiState.stream ? t("cmStop") : t("cmSending");
        btn.disabled = !uiState.stream;
      } else {
        btn.classList.remove("stop");
        txt.textContent = t("cmSend");
        btn.disabled = false;
      }
    }
    if (input) input.disabled = sending;
  }

  async function cancelActiveStream() {
    if (!activeStreamId) return;
    try {
      await app.api("/api/chat_mode/cancel", {
        method: "POST",
        body: { stream_id: activeStreamId },
      });
    } catch (_) {}
  }

  function createLiveCards(promptText, atts) {
    const content = el("reader-content");
    if (isDraftNew) {
      content.replaceChildren();
    }
    content.classList.remove("hidden");
    el("reader-welcome").classList.add("hidden");

    const userCard = document.createElement("article");
    userCard.className = "msg-card role-user";
    const uHdr = document.createElement("div");
    uHdr.className = "msg-header";
    const uRole = document.createElement("span");
    uRole.className = "msg-role-label";
    uRole.textContent = t("userRole");
    uHdr.appendChild(uRole);
    userCard.appendChild(uHdr);

    if (atts && atts.length) {
      const attWrap = document.createElement("div");
      attWrap.className = "msg-attachments";
      for (const a of atts) {
        const chip = document.createElement("span");
        chip.className = "att-chip";
        chip.textContent = a.name;
        attWrap.appendChild(chip);
      }
      userCard.appendChild(attWrap);
    }

    if (promptText.trim()) {
      const uBody = document.createElement("div");
      uBody.className = "md-body";
      window.renderMarkdownBlocks(uBody, promptText, { smartCollapseCode: app.state.settings.smart_collapse_code !== false });
      userCard.appendChild(uBody);
    }

    const modelCard = document.createElement("article");
    modelCard.className = "msg-card role-model";
    const mHdr = document.createElement("div");
    mHdr.className = "msg-header";
    const mStart = document.createElement("div");
    mStart.className = "msg-header-start";
    const mRole = document.createElement("span");
    mRole.className = "msg-role-label";
    mRole.textContent = t("modelRole");
    const mState = document.createElement("span");
    mState.className = "msg-meta-item";
    mState.textContent = uiState.stream ? t("cmStreaming") : t("cmWaiting");
    mStart.appendChild(mRole);
    mStart.appendChild(mState);
    mHdr.appendChild(mStart);
    modelCard.appendChild(mHdr);

    const thoughtPanel = document.createElement("div");
    thoughtPanel.className = "aifr-thought-panel hidden";
    const tHdr = document.createElement("div");
    tHdr.className = "aifr-thought-header";
    tHdr.innerHTML = '<div class="aifr-thought-title-wrap"><span>' + t("thoughts") + '</span></div>';
    const tBody = document.createElement("div");
    tBody.className = "aifr-thought-body";
    thoughtPanel.appendChild(tHdr);
    thoughtPanel.appendChild(tBody);
    modelCard.appendChild(thoughtPanel);

    const liveAtts = document.createElement("div");
    liveAtts.className = "msg-attachments hidden";
    modelCard.appendChild(liveAtts);

    const mBody = document.createElement("div");
    mBody.className = "md-body";
    const spin = document.createElement("div");
    spin.className = "spinner";
    spin.style.width = "18px";
    spin.style.height = "18px";
    mBody.appendChild(spin);
    modelCard.appendChild(mBody);

    content.appendChild(userCard);
    content.appendChild(modelCard);

    const scroller = el("reader-scroll");
    scroller.scrollTop = scroller.scrollHeight;

    return {
      userCard: userCard,
      modelCard: modelCard,
      mState: mState,
      thoughtPanel: thoughtPanel,
      tBody: tBody,
      liveAtts: liveAtts,
      mBody: mBody,
    };
  }

  async function finalizeWithServerState(payload) {
    app.state.activeChatId = payload.item.id;
    app.state.activeChatItem = payload.item;
    app.state.activeChatData = payload.chat;
    if (payload.pins) app.state.activePins = payload.pins;
    if (payload.tags) app.state.activeTags = payload.tags;
    if (payload.usage_snapshot) app.state.geminiUsage = payload.usage_snapshot;
    isDraftNew = false;

    el("btn-open-media").disabled = false;
    el("btn-edit-mode").disabled = false;
    el("btn-export-md").disabled = false;
    app.setTitleBarText(payload.item.effective_name || payload.item.file_name);

    await app.prepareServerMarkdown(payload.chat);
    app.renderActiveChat();
    syncChipButtons();

    const scroller = el("reader-scroll");
    scroller.scrollTop = scroller.scrollHeight;

    await app.refreshDrivesAndList();
  }

  async function sendMessage() {
    if (isSending) {
      await cancelActiveStream();
      return;
    }
    hideError();

    const apiKey = String((app.state.settings && app.state.settings.gemini_api_key) || "").trim();
    if (!apiKey) {
      showError(t("cmMissingApiKey"), true);
      return;
    }

    const inputEl = el("cm-input");
    const promptText = inputEl.value;
    const attsSnapshot = pendingAttachments.slice();
    if (!promptText.trim() && !attsSnapshot.length) return;

    const modelId = getSelectedModelId();
    const body = {
      source_chat_id: isDraftNew ? "" : (app.state.activeChatId || ""),
      prompt: promptText,
      attachments: attsSnapshot.map(function (a) {
        return {
          name: a.name,
          mimeType: a.mimeType,
          dataBase64: a.dataBase64,
        };
      }),
      model: modelId,
      stream: uiState.stream,
      stream_id: "st_" + Date.now() + "_" + Math.floor(Math.random() * 10000),
      system_instruction: el("cm-sys-input").value,
      thinking_mode: uiState.thinkingMode,
      thinking_budget: Number(uiState.thinkingBudget || 0),
      temperature: el("cm-temp-input").value.trim(),
      max_output_tokens: el("cm-max-tokens-input").value.trim(),
      tools: {
        google_search: uiState.toolSearch,
        url_context: uiState.toolUrlContext,
        code_execution: uiState.toolCodeExecution,
      },
      hidden_context: uiState.hiddenContext,
    };

    app.updateSettings({
      chat_default_model: modelId,
      chat_stream_enabled: uiState.stream,
      chat_thinking_mode: uiState.thinkingMode,
      chat_thinking_budget: Number(uiState.thinkingBudget || 0),
      chat_temperature: el("cm-temp-input").value.trim(),
      chat_max_output_tokens: Number(el("cm-max-tokens-input").value.trim() || 0),
      chat_tool_search: uiState.toolSearch,
      chat_tool_url_context: uiState.toolUrlContext,
      chat_tool_code_execution: uiState.toolCodeExecution,
      chat_hidden_context: uiState.hiddenContext,
    }).catch(function () {});

    inputEl.value = "";
    autoResizeInput();
    pendingAttachments = [];
    renderPendingAttachments();
    setSendingState(true);
    activeStreamId = body.stream_id;

    const live = createLiveCards(promptText, attsSnapshot);

    try {
      if (!uiState.stream) {
        const res = await app.api("/api/chat_mode/send", { method: "POST", body: body });
        await finalizeWithServerState(res);
      } else {
        activeAbortCtrl = new AbortController();
        const resp = await fetch("/api/chat_mode/send", {
          method: "POST",
          credentials: "same-origin",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(body),
          signal: activeAbortCtrl.signal,
        });
        if (!resp.ok) {
          const errData = await resp.json().catch(function () { return {}; });
          throw new Error(errData.error || "Request failed (" + resp.status + ")");
        }

        const reader = resp.body.getReader();
        const decoder = new TextDecoder("utf-8");
        let buffer = "";
        let accThought = "";
        let accText = "";
        let paintTimer = null;
        let finalized = false;

        function schedulePaint() {
          if (paintTimer) return;
          paintTimer = setTimeout(function () {
            paintTimer = null;
            if (accThought) {
              live.thoughtPanel.classList.remove("hidden");
              live.tBody.textContent = accThought;
              live.tBody.dir = window.detectBlockDir(accThought);
            }
            if (accText) {
              live.mBody.replaceChildren();
              window.renderMarkdownBlocks(live.mBody, accText, {
                smartCollapseCode: app.state.settings.smart_collapse_code !== false,
              });
            }
            const scroller = el("reader-scroll");
            if (scroller.scrollHeight - scroller.scrollTop - scroller.clientHeight < 220) {
              scroller.scrollTop = scroller.scrollHeight;
            }
          }, 90);
        }

        while (true) {
          const chunk = await reader.read();
          if (chunk.done) break;
          buffer += decoder.decode(chunk.value, { stream: true });
          const blocks = buffer.split(/\r?\n\r?\n/);
          buffer = blocks.pop() || "";

          for (const block of blocks) {
            const lines = block.split(/\r?\n/);
            for (const line of lines) {
              if (!line.startsWith("data:")) continue;
              const jsonStr = line.slice(5).trim();
              if (!jsonStr) continue;
              let ev;
              try {
                ev = JSON.parse(jsonStr);
              } catch (_) {
                continue;
              }

              if (ev.event === "init") {
                app.state.activeChatId = ev.item.id;
                app.state.activeChatItem = ev.item;
                app.state.activeChatData = ev.chat;
                isDraftNew = false;
                app.setTitleBarText(ev.item.effective_name || ev.item.file_name);
                syncChipButtons();
                app.refreshDrivesAndList();
              } else if (ev.event === "thought") {
                accThought += ev.delta || "";
                schedulePaint();
              } else if (ev.event === "text") {
                accText += ev.delta || "";
                schedulePaint();
              } else if (ev.event === "tool" && ev.attachment) {
                live.liveAtts.classList.remove("hidden");
                const chip = document.createElement("span");
                chip.className = "att-chip";
                chip.textContent = ev.attachment.name || ev.attachment.type;
                live.liveAtts.appendChild(chip);
              } else if (ev.event === "done" || ev.event === "cancelled") {
                finalized = true;
                if (paintTimer) {
                  clearTimeout(paintTimer);
                  paintTimer = null;
                }
                await finalizeWithServerState(ev);
              } else if (ev.event === "error") {
                finalized = true;
                if (paintTimer) {
                  clearTimeout(paintTimer);
                  paintTimer = null;
                }
                if (ev.usage_snapshot) app.state.geminiUsage = ev.usage_snapshot;
                live.modelCard.remove();
                showError(ev.message || "API Error", Number(ev.code) === 403 || Number(ev.code) === 400);
              }
            }
          }
        }

        if (!finalized && paintTimer) {
          clearTimeout(paintTimer);
        }
      }
    } catch (err) {
      live.modelCard.remove();
      if (!app.state.activeChatData) {
        live.userCard.remove();
        inputEl.value = promptText;
        pendingAttachments = attsSnapshot;
        renderPendingAttachments();
        autoResizeInput();
      } else {
        app.renderActiveChat();
      }
      const errMsg = err && err.message ? err.message : String(err);
      showError(errMsg, /api key|403|not set/i.test(errMsg));
    } finally {
      activeStreamId = "";
      activeAbortCtrl = null;
      setSendingState(false);
    }
  }

  function bindUi() {
    el("cm-model").addEventListener("change", function (e) {
      const isCustom = e.target.value === "__custom__";
      el("cm-custom-model").classList.toggle("hidden", !isCustom);
      if (!isCustom) uiState.model = e.target.value;
    });
    el("cm-thinking").addEventListener("change", function (e) {
      uiState.thinkingMode = e.target.value;
      el("cm-thinking-budget").classList.toggle("hidden", uiState.thinkingMode !== "budget");
    });
    el("cm-thinking-budget").addEventListener("change", function (e) {
      uiState.thinkingBudget = Math.max(0, Number(e.target.value || 0));
    });
    el("cm-sys-input").addEventListener("input", function (e) {
      uiState.systemInstruction = e.target.value;
      syncChipButtons();
    });
    el("cm-btn-stream").addEventListener("click", function () {
      uiState.stream = !uiState.stream;
      syncChipButtons();
    });
    el("cm-btn-search").addEventListener("click", function () {
      uiState.toolSearch = !uiState.toolSearch;
      syncChipButtons();
    });
    el("cm-btn-url").addEventListener("click", function () {
      uiState.toolUrlContext = !uiState.toolUrlContext;
      syncChipButtons();
    });
    el("cm-btn-code").addEventListener("click", function () {
      uiState.toolCodeExecution = !uiState.toolCodeExecution;
      syncChipButtons();
    });
    el("cm-btn-hidden-ctx").addEventListener("click", function () {
      uiState.hiddenContext = !uiState.hiddenContext;
      syncChipButtons();
    });
    el("cm-btn-sys").addEventListener("click", function () {
      uiState.sysOpen = !uiState.sysOpen;
      el("cm-sys-panel").classList.toggle("hidden", !uiState.sysOpen);
      syncChipButtons();
    });
    el("cm-btn-usage").addEventListener("click", function () {
      window.Modals.openSettings(app, "api_usage");
    });
    el("cm-btn-exit").addEventListener("click", exitChatMode);

    el("cm-error-dismiss").addEventListener("click", hideError);
    el("cm-error-open-settings").addEventListener("click", function () {
      window.Modals.openSettings(app, "api_usage");
    });

    el("cm-btn-attach").addEventListener("click", function () {
      el("cm-file-input").click();
    });
    el("cm-file-input").addEventListener("change", function (e) {
      addFiles(e.target.files);
      e.target.value = "";
    });

    const inputEl = el("cm-input");
    inputEl.addEventListener("input", autoResizeInput);
    inputEl.addEventListener("keydown", function (e) {
      if (e.key === "Enter" && !e.shiftKey && !e.isComposing) {
        e.preventDefault();
        sendMessage();
      }
    });
    inputEl.addEventListener("paste", function (e) {
      const items = e.clipboardData && e.clipboardData.items;
      if (!items) return;
      const pastedFiles = [];
      for (const item of items) {
        if (item.kind === "file") {
          const f = item.getAsFile();
          if (f) pastedFiles.push(f);
        }
      }
      if (pastedFiles.length) {
        e.preventDefault();
        addFiles(pastedFiles);
      }
    });

    el("cm-send-btn").addEventListener("click", sendMessage);

    const pane = el("reader-pane");
    const dropOverlay = el("cm-drop-overlay");
    pane.addEventListener("dragenter", function (e) {
      if (!active || !e.dataTransfer || !e.dataTransfer.types.includes("Files")) return;
      e.preventDefault();
      dragDepth++;
      dropOverlay.classList.remove("hidden");
    });
    pane.addEventListener("dragover", function (e) {
      if (!active || !e.dataTransfer || !e.dataTransfer.types.includes("Files")) return;
      e.preventDefault();
    });
    pane.addEventListener("dragleave", function () {
      if (!active) return;
      dragDepth = Math.max(0, dragDepth - 1);
      if (dragDepth === 0) dropOverlay.classList.add("hidden");
    });
    pane.addEventListener("drop", function (e) {
      if (!active) return;
      e.preventDefault();
      dragDepth = 0;
      dropOverlay.classList.add("hidden");
      if (e.dataTransfer && e.dataTransfer.files && e.dataTransfer.files.length) {
        addFiles(e.dataTransfer.files);
      }
    });
  }

  function init(appInstance) {
    app = appInstance;
    syncFromSettings();
    bindUi();
    populateSelectors();
    showModeShells();
  }

  function isActive() {
    return active;
  }

  return {
    init: init,
    isActive: isActive,
    enterNewChat: enterNewChat,
    enterFromCurrentChat: enterFromCurrentChat,
    toggleChatMode: toggleChatMode,
    exitChatMode: exitChatMode,
    onExternalChatOpened: onExternalChatOpened,
    populateSelectors: populateSelectors,
  };
})();
