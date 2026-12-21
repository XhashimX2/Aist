window.Modals = (function () {
  let dlPollTimer = null;

  function stopDlPolling() {
    if (dlPollTimer) {
      clearInterval(dlPollTimer);
      dlPollTimer = null;
    }
  }

  function closeModal() {
    stopDlPolling();
    const root = document.getElementById("modal-root");
    root.classList.add("hidden");
    root.replaceChildren();
  }

  function openCard(titleText, sizeClass) {
    const root = document.getElementById("modal-root");
    root.replaceChildren();
    const card = document.createElement("div");
    card.className = "modal-card" + (sizeClass ? " " + sizeClass : "");

    const header = document.createElement("div");
    header.className = "modal-header";
    const h3 = document.createElement("h3");
    h3.textContent = titleText;
    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "icon-btn small";
    closeBtn.appendChild(window.createSvgIcon(window.SVG_ICONS.close, 18));
    closeBtn.addEventListener("click", closeModal);
    header.appendChild(h3);
    header.appendChild(closeBtn);

    const body = document.createElement("div");
    body.className = "modal-body";

    const footer = document.createElement("div");
    footer.className = "modal-footer";

    card.appendChild(header);
    card.appendChild(body);
    card.appendChild(footer);
    root.appendChild(card);
    root.classList.remove("hidden");

    root.onclick = function (e) {
      if (e.target === root) closeModal();
    };
    return { card: card, body: body, footer: footer };
  }

  function makeToggleRow(title, desc, checked, onChange) {
    const row = document.createElement("div");
    row.className = "setting-group";
    const left = document.createElement("div");
    const lbl = document.createElement("div");
    lbl.className = "setting-label";
    lbl.textContent = title;
    left.appendChild(lbl);
    if (desc) {
      const d = document.createElement("div");
      d.className = "setting-desc";
      d.textContent = desc;
      left.appendChild(d);
    }
    const input = document.createElement("input");
    input.type = "checkbox";
    input.checked = !!checked;
    input.addEventListener("change", function () {
      onChange(input.checked);
    });
    row.appendChild(left);
    row.appendChild(input);
    return row;
  }

  function formatCountdown(secs) {
    const s = Math.max(0, Number(secs || 0));
    const h = Math.floor(s / 3600);
    const m = Math.floor((s % 3600) / 60);
    const rem = s % 60;
    return h + "h " + m + "m " + rem + "s";
  }

  function openSettings(app, initialTab) {
    const t = app.t;
    const modal = openCard(t("settings"), "wide");
    modal.body.style.padding = "0";
    const layout = document.createElement("div");
    layout.className = "settings-layout";
    const nav = document.createElement("div");
    nav.className = "settings-nav";
    const content = document.createElement("div");
    content.className = "settings-content";
    layout.appendChild(nav);
    layout.appendChild(content);
    modal.body.appendChild(layout);

    const tabs = [
      { id: "general", label: t("tabGeneral") },
      { id: "fonts", label: t("tabFonts") },
      { id: "folders", label: t("tabFolders") },
      { id: "reading", label: t("tabReading") },
      { id: "attachments", label: t("tabAttachments") },
      { id: "api_usage", label: t("tabApiUsage") },
      { id: "shortcuts", label: t("tabShortcuts") },
    ];
    let activeTab = initialTab || "general";

    function renderTab() {
      nav.replaceChildren();
      for (const tab of tabs) {
        const b = document.createElement("button");
        b.type = "button";
        b.className = "settings-tab" + (tab.id === activeTab ? " active" : "");
        b.textContent = tab.label;
        b.addEventListener("click", function () {
          activeTab = tab.id;
          renderTab();
        });
        nav.appendChild(b);
      }

      content.replaceChildren();
      const s = app.state.settings;

      if (activeTab === "general") {
        const langRow = document.createElement("div");
        langRow.className = "setting-group";
        langRow.innerHTML = '<div><div class="setting-label">Language / اللغة</div><div class="setting-desc">Switches UI text and full RTL/LTR direction</div></div>';
        const langSel = document.createElement("select");
        langSel.className = "select-input";
        langSel.innerHTML = '<option value="en">English (LTR)</option><option value="ar">العربية (RTL)</option>';
        langSel.value = s.language;
        langSel.addEventListener("change", async function () {
          await app.updateSettings({ language: langSel.value });
          openSettings(app, activeTab);
        });
        langRow.appendChild(langSel);
        content.appendChild(langRow);

        const themeRow = document.createElement("div");
        themeRow.className = "setting-group";
        themeRow.innerHTML = '<div><div class="setting-label">Theme</div><div class="setting-desc">Dark AI Studio style or clean Light mode</div></div>';
        const themeSel = document.createElement("select");
        themeSel.className = "select-input";
        themeSel.innerHTML = '<option value="dark">Dark</option><option value="light">Light</option>';
        themeSel.value = s.theme;
        themeSel.addEventListener("change", function () {
          app.updateSettings({ theme: themeSel.value });
        });
        themeRow.appendChild(themeSel);
        content.appendChild(themeRow);

        content.appendChild(
          makeToggleRow(
            "Auto-refresh in background",
            "Off by default. When enabled, scans Drive folders automatically.",
            s.auto_refresh,
            function (val) {
              app.updateSettings({ auto_refresh: val });
            }
          )
        );

        const intRow = document.createElement("div");
        intRow.className = "setting-group";
        intRow.innerHTML = '<div><div class="setting-label">Auto-refresh interval (seconds)</div></div>';
        const intInput = document.createElement("input");
        intInput.type = "number";
        intInput.className = "text-input";
        intInput.style.maxWidth = "110px";
        intInput.min = "10";
        intInput.max = "3600";
        intInput.value = String(s.auto_refresh_interval_sec || 30);
        intInput.addEventListener("change", function () {
          app.updateSettings({ auto_refresh_interval_sec: Number(intInput.value || 30) });
        });
        intRow.appendChild(intInput);
        content.appendChild(intRow);

        const sortRow = document.createElement("div");
        sortRow.className = "setting-group";
        sortRow.innerHTML = '<div><div class="setting-label">Default sort order</div></div>';
        const sortSel = document.createElement("select");
        sortSel.className = "select-input";
        sortSel.innerHTML =
          '<option value="last_desc">' + t("sortLastDesc") + "</option>" +
          '<option value="last_asc">' + t("sortLastAsc") + "</option>" +
          '<option value="first_desc">' + t("sortFirstDesc") + "</option>" +
          '<option value="first_asc">' + t("sortFirstAsc") + "</option>" +
          '<option value="name_asc">' + t("sortNameAsc") + "</option>";
        sortSel.value = s.default_sort || "last_desc";
        sortSel.addEventListener("change", function () {
          app.updateSettings({ default_sort: sortSel.value });
        });
        sortRow.appendChild(sortSel);
        content.appendChild(sortRow);
      } else if (activeTab === "fonts") {
        const fontRow = document.createElement("div");
        fontRow.className = "setting-group";
        fontRow.innerHTML = '<div><div class="setting-label">Chat Font</div><div class="setting-desc">Applies live to chat reading pane</div></div>';
        const fontSel = document.createElement("select");
        fontSel.className = "select-input";
        for (const f of app.state.fonts) {
          const opt = document.createElement("option");
          opt.value = f.id;
          opt.textContent = f.name;
          fontSel.appendChild(opt);
        }
        fontSel.value = s.font_id || "inter";

        const sizeRow = document.createElement("div");
        sizeRow.className = "setting-group";
        sizeRow.innerHTML = '<div><div class="setting-label">Font Size (px)</div><div class="setting-desc">Shortcut: Ctrl + / -</div></div>';
        const sizeInput = document.createElement("input");
        sizeInput.type = "range";
        sizeInput.min = "10";
        sizeInput.max = "26";
        sizeInput.value = String(s.font_size || 14);
        const sizeVal = document.createElement("span");
        sizeVal.style.minWidth = "40px";
        sizeVal.textContent = (s.font_size || 14) + "px";
        const sizeWrap = document.createElement("div");
        sizeWrap.style.display = "flex";
        sizeWrap.style.alignItems = "center";
        sizeWrap.style.gap = "8px";
        sizeWrap.appendChild(sizeInput);
        sizeWrap.appendChild(sizeVal);
        sizeRow.appendChild(sizeWrap);

        const preview = document.createElement("div");
        preview.className = "font-preview-card";
        const pTitle = document.createElement("div");
        pTitle.className = "muted-text";
        pTitle.textContent = t("previewLabel");
        const pEn = document.createElement("div");
        const pAr = document.createElement("div");
        pAr.dir = "rtl";

        function refreshPreview() {
          const fObj = app.state.fonts.find(function (x) {
            return x.id === fontSel.value;
          }) || app.state.fonts[0];
          const sz = Number(sizeInput.value || 14);
          sizeVal.textContent = sz + "px";
          pEn.style.fontFamily = fObj.css;
          pEn.style.fontSize = sz + "px";
          pEn.textContent = fObj.sampleEn;
          pAr.style.fontFamily = fObj.css;
          pAr.style.fontSize = sz + "px";
          pAr.textContent = fObj.sampleAr;
        }

        fontSel.addEventListener("change", refreshPreview);
        sizeInput.addEventListener("input", refreshPreview);
        const applyBtn = document.createElement("button");
        applyBtn.type = "button";
        applyBtn.className = "btn-primary small";
        applyBtn.textContent = t("save");
        applyBtn.addEventListener("click", function () {
          app.updateSettings({ font_id: fontSel.value, font_size: Number(sizeInput.value) });
        });

        fontRow.appendChild(fontSel);
        preview.appendChild(pTitle);
        preview.appendChild(pEn);
        preview.appendChild(pAr);
        preview.appendChild(applyBtn);

        content.appendChild(fontRow);
        content.appendChild(sizeRow);
        content.appendChild(preview);
        refreshPreview();
      } else if (activeTab === "folders") {
        const seedGrp = document.createElement("div");
        seedGrp.style.marginBottom = "16px";
        seedGrp.innerHTML = '<div class="setting-label">Silent Local Mirror / Seed Folder</div><div class="setting-desc">Hidden from lists. Used silently if name + size + modified date match exactly.</div>';
        const seedRow = document.createElement("div");
        seedRow.style.display = "flex";
        seedRow.style.gap = "6px";
        seedRow.style.marginTop = "8px";
        const seedInput = document.createElement("input");
        seedInput.type = "text";
        seedInput.className = "text-input";
        seedInput.dir = "ltr";
        seedInput.value = s.seed_folder || "";
        const seedPick = document.createElement("button");
        seedPick.type = "button";
        seedPick.className = "btn-secondary small";
        seedPick.textContent = "Browse";
        seedPick.addEventListener("click", async function () {
          const res = await app.api("/api/os/pick_folder", { method: "POST", body: {} });
          if (res.folder) seedInput.value = res.folder;
        });
        const seedSave = document.createElement("button");
        seedSave.type = "button";
        seedSave.className = "btn-primary small";
        seedSave.textContent = t("save");
        seedSave.addEventListener("click", function () {
          app.updateSettings({ seed_folder: seedInput.value.trim() });
        });
        seedRow.appendChild(seedInput);
        seedRow.appendChild(seedPick);
        seedRow.appendChild(seedSave);
        seedGrp.appendChild(seedRow);
        content.appendChild(seedGrp);

        const detTitle = document.createElement("div");
        detTitle.className = "setting-label";
        detTitle.textContent = "Detected Google AI Studio Folders";
        content.appendChild(detTitle);
        const detList = document.createElement("div");
        detList.className = "folder-list";
        if (!app.state.scanFolders.length) {
          detList.innerHTML = '<div class="muted-text">No folders detected yet. Press Refresh.</div>';
        } else {
          for (const f of app.state.scanFolders) {
            const fr = document.createElement("div");
            fr.className = "folder-row";
            fr.textContent = f;
            detList.appendChild(fr);
          }
        }
        content.appendChild(detList);

        const custWrap = document.createElement("div");
        custWrap.style.marginTop = "18px";
        custWrap.innerHTML = '<div class="setting-label">Custom Extra Folders</div>';
        const custList = document.createElement("div");
        custList.className = "folder-list";
        const customs = s.custom_folders || [];
        for (const cf of customs) {
          const fr = document.createElement("div");
          fr.className = "folder-row";
          const sp = document.createElement("span");
          sp.textContent = cf;
          const delBtn = document.createElement("button");
          delBtn.type = "button";
          delBtn.className = "btn-danger small";
          delBtn.textContent = t("delete");
          delBtn.addEventListener("click", async function () {
            const next = customs.filter(function (x) {
              return x !== cf;
            });
            await app.updateSettings({ custom_folders: next });
            renderTab();
          });
          fr.appendChild(sp);
          fr.appendChild(delBtn);
          custList.appendChild(fr);
        }
        const addBtn = document.createElement("button");
        addBtn.type = "button";
        addBtn.className = "btn-secondary small";
        addBtn.style.marginTop = "10px";
        addBtn.textContent = "+ Add Custom Folder";
        addBtn.addEventListener("click", async function () {
          const res = await app.api("/api/os/pick_folder", { method: "POST", body: {} });
          if (res.folder && !customs.includes(res.folder)) {
            await app.updateSettings({ custom_folders: customs.concat([res.folder]) });
            await app.runScan();
            renderTab();
          }
        });
        custWrap.appendChild(custList);
        custWrap.appendChild(addBtn);
        content.appendChild(custWrap);
      } else if (activeTab === "reading") {
        content.appendChild(
          makeToggleRow("Show Thoughts", "Display model thinking blocks in chats", s.show_thoughts, function (v) {
            app.updateSettings({ show_thoughts: v });
          })
        );
        content.appendChild(
          makeToggleRow("Auto-expand Thoughts", "Open thought panels automatically", s.auto_expand_thoughts, function (v) {
            app.updateSettings({ auto_expand_thoughts: v });
          })
        );
        content.appendChild(
          makeToggleRow(
            "Smart Collapse Code Blocks",
            "Auto-collapse mostly English code fences; keep Arabic text fences expanded",
            s.smart_collapse_code,
            function (v) {
              app.updateSettings({ smart_collapse_code: v });
            }
          )
        );
      } else if (activeTab === "attachments") {
        content.appendChild(
          makeToggleRow(
            "Show Attachments in Sidebar",
            "Hidden by default. Shows files with extensions or starting with PASTE",
            s.show_attachments_in_list,
            function (v) {
              app.updateSettings({ show_attachments_in_list: v });
            }
          )
        );
        const modeRow = document.createElement("div");
        modeRow.className = "setting-group";
        modeRow.innerHTML = '<div><div class="setting-label">Inline Media Loading Mode</div><div class="setting-desc">Controls when embedded base64 images/audio are extracted</div></div>';
        const modeSel = document.createElement("select");
        modeSel.className = "select-input";
        modeSel.innerHTML =
          '<option value="on_click">Only when I click</option>' +
          '<option value="lazy_scroll">Lazy load when scrolling to it</option>' +
          '<option value="auto">Extract automatically on open</option>';
        modeSel.value = s.attachment_load_mode || "on_click";
        modeSel.addEventListener("change", function () {
          app.updateSettings({ attachment_load_mode: modeSel.value });
        });
        modeRow.appendChild(modeSel);
        content.appendChild(modeRow);
      } else if (activeTab === "api_usage") {
        const keyGrp = document.createElement("div");
        keyGrp.style.marginBottom = "14px";
        const keyLbl = document.createElement("div");
        keyLbl.className = "setting-label";
        keyLbl.textContent = "Gemini API Key";
        const keyDesc = document.createElement("div");
        keyDesc.className = "setting-desc";
        keyDesc.textContent = "Saved plainly in data/settings.json. Free tier content may be used by Google to improve products — avoid sensitive data.";
        const keyRow = document.createElement("div");
        keyRow.style.display = "flex";
        keyRow.style.gap = "6px";
        keyRow.style.marginTop = "8px";

        const keyInput = document.createElement("input");
        keyInput.type = "password";
        keyInput.className = "text-input";
        keyInput.dir = "ltr";
        keyInput.placeholder = "Paste key from https://aistudio.google.com/api-keys";
        keyInput.value = s.gemini_api_key || "";

        const eyeBtn = document.createElement("button");
        eyeBtn.type = "button";
        eyeBtn.className = "btn-secondary small";
        eyeBtn.textContent = "Show";
        eyeBtn.addEventListener("click", function () {
          const isPwd = keyInput.type === "password";
          keyInput.type = isPwd ? "text" : "password";
          eyeBtn.textContent = isPwd ? "Hide" : "Show";
        });

        const saveKeyBtn = document.createElement("button");
        saveKeyBtn.type = "button";
        saveKeyBtn.className = "btn-primary small";
        saveKeyBtn.textContent = t("save");
        saveKeyBtn.addEventListener("click", async function () {
          await app.updateSettings({ gemini_api_key: keyInput.value.trim() });
          app.toast("API Key saved");
        });

        const testBtn = document.createElement("button");
        testBtn.type = "button";
        testBtn.className = "btn-secondary small";
        testBtn.textContent = "Test & List Models";

        const testOut = document.createElement("div");
        testOut.className = "muted-text";
        testOut.style.marginTop = "6px";
        const modelsBox = document.createElement("div");
        modelsBox.className = "api-models-box hidden";

        testBtn.addEventListener("click", async function () {
          testOut.textContent = "Testing key (0 tokens used)...";
          modelsBox.classList.add("hidden");
          try {
            const res = await app.api("/api/gemini/models", {
              method: "POST",
              body: { api_key: keyInput.value.trim() },
            });
            const list = res.models || [];
            testOut.textContent = "Valid key — " + list.length + " generateContent models available.";
            modelsBox.textContent = list.map(function (m) {
              return m.id + "  (in: " + app.formatNumber(m.inputTokenLimit) + ", out: " + app.formatNumber(m.outputTokenLimit) + ")";
            }).join("\n");
            modelsBox.classList.remove("hidden");
          } catch (err) {
            testOut.textContent = "Error: " + (err.message || err);
          }
        });

        keyRow.appendChild(keyInput);
        keyRow.appendChild(eyeBtn);
        keyRow.appendChild(saveKeyBtn);
        keyRow.appendChild(testBtn);
        keyGrp.appendChild(keyLbl);
        keyGrp.appendChild(keyDesc);
        keyGrp.appendChild(keyRow);
        keyGrp.appendChild(testOut);
        keyGrp.appendChild(modelsBox);
        content.appendChild(keyGrp);

        const usageHeader = document.createElement("div");
        usageHeader.style.display = "flex";
        usageHeader.style.alignItems = "center";
        usageHeader.style.justifyContent = "space-between";
        usageHeader.style.marginTop = "18px";
        const uTitle = document.createElement("div");
        uTitle.className = "setting-label";
        uTitle.textContent = "Local Free-Tier Quota & Usage";
        const uBtns = document.createElement("div");
        uBtns.style.display = "flex";
        uBtns.style.gap = "6px";
        const refBtn = document.createElement("button");
        refBtn.type = "button";
        refBtn.className = "btn-secondary small";
        refBtn.textContent = "Refresh";
        const rstBtn = document.createElement("button");
        rstBtn.type = "button";
        rstBtn.className = "btn-danger small";
        rstBtn.textContent = "Reset Today";
        uBtns.appendChild(refBtn);
        uBtns.appendChild(rstBtn);
        usageHeader.appendChild(uTitle);
        usageHeader.appendChild(uBtns);
        content.appendChild(usageHeader);

        const usageBody = document.createElement("div");
        content.appendChild(usageBody);

        function paintUsage(snap) {
          if (!snap) {
            usageBody.innerHTML = '<div class="muted-text" style="margin-top:8px;">No usage data yet.</div>';
            return;
          }
          app.state.geminiUsage = snap;
          const tot = snap.totals || {};
          usageBody.replaceChildren();

          const resetNote = document.createElement("div");
          resetNote.className = "muted-text";
          resetNote.style.marginTop = "4px";
          resetNote.textContent =
            "Pacific Day: " + snap.day_key + " • Daily reset in " + formatCountdown(snap.seconds_to_reset);
          usageBody.appendChild(resetNote);

          const grid = document.createElement("div");
          grid.className = "dl-stats-grid";
          grid.innerHTML =
            '<div class="dl-stat-box"><div class="dl-stat-num">' + app.formatNumber(tot.requests || 0) + '</div><div class="dl-stat-lbl">Requests Today</div></div>' +
            '<div class="dl-stat-box"><div class="dl-stat-num">' + app.formatNumber(tot.errors || 0) + " / " + app.formatNumber(tot.errors_429 || 0) + '</div><div class="dl-stat-lbl">Errors / 429</div></div>' +
            '<div class="dl-stat-box"><div class="dl-stat-num">' + app.formatNumber(tot.input_tokens || 0) + '</div><div class="dl-stat-lbl">Input Tokens</div></div>' +
            '<div class="dl-stat-box"><div class="dl-stat-num">' + app.formatNumber((tot.output_tokens || 0) + (tot.thought_tokens || 0)) + '</div><div class="dl-stat-lbl">Out + Thought</div></div>';
          usageBody.appendChild(grid);

          const tableWrap = document.createElement("div");
          tableWrap.className = "usage-table-wrap";
          const table = document.createElement("table");
          table.className = "usage-table";
          table.innerHTML =
            "<thead><tr><th>Model</th><th>RPM</th><th>TPM</th><th>RPD</th><th>In</th><th>Thought</th><th>Out</th><th>429</th></tr></thead>";
          const tbody = document.createElement("tbody");

          function barHtml(used, limit) {
            if (!limit) return "";
            const pct = Math.min(100, Math.round((used / limit) * 100));
            const cls = pct >= 100 ? " full" : (pct >= 75 ? " warn" : "");
            return '<div class="usage-mini-bar"><div class="usage-mini-fill' + cls + '" style="width:' + pct + '%"></div></div>';
          }

          for (const row of snap.models || []) {
            const tr = document.createElement("tr");
            tr.innerHTML =
              '<td dir="ltr"><strong>' + row.id + '</strong></td>' +
              "<td>" + row.rpm_used + (row.rpm_limit ? " / " + row.rpm_limit : "") + barHtml(row.rpm_used, row.rpm_limit) + "</td>" +
              "<td>" + app.formatNumber(row.tpm_used) + (row.tpm_limit ? " / " + app.formatNumber(row.tpm_limit) : "") + barHtml(row.tpm_used, row.tpm_limit) + "</td>" +
              "<td>" + row.rpd_used + (row.rpd_limit ? " / " + row.rpd_limit : "") + barHtml(row.rpd_used, row.rpd_limit) + "</td>" +
              "<td>" + app.formatNumber(row.input_tokens) + "</td>" +
              "<td>" + app.formatNumber(row.thought_tokens) + "</td>" +
              "<td>" + app.formatNumber(row.output_tokens) + "</td>" +
              "<td>" + row.errors_429 + "</td>";
            tbody.appendChild(tr);
          }
          table.appendChild(tbody);
          tableWrap.appendChild(table);
          usageBody.appendChild(tableWrap);
        }

        refBtn.addEventListener("click", async function () {
          paintUsage(await app.api("/api/gemini/usage"));
        });
        rstBtn.addEventListener("click", async function () {
          paintUsage(await app.api("/api/gemini/usage/reset", { method: "POST", body: {} }));
          app.toast("Local usage counter reset");
        });

        paintUsage(app.state.geminiUsage);
        app.api("/api/gemini/usage").then(paintUsage).catch(function () {});
      } else if (activeTab === "shortcuts") {
        const list = [
          ["Alt + 1", "Jump to previous (upper) message"],
          ["Alt + 2", "Jump to next (lower) message"],
          ["Alt + A .. Z", "Toggle tag on active message (works in EN & AR layout)"],
          ["Ctrl + Alt + F / ب", "Chat-only fullscreen (ESC to exit)"],
          ["F11", "Windows app fullscreen"],
          ["Ctrl + Plus / Minus", "Increase / decrease chat font size"],
        ];
        for (const pair of list) {
          const r = document.createElement("div");
          r.className = "setting-group";
          r.innerHTML = "<span><kbd>" + pair[0] + '</kbd></span><span class="muted-text">' + pair[1] + "</span>";
          content.appendChild(r);
        }
      }
    }

    renderTab();
    const closeFooterBtn = document.createElement("button");
    closeFooterBtn.type = "button";
    closeFooterBtn.className = "btn-secondary";
    closeFooterBtn.textContent = t("close");
    closeFooterBtn.addEventListener("click", closeModal);
    modal.footer.appendChild(closeFooterBtn);
  }

  async function openDownloads(app) {
    const t = app.t;
    const modal = openCard(t("downloads"), "wide");

    const modeRow = document.createElement("div");
    modeRow.style.display = "flex";
    modeRow.style.flexWrap = "wrap";
    modeRow.style.gap = "10px";
    modeRow.style.alignItems = "center";

    const modeSel = document.createElement("select");
    modeSel.className = "select-input";
    modeSel.innerHTML =
      '<option value="last_n">Last N chats</option>' +
      '<option value="all">All chats</option>' +
      '<option value="manual">Manual selection (Shift+Click)</option>';

    const limitInput = document.createElement("input");
    limitInput.type = "number";
    limitInput.className = "text-input";
    limitInput.style.maxWidth = "95px";
    limitInput.min = "1";
    limitInput.value = "20";

    const driveSel = document.createElement("select");
    driveSel.className = "select-input";
    driveSel.innerHTML = '<option value="ALL">' + t("allDrives") + "</option>";
    for (const d of app.state.drives) {
      if (d.drive_letter === "LOCAL") continue;
      const opt = document.createElement("option");
      opt.value = d.drive_letter;
      opt.textContent = d.drive_letter + ": (" + d.chat_count + ")";
      driveSel.appendChild(opt);
    }

    const attChkLabel = document.createElement("label");
    attChkLabel.className = "check-label";
    const attChk = document.createElement("input");
    attChk.type = "checkbox";
    attChkLabel.appendChild(attChk);
    attChkLabel.appendChild(document.createTextNode("Include inline attachments"));

    const forceChkLabel = document.createElement("label");
    forceChkLabel.className = "check-label";
    const forceChk = document.createElement("input");
    forceChk.type = "checkbox";
    forceChkLabel.appendChild(forceChk);
    forceChkLabel.appendChild(document.createTextNode("Re-cache existing"));

    modeRow.appendChild(modeSel);
    modeRow.appendChild(limitInput);
    modeRow.appendChild(driveSel);
    modeRow.appendChild(attChkLabel);
    modeRow.appendChild(forceChkLabel);
    modal.body.appendChild(modeRow);

    const manualBox = document.createElement("div");
    manualBox.className = "hidden";
    manualBox.style.marginTop = "12px";
    const manualSearch = document.createElement("input");
    manualSearch.type = "text";
    manualSearch.className = "text-input";
    manualSearch.placeholder = "Filter chats for manual selection...";
    const manualCount = document.createElement("div");
    manualCount.className = "muted-text";
    manualCount.style.marginTop = "6px";
    const manualList = document.createElement("div");
    manualList.className = "manual-pick-list";
    manualBox.appendChild(manualSearch);
    const quickPickRow = document.createElement("div");
    quickPickRow.style.display = "flex";
    quickPickRow.style.gap = "6px";
    quickPickRow.style.marginTop = "6px";
    const pickUncachedBtn = document.createElement("button");
    pickUncachedBtn.type = "button";
    pickUncachedBtn.className = "btn-secondary small";
    pickUncachedBtn.textContent = "Select Uncached";
    pickUncachedBtn.addEventListener("click", function () {
      for (const c of allCandidates) {
        if (!c.is_cached) selectedIds.add(c.id);
      }
      renderManualRows();
    });
    const clearPickBtn = document.createElement("button");
    clearPickBtn.type = "button";
    clearPickBtn.className = "btn-ghost small";
    clearPickBtn.textContent = "Clear";
    clearPickBtn.addEventListener("click", function () {
      selectedIds.clear();
      renderManualRows();
    });
    quickPickRow.appendChild(pickUncachedBtn);
    quickPickRow.appendChild(clearPickBtn);
    manualBox.appendChild(quickPickRow);
    manualBox.appendChild(manualCount);
    manualBox.appendChild(manualList);
    modal.body.appendChild(manualBox);

    let allCandidates = [];
    const selectedIds = new Set();
    let lastPickedIdx = -1;

    async function loadManualList() {
      const res = await app.api(
        "/api/items?drive=" + encodeURIComponent(driveSel.value) + "&include_attachments=0&limit=5000&sort_by=" + encodeURIComponent(app.state.sortBy)
      );
      allCandidates = (res.items || []).filter(function (x) {
        return x.item_type === "chat";
      });
      renderManualRows();
    }

    function renderManualRows() {
      const q = manualSearch.value.trim().toLowerCase();
      const filtered = q
        ? allCandidates.filter(function (x) {
            return (x.effective_name || x.file_name).toLowerCase().includes(q);
          })
        : allCandidates;
      manualList.replaceChildren();
      manualCount.textContent = selectedIds.size + " selected / " + filtered.length + " shown (Hold Shift to select range)";
      filtered.forEach(function (item, idx) {
        const row = document.createElement("div");
        row.className = "manual-pick-row" + (selectedIds.has(item.id) ? " selected" : "");
        const cb = document.createElement("input");
        cb.type = "checkbox";
        cb.checked = selectedIds.has(item.id);
        const nameSpan = document.createElement("span");
        nameSpan.textContent = item.effective_name || item.file_name;
        nameSpan.style.flex = "1";
        nameSpan.dir = "auto";
        const driveTag = document.createElement("span");
        driveTag.className = "muted-text";
        driveTag.textContent = item.drive_letter + ":" + (item.is_cached ? " (cached)" : "");
        row.appendChild(cb);
        row.appendChild(nameSpan);
        row.appendChild(driveTag);
        row.addEventListener("click", function (e) {
          if (e.shiftKey && lastPickedIdx >= 0) {
            const lo = Math.min(lastPickedIdx, idx);
            const hi = Math.max(lastPickedIdx, idx);
            for (let k = lo; k <= hi; k++) {
              selectedIds.add(filtered[k].id);
            }
          } else {
            if (selectedIds.has(item.id)) selectedIds.delete(item.id);
            else selectedIds.add(item.id);
            lastPickedIdx = idx;
          }
          renderManualRows();
        });
        manualList.appendChild(row);
      });
    }

    modeSel.addEventListener("change", function () {
      limitInput.classList.toggle("hidden", modeSel.value !== "last_n");
      manualBox.classList.toggle("hidden", modeSel.value !== "manual");
      if (modeSel.value === "manual") loadManualList();
    });
    driveSel.addEventListener("change", function () {
      if (modeSel.value === "manual") loadManualList();
    });
    manualSearch.addEventListener("input", renderManualRows);

    const statusPanel = document.createElement("div");
    statusPanel.style.marginTop = "18px";
    const statusLine = document.createElement("div");
    statusLine.style.fontWeight = "600";
    const curFileLine = document.createElement("div");
    curFileLine.className = "muted-text";
    curFileLine.style.marginTop = "4px";
    const pTrack = document.createElement("div");
    pTrack.className = "progress-track";
    const pFill = document.createElement("div");
    pFill.className = "progress-fill";
    pFill.style.width = "0%";
    pTrack.appendChild(pFill);

    const statsGrid = document.createElement("div");
    statsGrid.className = "dl-stats-grid";
    const errBox = document.createElement("div");
    errBox.className = "muted-text";
    errBox.style.marginTop = "8px";
    errBox.style.maxHeight = "90px";
    errBox.style.overflowY = "auto";

    statusPanel.appendChild(statusLine);
    statusPanel.appendChild(curFileLine);
    statusPanel.appendChild(pTrack);
    statusPanel.appendChild(statsGrid);
    statusPanel.appendChild(errBox);
    modal.body.appendChild(statusPanel);

    const startBtn = document.createElement("button");
    startBtn.type = "button";
    startBtn.className = "btn-primary";
    startBtn.textContent = "Start Download";

    const pauseBtn = document.createElement("button");
    pauseBtn.type = "button";
    pauseBtn.className = "btn-secondary";
    pauseBtn.textContent = "Pause";

    const cancelBtn = document.createElement("button");
    cancelBtn.type = "button";
    cancelBtn.className = "btn-danger";
    cancelBtn.textContent = "Stop";

    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "btn-ghost";
    closeBtn.textContent = t("close");
    closeBtn.addEventListener("click", closeModal);

    modal.footer.appendChild(startBtn);
    modal.footer.appendChild(pauseBtn);
    modal.footer.appendChild(cancelBtn);
    modal.footer.appendChild(closeBtn);

    function paintStatus(st) {
      const done = (st.completed || 0) + (st.skipped || 0) + (st.failed || 0);
      const total = st.total || 0;
      const pct = total > 0 ? Math.min(100, Math.round((done / total) * 100)) : 0;
      statusLine.textContent = "State: " + String(st.state || "idle").toUpperCase() + " — " + done + " / " + total + " (" + pct + "%)";
      curFileLine.textContent = st.current_name ? "Processing: " + st.current_name : "";
      pFill.style.width = pct + "%";
      statsGrid.innerHTML =
        '<div class="dl-stat-box"><div class="dl-stat-num">' + (st.completed || 0) + '</div><div class="dl-stat-lbl">Downloaded</div></div>' +
        '<div class="dl-stat-box"><div class="dl-stat-num">' + (st.seed_hits || 0) + '</div><div class="dl-stat-lbl">From Local Mirror</div></div>' +
        '<div class="dl-stat-box"><div class="dl-stat-num">' + (st.skipped || 0) + '</div><div class="dl-stat-lbl">Up to Date</div></div>' +
        '<div class="dl-stat-box"><div class="dl-stat-num">' + (st.failed || 0) + '</div><div class="dl-stat-lbl">Failed</div></div>';
      errBox.textContent = (st.errors || []).join("\n");

      const running = st.state === "running";
      const paused = st.state === "paused";
      startBtn.disabled = running || paused;
      pauseBtn.disabled = !running && !paused;
      pauseBtn.textContent = paused ? "Resume" : "Pause";
      cancelBtn.disabled = !running && !paused;
      app.updateDlDot(running || paused);
      if (st.state === "completed" || st.state === "cancelled") {
        app.reloadList(false);
      }
    }

    startBtn.addEventListener("click", async function () {
      const mode = modeSel.value;
      if (mode === "manual" && selectedIds.size === 0) {
        app.toast("Select at least one chat first.");
        return;
      }
      const res = await app.api("/api/download/start", {
        method: "POST",
        body: {
          mode: mode,
          limit_n: Number(limitInput.value || 20),
          chat_ids: Array.from(selectedIds),
          drive: driveSel.value,
          sort_by: app.state.sortBy,
          include_attachments: attChk.checked,
          force: forceChk.checked,
        },
      });
      if (res.status) paintStatus(res.status);
    });

    pauseBtn.addEventListener("click", async function () {
      const st = await app.api("/api/download/status");
      if (st.state === "running") {
        paintStatus(await app.api("/api/download/pause", { method: "POST", body: {} }));
      } else if (st.state === "paused") {
        paintStatus(await app.api("/api/download/resume", { method: "POST", body: {} }));
      }
    });

    cancelBtn.addEventListener("click", async function () {
      paintStatus(await app.api("/api/download/cancel", { method: "POST", body: {} }));
    });

    paintStatus(await app.api("/api/download/status"));
    dlPollTimer = setInterval(async function () {
      try {
        paintStatus(await app.api("/api/download/status"));
      } catch (_) {}
    }, 550);
  }

  async function openMediaGallery(app, chatId) {
    const t = app.t;
    const modal = openCard(t("mediaGallery"), "wide");
    const data = await app.api("/api/chats/" + encodeURIComponent(chatId) + "/media");
    const items = data.items || [];

    const tabsBar = document.createElement("div");
    tabsBar.className = "tag-filter-bar";
    const filterTypes = ["all", "image", "audio", "video", "youtube", "file"];
    let activeType = "all";

    const hasUnsaved = items.some(function (x) {
      return x.source === "inline" && !x.saved;
    });
    if (hasUnsaved) {
      const bar = document.createElement("div");
      bar.style.marginBottom = "12px";
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "btn-primary small";
      btn.textContent = t("loadMediaBtn");
      btn.addEventListener("click", async function () {
        await app.extractMediaForActiveChat();
        openMediaGallery(app, chatId);
      });
      bar.appendChild(btn);
      modal.body.appendChild(bar);
    }

    modal.body.appendChild(tabsBar);
    const grid = document.createElement("div");
    grid.className = "media-grid";
    modal.body.appendChild(grid);

    function renderGrid() {
      tabsBar.replaceChildren();
      for (const ft of filterTypes) {
        const b = document.createElement("button");
        b.type = "button";
        b.className = ft === activeType ? "btn-primary small" : "btn-secondary small";
        b.textContent = ft.toUpperCase();
        b.addEventListener("click", function () {
          activeType = ft;
          renderGrid();
        });
        tabsBar.appendChild(b);
      }

      grid.replaceChildren();
      const filtered = activeType === "all"
        ? items
        : items.filter(function (x) {
            return x.type === activeType || (activeType === "file" && x.type === "text");
          });
      if (!filtered.length) {
        grid.innerHTML = '<div class="muted-text">' + t("noMedia") + "</div>";
        return;
      }
      for (const m of filtered) {
        const tile = document.createElement("div");
        tile.className = "media-tile";
        const prev = document.createElement("div");
        prev.className = "media-tile-preview";
        if (m.type === "image" && m.url) {
          const img = document.createElement("img");
          img.src = m.url;
          img.loading = "lazy";
          prev.appendChild(img);
        } else if (m.type === "youtube" && m.thumbnail) {
          const img = document.createElement("img");
          img.src = m.thumbnail;
          img.loading = "lazy";
          prev.appendChild(img);
        } else if (m.type === "audio") {
          prev.appendChild(window.createSvgIcon(window.SVG_ICONS.audio, 36));
        } else if (m.type === "video") {
          prev.appendChild(window.createSvgIcon(window.SVG_ICONS.video, 36));
        } else {
          prev.appendChild(window.createSvgIcon(window.SVG_ICONS.file, 36));
        }
        const info = document.createElement("div");
        info.className = "media-tile-info";
        const nm = document.createElement("div");
        nm.className = "media-tile-name";
        nm.textContent = m.name || m.type;
        const sub = document.createElement("div");
        sub.className = "muted-text";
        sub.textContent = "Msg #" + (Number(m.msgIndex || 0) + 1);
        info.appendChild(nm);
        info.appendChild(sub);
        tile.appendChild(prev);
        tile.appendChild(info);

        tile.addEventListener("click", async function () {
          if (m.type === "image" && m.url) {
            app.openLightbox(m.url, m.name || "Image");
          } else if (m.source === "inline" && !m.saved) {
            await app.extractMediaForActiveChat();
            openMediaGallery(app, chatId);
          } else if (m.url && (m.type === "youtube" || m.source === "drive" || m.source === "uri")) {
            app.openExternalUrl(m.url);
          } else if (m.url && (m.type === "audio" || m.type === "video")) {
            closeModal();
            app.jumpToMessage(m.msgIndex);
          } else {
            closeModal();
            app.jumpToMessage(m.msgIndex);
          }
        });
        grid.appendChild(tile);
      }
    }

    renderGrid();
    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "btn-secondary";
    closeBtn.textContent = t("close");
    closeBtn.addEventListener("click", closeModal);
    modal.footer.appendChild(closeBtn);
  }

  async function openTagsHub(app) {
    const t = app.t;
    const modal = openCard(t("tagsHub"), "wide");
    let activeTag = "";

    const filterBar = document.createElement("div");
    filterBar.className = "tag-filter-bar";
    const listWrap = document.createElement("div");
    modal.body.appendChild(filterBar);
    modal.body.appendChild(listWrap);

    async function load() {
      const data = await app.api("/api/tags" + (activeTag ? "?tag=" + encodeURIComponent(activeTag) : ""));
      filterBar.replaceChildren();
      const allBtn = document.createElement("button");
      allBtn.type = "button";
      allBtn.className = !activeTag ? "btn-primary small" : "btn-secondary small";
      allBtn.textContent = "ALL";
      allBtn.addEventListener("click", function () {
        activeTag = "";
        load();
      });
      filterBar.appendChild(allBtn);
      for (const c of data.counts || []) {
        const b = document.createElement("button");
        b.type = "button";
        b.className = activeTag === c.tag ? "btn-primary small" : "btn-secondary small";
        const badge = document.createElement("span");
        badge.className = "tag-badge";
        badge.style.background = c.color;
        badge.textContent = c.tag.toUpperCase();
        b.appendChild(badge);
        b.appendChild(document.createTextNode(" " + c.count));
        b.addEventListener("click", function () {
          activeTag = activeTag === c.tag ? "" : c.tag;
          load();
        });
        filterBar.appendChild(b);
      }

      listWrap.replaceChildren();
      if (!(data.items || []).length) {
        listWrap.innerHTML = '<div class="muted-text">' + t("noTags") + "</div>";
        return;
      }
      for (const item of data.items) {
        const row = document.createElement("div");
        row.className = "tag-hub-row";
        const top = document.createElement("div");
        top.style.display = "flex";
        top.style.alignItems = "center";
        top.style.justifyContent = "space-between";
        top.style.marginBottom = "4px";
        const left = document.createElement("div");
        left.style.display = "flex";
        left.style.alignItems = "center";
        left.style.gap = "8px";
        const badge = document.createElement("span");
        badge.className = "tag-badge";
        badge.style.background = item.color;
        badge.textContent = item.tag.toUpperCase();
        const chatNm = document.createElement("strong");
        chatNm.textContent = item.chat_name;
        chatNm.dir = "auto";
        left.appendChild(badge);
        left.appendChild(chatNm);
        const right = document.createElement("span");
        right.className = "muted-text";
        right.textContent = item.drive_letter + ": • Msg #" + (Number(item.msg_index) + 1) + (item.msg_time ? " • " + app.formatDateTime(item.msg_time) : "");
        top.appendChild(left);
        top.appendChild(right);

        const prev = document.createElement("div");
        prev.className = "muted-text";
        prev.dir = "auto";
        prev.textContent = item.preview || "";

        row.appendChild(top);
        row.appendChild(prev);
        row.addEventListener("click", async function () {
          closeModal();
          await app.openChat(item.chat_id, Number(item.msg_index));
        });
        listWrap.appendChild(row);
      }
    }

    await load();
    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "btn-secondary";
    closeBtn.textContent = t("close");
    closeBtn.addEventListener("click", closeModal);
    modal.footer.appendChild(closeBtn);
  }

  async function openBranches(app, chatId) {
    const t = app.t;
    const modal = openCard(t("showBranches"), "narrow");
    const data = await app.api("/api/items/" + encodeURIComponent(chatId) + "/branches");
    const list = data.branches || [];
    if (!list.length) {
      modal.body.innerHTML = '<div class="muted-text">No branches found.</div>';
    } else {
      for (const b of list) {
        const row = document.createElement("div");
        row.className = "tag-hub-row";
        row.style.display = "flex";
        row.style.justifyContent = "space-between";
        row.style.alignItems = "center";
        const nm = document.createElement("div");
        nm.dir = "auto";
        nm.textContent = (b.is_current ? "• " : "") + (b.effective_name || b.file_name);
        nm.style.fontWeight = b.is_current ? "700" : "400";
        const meta = document.createElement("span");
        meta.className = "muted-text";
        meta.textContent = b.drive_letter + (b.is_cached ? " • Cached" : "");
        row.appendChild(nm);
        row.appendChild(meta);
        row.addEventListener("click", function () {
          closeModal();
          app.openChat(b.id);
        });
        modal.body.appendChild(row);
      }
    }
    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "btn-secondary";
    closeBtn.textContent = t("close");
    closeBtn.addEventListener("click", closeModal);
    modal.footer.appendChild(closeBtn);
  }

  async function openPlaylists(app, chatId) {
    const t = app.t;
    const modal = openCard(chatId ? t("playlistsMenu") : t("managePlaylists"), "narrow");

    const createRow = document.createElement("div");
    createRow.style.display = "flex";
    createRow.style.gap = "6px";
    createRow.style.marginBottom = "14px";
    const nameInput = document.createElement("input");
    nameInput.type = "text";
    nameInput.className = "text-input";
    nameInput.placeholder = "New playlist name (e.g. Study, Unread)...";
    const colorInput = document.createElement("input");
    colorInput.type = "color";
    colorInput.value = "#6366f1";
    colorInput.style.width = "38px";
    colorInput.style.height = "30px";
    colorInput.style.border = "none";
    colorInput.style.background = "transparent";
    const addBtn = document.createElement("button");
    addBtn.type = "button";
    addBtn.className = "btn-primary small";
    addBtn.textContent = t("add");
    createRow.appendChild(nameInput);
    createRow.appendChild(colorInput);
    createRow.appendChild(addBtn);
    modal.body.appendChild(createRow);

    const listBox = document.createElement("div");
    modal.body.appendChild(listBox);

    async function render() {
      const plRes = await app.api("/api/playlists");
      app.state.playlists = plRes.playlists || [];
      app.renderPlaylistDropdown();
      let memberIds = new Set();
      if (chatId) {
        const it = await app.api("/api/items/" + encodeURIComponent(chatId));
        memberIds = new Set((it.playlists || []).map(function (p) {
          return p.id;
        }));
      }

      listBox.replaceChildren();
      if (!app.state.playlists.length) {
        listBox.innerHTML = '<div class="muted-text">No playlists yet.</div>';
        return;
      }
      for (const pl of app.state.playlists) {
        const row = document.createElement("div");
        row.className = "setting-group";
        const left = document.createElement("div");
        left.style.display = "flex";
        left.style.alignItems = "center";
        left.style.gap = "8px";
        if (chatId) {
          const cb = document.createElement("input");
          cb.type = "checkbox";
          cb.checked = memberIds.has(pl.id);
          cb.addEventListener("change", async function () {
            const ep = cb.checked ? "add" : "remove";
            await app.api("/api/playlists/" + pl.id + "/" + ep, { method: "POST", body: { chat_id: chatId } });
            await app.refreshPlaylistsOnly();
          });
          left.appendChild(cb);
        }
        const dot = document.createElement("span");
        dot.className = "tag-dot";
        dot.style.background = pl.color || "#6366f1";
        const nm = document.createElement("span");
        nm.textContent = pl.name + " (" + (pl.item_count || 0) + ")";
        left.appendChild(dot);
        left.appendChild(nm);

        const actions = document.createElement("div");
        actions.style.display = "flex";
        actions.style.gap = "4px";
        const renBtn = document.createElement("button");
        renBtn.type = "button";
        renBtn.className = "btn-secondary small";
        renBtn.textContent = t("rename");
        renBtn.addEventListener("click", async function () {
          const next = prompt("Playlist name:", pl.name);
          if (next && next.trim()) {
            await app.api("/api/playlists/" + pl.id + "/rename", { method: "POST", body: { name: next.trim(), color: pl.color } });
            render();
          }
        });
        const delBtn = document.createElement("button");
        delBtn.type = "button";
        delBtn.className = "btn-danger small";
        delBtn.textContent = t("delete");
        delBtn.addEventListener("click", async function () {
          await app.api("/api/playlists/" + pl.id + "/delete", { method: "POST", body: {} });
          if (String(app.state.playlistFilter) === String(pl.id)) {
            app.state.playlistFilter = "ALL";
            app.reloadList(false);
          }
          render();
        });
        actions.appendChild(renBtn);
        actions.appendChild(delBtn);

        row.appendChild(left);
        row.appendChild(actions);
        listBox.appendChild(row);
      }
    }

    addBtn.addEventListener("click", async function () {
      const nm = nameInput.value.trim();
      if (!nm) return;
      try {
        await app.api("/api/playlists", { method: "POST", body: { name: nm, color: colorInput.value } });
        nameInput.value = "";
        render();
      } catch (e) {
        app.toast(e.message || "Error creating playlist");
      }
    });

    await render();
    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "btn-secondary";
    closeBtn.textContent = t("close");
    closeBtn.addEventListener("click", closeModal);
    modal.footer.appendChild(closeBtn);
  }

  async function openChatDetails(app, chatId) {
    const t = app.t;
    const item = await app.api("/api/items/" + encodeURIComponent(chatId));
    const modal = openCard(t("chatDetails"), "narrow");

    const grid = document.createElement("div");
    grid.className = "tooltip-grid";
    const rows = [
      ["Display Name", item.effective_name],
      ["Original File", item.file_name],
      ["Drive", item.drive_letter + (item.drive_available ? "" : " (" + t("offlineDrive") + ")")],
      ["Path", item.source_path],
      ["Size", app.formatBytes(item.file_size)],
      ["Modified", app.formatDateTime(item.mtime)],
      ["Cached", item.is_cached ? "Yes (" + item.origin_type + ")" : "No"],
      ["Model", item.model || "-"],
      ["Tokens", app.formatNumber(item.total_tokens || 0)],
      ["Messages", String(item.message_count || 0)],
      ["First Msg", item.first_msg_time ? app.formatDateTime(item.first_msg_time) : "-"],
      ["Last Msg", item.last_msg_time ? app.formatDateTime(item.last_msg_time) : "-"],
      ["Branches", String(item.branches_count || 1)],
    ];
    for (const r of rows) {
      const k = document.createElement("div");
      k.className = "tooltip-k";
      k.textContent = r[0];
      const v = document.createElement("div");
      v.className = "tooltip-v";
      v.textContent = r[1];
      grid.appendChild(k);
      grid.appendChild(v);
    }
    modal.body.appendChild(grid);

    const urlWrap = document.createElement("div");
    urlWrap.style.marginTop = "16px";
    urlWrap.innerHTML = '<div class="setting-label" style="margin-bottom:6px;">Google AI Studio URL</div>';
    const urlRow = document.createElement("div");
    urlRow.style.display = "flex";
    urlRow.style.gap = "6px";
    const urlInput = document.createElement("input");
    urlInput.type = "url";
    urlInput.className = "text-input";
    urlInput.dir = "ltr";
    urlInput.placeholder = "https://aistudio.google.com/prompts/...";
    urlInput.value = item.ai_studio_url || "";
    const saveUrlBtn = document.createElement("button");
    saveUrlBtn.type = "button";
    saveUrlBtn.className = "btn-primary small";
    saveUrlBtn.textContent = t("save");
    saveUrlBtn.addEventListener("click", async function () {
      try {
        await app.api("/api/chats/" + encodeURIComponent(chatId) + "/set_url", {
          method: "POST",
          body: { url: urlInput.value.trim() },
        });
        if (app.state.activeChatItem && app.state.activeChatItem.id === chatId) {
          app.state.activeChatItem.ai_studio_url = urlInput.value.trim();
        }
        app.reloadList(false);
        app.toast("URL saved");
      } catch (e) {
        app.toast(e.message || "Invalid URL");
      }
    });
    const openUrlBtn = document.createElement("button");
    openUrlBtn.type = "button";
    openUrlBtn.className = "btn-secondary small";
    openUrlBtn.textContent = t("openOnWeb");
    openUrlBtn.addEventListener("click", function () {
      const u = urlInput.value.trim();
      if (u) app.openExternalUrl(u);
    });
    urlRow.appendChild(urlInput);
    urlRow.appendChild(saveUrlBtn);
    urlRow.appendChild(openUrlBtn);
    urlWrap.appendChild(urlRow);
    modal.body.appendChild(urlWrap);

    const revealBtn = document.createElement("button");
    revealBtn.type = "button";
    revealBtn.className = "btn-secondary";
    revealBtn.textContent = t("revealInExplorer");
    revealBtn.addEventListener("click", function () {
      app.revealPath(item.id);
    });
    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "btn-ghost";
    closeBtn.textContent = t("close");
    closeBtn.addEventListener("click", closeModal);
    modal.footer.appendChild(revealBtn);
    modal.footer.appendChild(closeBtn);
  }

  async function openFileReader(app, itemId) {
    const t = app.t;
    const modal = openCard("File Reader", "wide");
    modal.body.innerHTML = '<div class="muted-text">Loading file...</div>';
    try {
      const res = await app.api("/api/attachment/" + encodeURIComponent(itemId) + "/text");
      modal.card.querySelector("h3").textContent = res.name + (res.truncated ? " (first 2MB)" : "");
      const pre = document.createElement("pre");
      pre.className = "file-reader-pre";
      pre.textContent = res.content;
      modal.body.replaceChildren(pre);

      const copyBtn = document.createElement("button");
      copyBtn.type = "button";
      copyBtn.className = "btn-primary";
      copyBtn.textContent = "Copy";
      copyBtn.addEventListener("click", function () {
        window.copyTextSafe(res.content).then(function () {
          app.toast(t("copied"));
        });
      });
      modal.footer.appendChild(copyBtn);
    } catch (e) {
      modal.body.innerHTML = '<div class="muted-text">' + String(e.message || e) + "</div>";
    }
    const revBtn = document.createElement("button");
    revBtn.type = "button";
    revBtn.className = "btn-secondary";
    revBtn.textContent = t("revealInExplorer");
    revBtn.addEventListener("click", function () {
      app.revealPath(itemId);
    });
    const closeBtn = document.createElement("button");
    closeBtn.type = "button";
    closeBtn.className = "btn-ghost";
    closeBtn.textContent = t("close");
    closeBtn.addEventListener("click", closeModal);
    modal.footer.appendChild(revBtn);
    modal.footer.appendChild(closeBtn);
  }

  return {
    close: closeModal,
    openSettings: openSettings,
    openDownloads: openDownloads,
    openMediaGallery: openMediaGallery,
    openTagsHub: openTagsHub,
    openBranches: openBranches,
    openPlaylists: openPlaylists,
    openChatDetails: openChatDetails,
    openFileReader: openFileReader,
  };
})();
