(() => {
  const state = {
    selectedId: null,
    packageName: null,
    cleanupInProgress: false,
    readiness: null,
    settings: {
      defaultPackageName: "bulk-content",
      showAdaptTab: false,
      showDownloadTemplate: false,
      showCreateBlueprint: true,
      showHelpText: false,
      createApproach: "aem",
      deliveryMethod: "download",
      aemBaseUrl: "http://localhost:4502",
      aemUsername: "admin",
      aemPassword: "admin",
    },
    hasTemplate: false,
    flyout: null,
    adapt: {
      jobId: null,
      reviews: [],
      index: 0,
      approved: {},
      mappingId: "",
      templatePath: "",
    },
  };

  const $ = (id) => document.getElementById(id);

  function esc(value) {
    return String(value == null ? "" : value)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function stripHtml(html) {
    return String(html == null ? "" : html)
      .replace(/<script[\s\S]*?<\/script>/gi, " ")
      .replace(/<style[\s\S]*?<\/style>/gi, " ")
      .replace(/<[^>]+>/g, " ")
      .replace(/&nbsp;/gi, " ")
      .replace(/&amp;/gi, "&")
      .replace(/&lt;/gi, "<")
      .replace(/&gt;/gi, ">")
      .replace(/&quot;/gi, "\"")
      .replace(/\s+/g, " ")
      .trim();
  }

  function previewSample(raw) {
    const plain = stripHtml(raw);
    if (!plain) return "";
    if (plain.length <= 160) return plain;
    return plain.slice(0, 160).trim() + "…";
  }

  async function api(path, options = {}) {
    const res = await fetch(path, options);
    const text = await res.text();
    let data = null;
    try { data = text ? JSON.parse(text) : null; } catch { data = { error: text }; }
    if (!res.ok) {
      const error = new Error((data && data.error) || res.statusText || "Request failed");
      error.data = data;
      throw error;
    }
    return data;
  }

  function showTab(name) {
    document.querySelectorAll(".tab").forEach((t) => {
      t.classList.toggle("active", t.dataset.tab === name);
    });
    document.querySelectorAll(".panel").forEach((p) => {
      p.classList.toggle("active", p.id === `panel-${name}`);
    });
    document.body.classList.toggle("bp-tab-active", name === "blueprints");
  }

  function activeTabName() {
    const active = document.querySelector(".tab.active");
    return active ? active.dataset.tab : "blueprints";
  }

  function applyUiSettings(settings) {
    state.settings = {
      defaultPackageName: settings.defaultPackageName || "bulk-content",
      showAdaptTab: !!settings.showAdaptTab,
      showDownloadTemplate: !!settings.showDownloadTemplate,
      showCreateBlueprint: settings.showCreateBlueprint !== false,
      showHelpText: !!settings.showHelpText,
      createApproach: settings.createApproach === "upload" ? "upload" : "aem",
      deliveryMethod: settings.deliveryMethod === "install" ? "install" : "download",
      aemBaseUrl: settings.aemBaseUrl || "http://localhost:4502",
      aemUsername: settings.aemUsername || "admin",
      aemPassword: settings.aemPassword != null ? settings.aemPassword : "admin",
    };

    const s = state.settings;
    document.body.classList.toggle("show-help", s.showHelpText);

    const tabAdapt = $("tabAdapt");
    tabAdapt.hidden = !s.showAdaptTab;

    const createSection = $("createBlueprintSection");
    createSection.hidden = !s.showCreateBlueprint;
    applyCreateModeUi();
    $("runBuild").textContent = s.deliveryMethod === "install"
      ? "Build and install"
      : "Build package";

    fillSettingsFormFromState();
    applyDownloadVisibility();

    const current = activeTabName();
    if (current === "adapt" && !s.showAdaptTab) {
      showTab("blueprints");
    }

    refreshReadiness().catch(() => {});
  }

  function fillSettingsFormFromState() {
    const s = state.settings;
    $("setShowAdapt").checked = s.showAdaptTab;
    $("setShowDownloadTemplate").checked = s.showDownloadTemplate;
    $("setShowCreate").checked = s.showCreateBlueprint;
    $("setShowHelp").checked = s.showHelpText;
    $("setCreateAem").checked = s.createApproach !== "upload";
    $("setCreateUpload").checked = s.createApproach === "upload";
    $("setDeliveryDownload").checked = s.deliveryMethod !== "install";
    $("setDeliveryInstall").checked = s.deliveryMethod === "install";
    $("setDefaultPackage").value = s.defaultPackageName;
    $("setAemBaseUrl").value = s.aemBaseUrl;
    $("setAemUsername").value = s.aemUsername;
    $("setAemPassword").value = s.aemPassword;
  }

  function settingsFromForm() {
    return {
      defaultPackageName: $("setDefaultPackage").value.trim() || "bulk-content",
      showAdaptTab: $("setShowAdapt").checked,
      showDownloadTemplate: $("setShowDownloadTemplate").checked,
      showCreateBlueprint: $("setShowCreate").checked,
      showHelpText: $("setShowHelp").checked,
      createApproach: $("setCreateUpload").checked ? "upload" : "aem",
      deliveryMethod: $("setDeliveryInstall").checked ? "install" : "download",
      aemBaseUrl: $("setAemBaseUrl").value.trim() || "http://localhost:4502",
      aemUsername: $("setAemUsername").value.trim() || "admin",
      aemPassword: $("setAemPassword").value,
    };
  }

  function setSettingsOpen(open) {
    $("settingsPanel").hidden = !open;
    $("settingsToggle").setAttribute("aria-expanded", open ? "true" : "false");
  }

  async function loadSettings() {
    const data = await api("/api/settings");
    applyUiSettings(data);
  }

  async function saveSettings(payload) {
    $("settingsStatus").textContent = "Saving…";
    const data = await api("/api/settings", {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
    });
    applyUiSettings(data);
    $("settingsStatus").textContent = "Saved.";
  }

  document.querySelectorAll(".tab").forEach((tab) => {
    tab.addEventListener("click", () => {
      if (tab.disabled || tab.hidden) return;
      showTab(tab.dataset.tab);
      if (tab.dataset.tab === "adapt") {
        // Templates are generated while the Studio is running; pick up new ones without a restart.
        loadAdaptTemplates(true).catch(() => {});
      }
    });
  });

  $("settingsToggle").addEventListener("click", () => {
    const open = $("settingsPanel").hidden;
    if (open) fillSettingsFormFromState();
    setSettingsOpen(open);
  });
  $("settingsClose").addEventListener("click", () => setSettingsOpen(false));
  $("settingsPanel").addEventListener("click", (e) => {
    if (e.target === $("settingsPanel")) setSettingsOpen(false);
  });
  document.addEventListener("keydown", (e) => {
    if (e.key !== "Escape") return;
    if (!$("settingsPanel").hidden) {
      setSettingsOpen(false);
      return;
    }
    if (state.flyout) setFlyout(null);
  });
  $("settingsSave").addEventListener("click", () => {
    saveSettings(settingsFromForm()).catch((e) => {
      $("settingsStatus").textContent = e.message;
    });
  });
  $("presetDaily").addEventListener("click", () => {
    $("setShowAdapt").checked = false;
    $("setShowDownloadTemplate").checked = false;
    $("setShowCreate").checked = true;
    $("setShowHelp").checked = false;
  });
  $("presetFull").addEventListener("click", () => {
    $("setShowAdapt").checked = true;
    $("setShowDownloadTemplate").checked = false;
    $("setShowCreate").checked = true;
    $("setShowHelp").checked = true;
  });

  function clearEditor() {
    state.selectedId = null;
    state.packageName = null;
    document.querySelectorAll("#blueprintList li").forEach((li) => {
      li.classList.remove("selected");
    });
    $("bpName").value = "";
    $("bpJson").value = "";
    $("bpJsonPaste").value = "";
    $("bpZip").value = "";
    if ($("bpPageUrl")) $("bpPageUrl").value = "";
    if ($("createBpStatus")) $("createBpStatus").textContent = "";
    $("derivedBox").classList.add("muted");
    $("derivedBox").textContent = "Fetch or upload a package to derive paths.";
    $("contentParentPath").value = "";
    $("samplePageName").value = "";
    $("packageName").value = "";
    $("vaultPackageDir").value = "";
    $("advToggle").checked = false;
    $("advFields").hidden = true;
    $("picker").classList.add("muted");
    $("picker").textContent = "Select a blueprint to load components.";
    $("saveFields").disabled = true;
    $("cleanupPackage").disabled = true;
    $("downloadPackage").hidden = true;
    $("bpFooterStatus").textContent = "";
    $("buildStatus").textContent = "";
    $("previewBlocks").innerHTML = "";
    $("articlesBuildStatus").textContent = "";
    setPreviewAvailable(false);
    refreshReadiness();
  }

  async function refreshList() {
    const list = await api("/api/blueprints");
    const ul = $("blueprintList");
    ul.innerHTML = "";
    if (!list.length) {
      ul.innerHTML = "<li class='empty-state'>No blueprints yet.</li>";
      return;
    }
    list.forEach((bp) => {
      const li = document.createElement("li");
      li.dataset.id = bp.id;
      if (bp.id === state.selectedId) li.classList.add("selected");
      li.innerHTML = `<strong>${esc(bp.id)}</strong><span class="meta">${esc(String(bp.fieldCount || 0))} fields · ${esc(bp.package?.samplePageName || "")}</span>`;
      li.addEventListener("click", () => {
        if (state.selectedId === bp.id) {
          clearEditor();
          return;
        }
        selectBlueprint(bp.id, bp);
      });
      ul.appendChild(li);
    });
  }

  $("refreshList").addEventListener("click", refreshList);
  $("newBlueprint").addEventListener("click", clearEditor);

  async function selectBlueprint(id, summary) {
    state.selectedId = id;
    loadAdaptTemplates().catch(() => {});
    document.querySelectorAll("#blueprintList li").forEach((li) => {
      li.classList.toggle("selected", li.dataset.id === id);
    });
    $("bpName").value = id;
    $("bpJson").value = "";
    $("bpJsonPaste").value = "";
    $("bpZip").value = "";
    if (summary && summary.package) {
      fillDerived(summary.package);
    }
    await Promise.all([loadPicker(id), refreshReadiness(), loadExistingPreview(id)]);
  }

  async function loadExistingPreview(id) {
    try {
      const preview = await api(`/api/blueprints/${id}/template-preview`);
      renderTemplatePreview(preview.blocks || []);
      setPreviewAvailable(true);
    } catch {
      $("previewBlocks").innerHTML = "";
      setPreviewAvailable(false);
    }
  }

  function fillDerived(pkg) {
    state.packageName = pkg.packageName || null;
    const box = $("derivedBox");
    box.classList.remove("muted");
    const rows = [
      ["contentParentPath", pkg.contentParentPath],
      ["samplePageName", pkg.samplePageName],
      ["packageName", pkg.packageName],
      ["vaultPackageDir", pkg.vaultPackageDir],
    ];
    box.innerHTML = `<dl class="derived-list">${rows.map(([label, value]) => {
      const text = value == null || value === "" ? "—" : String(value);
      return `<div class="derived-row"><dt>${esc(label)}</dt><dd title="${esc(text)}">${esc(text)}</dd></div>`;
    }).join("")}</dl>`;
    $("contentParentPath").value = pkg.contentParentPath || "";
    $("samplePageName").value = pkg.samplePageName || "";
    $("packageName").value = pkg.packageName || "";
    $("vaultPackageDir").value = pkg.vaultPackageDir || "";
  }

  $("advToggle").addEventListener("change", (e) => {
    $("advFields").hidden = !e.target.checked;
  });

  function currentCreateMode() {
    return state.settings.createApproach === "upload" ? "upload" : "aem";
  }

  function applyCreateModeUi() {
    const aem = currentCreateMode() === "aem";
    $("createModeUpload").hidden = aem;
    $("createModeAem").hidden = !aem;
    $("createBp").textContent = aem ? "Fetch & derive" : "Upload & derive";
    const help = $("createHelp");
    if (help) {
      help.textContent = aem
        ? "Fetch JSON and FileVault from local AEM Author (credentials in Settings)."
        : "Upload blueprint JSON and a FileVault zip.";
    }
  }

  function setFlyout(name) {
    state.flyout = name;
    $("flyoutHistory").hidden = name !== "history";
    $("flyoutPaths").hidden = name !== "paths";
    $("flyoutPreview").hidden = name !== "preview";
    $("railHistory").classList.toggle("active", name === "history");
    $("railPaths").classList.toggle("active", name === "paths");
    $("railPreview").classList.toggle("active", name === "preview");
    $("railHistory").setAttribute("aria-pressed", name === "history" ? "true" : "false");
    $("railPaths").setAttribute("aria-pressed", name === "paths" ? "true" : "false");
    $("railPreview").setAttribute("aria-pressed", name === "preview" ? "true" : "false");
    $("footerPreview").setAttribute("aria-pressed", name === "preview" ? "true" : "false");
    document.querySelector(".bp-workspace").classList.toggle("flyout-open", !!name);
  }

  function applyDownloadVisibility() {
    const link = $("downloadTemplate");
    const show = !!(state.settings.showDownloadTemplate && state.hasTemplate && state.selectedId);
    link.hidden = !show;
    if (show) {
      link.href = `/api/blueprints/${state.selectedId}/download/template`;
    }
  }

  function setPreviewAvailable(available) {
    state.hasTemplate = !!available;
    $("railPreview").disabled = !available;
    $("footerPreview").disabled = !available;
    if (!available && state.flyout === "preview") {
      setFlyout(null);
    }
    applyDownloadVisibility();
  }

  function togglePreviewFlyout() {
    if ($("railPreview").disabled) return;
    setFlyout(state.flyout === "preview" ? null : "preview");
  }

  $("railHistory").addEventListener("click", () => {
    setFlyout(state.flyout === "history" ? null : "history");
  });
  $("railPaths").addEventListener("click", () => {
    setFlyout(state.flyout === "paths" ? null : "paths");
  });
  $("railPreview").addEventListener("click", togglePreviewFlyout);
  $("footerPreview").addEventListener("click", togglePreviewFlyout);

  $("bpJson").addEventListener("change", () => {
    if ($("bpJson").files[0]) {
      $("bpJsonPaste").value = "";
    }
  });

  $("bpJsonPaste").addEventListener("input", () => {
    if ($("bpJsonPaste").value.trim()) {
      $("bpJson").value = "";
    }
  });

  async function afterBlueprintCreated(created) {
    fillDerived(created.derived);
    await refreshList();
    await selectBlueprint(created.id, { package: created.derived });
    setFlyout("paths");
    alert(created.hint || "Blueprint created.");
  }

  $("createBp").addEventListener("click", async () => {
    $("createBpStatus").textContent = "";
    if (currentCreateMode() === "aem") {
      const pageUrl = $("bpPageUrl").value.trim();
      if (!pageUrl) {
        alert("Enter an AEM page URL or content path.");
        return;
      }
      $("createBpStatus").textContent = "Fetching from AEM…";
      $("createBp").disabled = true;
      try {
        const created = await api("/api/blueprints/from-aem", {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({
            name: $("bpName").value.trim(),
            pageUrl,
          }),
        });
        $("createBpStatus").textContent = "Fetched and derived.";
        await afterBlueprintCreated(created);
      } catch (e) {
        $("createBpStatus").textContent = e.message;
        alert(e.message);
      } finally {
        $("createBp").disabled = false;
      }
      return;
    }

    const jsonFile = $("bpJson").files[0];
    const jsonPaste = $("bpJsonPaste").value.trim();
    const zip = $("bpZip").files[0];
    if ((!jsonFile && !jsonPaste) || !zip) {
      alert("Provide blueprint JSON (file or paste) and a FileVault zip.");
      return;
    }
    if (jsonPaste) {
      try {
        JSON.parse(jsonPaste);
      } catch {
        alert("Pasted content is not valid JSON.");
        return;
      }
    }
    const fd = new FormData();
    fd.append("name", $("bpName").value || (jsonFile ? jsonFile.name.replace(/\.json$/i, "") : "blueprint"));
    if (jsonFile) {
      fd.append("json", jsonFile);
    } else {
      fd.append("jsonText", jsonPaste);
    }
    fd.append("zip", zip);
    $("createBpStatus").textContent = "Uploading…";
    $("createBp").disabled = true;
    try {
      const created = await api("/api/blueprints", { method: "POST", body: fd });
      $("createBpStatus").textContent = "Uploaded and derived.";
      await afterBlueprintCreated(created);
    } catch (e) {
      $("createBpStatus").textContent = e.message;
      alert(e.message);
    } finally {
      $("createBp").disabled = false;
    }
  });

  $("savePackage").addEventListener("click", async () => {
    if (!state.selectedId) return;
    await api(`/api/blueprints/${state.selectedId}/package`, {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({
        contentParentPath: $("contentParentPath").value,
        samplePageName: $("samplePageName").value,
        packageName: $("packageName").value,
        vaultPackageDir: $("vaultPackageDir").value,
      }),
    });
    fillDerived({
      contentParentPath: $("contentParentPath").value,
      samplePageName: $("samplePageName").value,
      packageName: $("packageName").value,
      vaultPackageDir: $("vaultPackageDir").value,
    });
    await refreshReadiness();
  });

  async function loadPicker(id) {
    const tree = await api(`/api/blueprints/${id}/components`);
    const box = $("picker");
    box.classList.remove("muted");
    box.innerHTML = "";

    const pageFieldsCard = renderPageFields(tree.pageFields || []);
    if (pageFieldsCard) {
      box.appendChild(pageFieldsCard);
    }

    (tree.components || []).forEach((comp) => {
      box.appendChild(renderComponent(comp));
    });

    if (!(tree.components || []).length) {
      const empty = document.createElement("p");
      empty.className = "muted";
      empty.textContent = "No authorable components found (containers are hidden).";
      box.appendChild(empty);
    }
    $("saveFields").disabled = false;
  }

  function uiFormat(format) {
    return format === "HTML" || format === "LIST" ? "HTML" : "PLAIN";
  }

  function formatSwitchHtml(format) {
    const fmt = uiFormat(format);
    return `<div class="fmt-switch" role="group" aria-label="Field format">
      <button type="button" class="fmt-btn${fmt === "HTML" ? " active" : ""}" data-format="HTML" aria-pressed="${fmt === "HTML"}" title="HTML">&lt;&gt;</button>
      <button type="button" class="fmt-btn${fmt === "PLAIN" ? " active" : ""}" data-format="PLAIN" aria-pressed="${fmt === "PLAIN"}" title="Plain text">Aa</button>
    </div>`;
  }

  function bindFormatSwitch(row) {
    row.querySelectorAll(".fmt-btn").forEach((btn) => {
      btn.addEventListener("click", () => {
        row.dataset.format = btn.dataset.format;
        row.querySelectorAll(".fmt-btn").forEach((b) => {
          const on = b.dataset.format === row.dataset.format;
          b.classList.toggle("active", on);
          b.setAttribute("aria-pressed", on ? "true" : "false");
        });
      });
    });
  }

  function renderPageFields(fields) {
    if (!fields.length) {
      return null;
    }
    const rowWrap = document.createElement("div");
    rowWrap.className = "component";
    const header = document.createElement("div");
    header.className = "comp-header";
    header.innerHTML = `<div class="comp-titles"><h4>Page fields</h4></div>`;
    rowWrap.appendChild(header);
    fields.forEach((pf) => rowWrap.appendChild(pageFieldRow(pf)));
    return rowWrap;
  }

  function pageFieldRow(pf) {
    const propRow = document.createElement("div");
    propRow.className = "prop-row";
    propRow.dataset.page = "1";
    propRow.dataset.property = pf.property;
    propRow.dataset.format = uiFormat(pf.format);
    propRow.innerHTML = `
      <input type="checkbox" ${pf.selected ? "checked" : ""} />
      <div class="prop-meta">
        <span class="prop-name">${esc(pf.property)}</span>
      </div>
      ${formatSwitchHtml(pf.format)}`;
    bindFormatSwitch(propRow);
    return propRow;
  }

  function renderComponent(comp) {
    const el = document.createElement("div");
    el.className = "component";
    el.dataset.resourceType = comp.resourceType;
    el.dataset.path = comp.path;

    const header = document.createElement("div");
    header.className = "comp-header";
    const compCheck = document.createElement("input");
    compCheck.type = "checkbox";
    compCheck.className = "comp-check";
    compCheck.title = "Include fields in the Word template";
    compCheck.checked = !!comp.selected && !comp.excluded;
    compCheck.indeterminate = !!comp.partial && !comp.selected && !comp.excluded;
    header.appendChild(compCheck);

    const titles = document.createElement("div");
    titles.className = "comp-titles";
    const chip = (comp.resourceType || "").split("/").filter(Boolean).pop() || comp.resourceType;
    titles.innerHTML = `<h4>${esc(comp.name || "(component)")}</h4>
      <span class="rt-chip" title="${esc(comp.resourceType)}">${esc(chip)}</span>
      <div class="rt">${esc(comp.path)}</div>`;
    header.appendChild(titles);

    const excludeBtn = document.createElement("button");
    excludeBtn.type = "button";
    excludeBtn.className = "exclude-btn";
    excludeBtn.textContent = "Exclude";
    excludeBtn.title = "Remove this component from bulk-authored pages";
    header.appendChild(excludeBtn);
    el.appendChild(header);

    // Direct fields first; multifield items ("group/item0/field") are grouped and opt-in.
    const groups = new Map();
    (comp.properties || []).forEach((prop) => {
      const shown = Object.assign({}, prop, { selected: !!prop.selected && !comp.excluded });
      const slash = prop.property.indexOf("/");
      if (slash < 0) {
        el.appendChild(renderProp(comp.resourceType, comp.path, shown));
        return;
      }
      const groupName = prop.property.slice(0, slash);
      if (!groups.has(groupName)) groups.set(groupName, []);
      groups.get(groupName).push(shown);
    });
    groups.forEach((props, groupName) => {
      el.appendChild(renderPropGroup(comp, groupName, props));
    });

    excludeBtn.addEventListener("click", () => {
      setExcluded(el, el.dataset.excluded !== "1");
    });
    setExcluded(el, !!comp.excluded);

    compCheck.addEventListener("change", () => {
      if (el.dataset.excluded === "1") return;
      el.querySelectorAll(".prop-row:not([data-nested]) input[type='checkbox']").forEach((cb) => {
        cb.checked = compCheck.checked;
      });
      syncComponentCheck(el);
    });

    el.querySelectorAll(".prop-row input[type='checkbox']").forEach((cb) => {
      cb.addEventListener("change", () => syncComponentCheck(el));
    });

    return el;
  }

  function setExcluded(el, excluded) {
    el.dataset.excluded = excluded ? "1" : "0";
    el.classList.toggle("is-excluded", excluded);
    const excludeBtn = el.querySelector(".exclude-btn");
    if (excludeBtn) {
      excludeBtn.setAttribute("aria-pressed", excluded ? "true" : "false");
      excludeBtn.textContent = excluded ? "Excluded" : "Exclude";
    }
    const compCheck = el.querySelector(".comp-check");
    el.querySelectorAll(".prop-row input[type='checkbox'], .group-check, .fmt-btn").forEach((control) => {
      control.disabled = excluded;
      if (excluded && control.type === "checkbox") {
        control.checked = false;
        control.indeterminate = false;
      }
    });
    if (compCheck) {
      compCheck.disabled = excluded;
      if (excluded) {
        compCheck.checked = false;
        compCheck.indeterminate = false;
      }
    }
  }

  function syncComponentCheck(el) {
    const boxes = [...el.querySelectorAll(".prop-row:not([data-nested]) input[type='checkbox']")];
    const checked = boxes.filter((b) => b.checked).length;
    const compCheck = el.querySelector(".comp-check");
    if (!compCheck) return;
    compCheck.checked = checked === boxes.length && boxes.length > 0;
    compCheck.indeterminate = checked > 0 && checked < boxes.length;
  }

  /** Collapsible group of multifield items, with one checkbox to include or skip all of them. */
  function renderPropGroup(comp, groupName, props) {
    const details = document.createElement("details");
    details.className = "prop-group";
    details.open = props.some((p) => p.selected);

    const summary = document.createElement("summary");
    const groupCheck = document.createElement("input");
    groupCheck.type = "checkbox";
    groupCheck.className = "group-check";
    groupCheck.title = "Fill these items from the source document";
    groupCheck.addEventListener("click", (e) => e.stopPropagation());
    const label = document.createElement("span");
    label.textContent = `${groupName} (${props.length} fields)`;
    summary.appendChild(groupCheck);
    summary.appendChild(label);
    details.appendChild(summary);

    const boxes = [];
    props.forEach((prop) => {
      const row = renderProp(comp.resourceType, comp.path, prop);
      row.dataset.nested = "1";
      const name = row.querySelector(".prop-name");
      name.textContent = prop.property.slice(groupName.length + 1);
      name.title = prop.property;
      boxes.push(row.querySelector("input[type='checkbox']"));
      details.appendChild(row);
    });

    const syncGroup = () => {
      const checked = boxes.filter((b) => b.checked).length;
      groupCheck.checked = checked === boxes.length && boxes.length > 0;
      groupCheck.indeterminate = checked > 0 && checked < boxes.length;
    };
    groupCheck.addEventListener("change", () => {
      boxes.forEach((b) => {
        b.checked = groupCheck.checked;
      });
      syncGroup();
    });
    boxes.forEach((b) => b.addEventListener("change", syncGroup));
    syncGroup();
    return details;
  }

  function renderProp(resourceType, path, prop) {
    const row = document.createElement("div");
    row.className = "prop-row";
    row.dataset.resourceType = resourceType;
    row.dataset.path = path;
    row.dataset.property = prop.property;
    row.dataset.format = uiFormat(prop.format);
    const sample = previewSample(prop.sample);
    row.innerHTML = `
      <input type="checkbox" ${prop.selected ? "checked" : ""} />
      <div class="prop-meta">
        <span class="prop-name">${esc(prop.property)}</span>
        ${sample ? `<span class="prop-sample" title="${esc(stripHtml(prop.sample))}">${esc(sample)}</span>` : ""}
      </div>
      ${formatSwitchHtml(prop.format)}`;
    bindFormatSwitch(row);
    return row;
  }

  $("saveFields").addEventListener("click", async () => {
    if (!state.selectedId) return;
    const fields = [];
    const pageFields = [];
    const excluded = [];
    $("picker").querySelectorAll(".component[data-path]").forEach((card) => {
      if (card.dataset.excluded === "1" && card.dataset.path) {
        excluded.push(card.dataset.path);
      }
    });
    $("picker").querySelectorAll(".prop-row").forEach((row) => {
      const checked = row.querySelector('input[type="checkbox"]').checked;
      if (!checked) return;
      const format = uiFormat(row.dataset.format);
      if (row.dataset.page === "1") {
        pageFields.push({ property: row.dataset.property, format });
      } else {
        fields.push({
          resourceType: row.dataset.resourceType,
          path: row.dataset.path,
          property: row.dataset.property,
          format,
        });
      }
    });
    const status = $("bpFooterStatus");
    $("saveFields").disabled = true;
    status.textContent = "Saving…";
    try {
      await api(`/api/blueprints/${state.selectedId}/fields`, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ fields, pageFields, excluded }),
      });
      await refreshList();
      await refreshReadiness();
      status.textContent = "Generating…";
      try {
        const result = await api(`/api/blueprints/${state.selectedId}/generate-template`, {
          method: "POST",
        });
        renderTemplatePreview(result.blocks || []);
        setPreviewAvailable(true);
        status.textContent = "Template ready";
        loadAdaptTemplates().catch(() => {});
      } catch (e) {
        status.textContent = "Selection saved. Generate failed: " + e.message;
      }
    } catch (e) {
      status.textContent = e.message;
    } finally {
      $("saveFields").disabled = !state.selectedId;
    }
  });

  async function refreshReadiness() {
    const hint = $("readinessHint");
    const tabBuild = $("tabBuild");
    const helpOn = state.settings.showHelpText;

    if (!state.selectedId) {
      tabBuild.disabled = true;
      hint.hidden = true;
      hint.textContent = "";
      renderArticleLists([]);
      return;
    }
    const r = await api(`/api/blueprints/${state.selectedId}/readiness`);
    state.readiness = r;
    // Open Build once package setup is ready — articles can be uploaded on that tab
    const buildSetupReady = !!(r.buildPackage.setupReady || r.buildPackage.ready);
    tabBuild.disabled = !buildSetupReady;

    if (!helpOn) {
      hint.hidden = true;
      hint.textContent = "";
    } else {
      const missing = [];
      if (!r.buildPackage.ready) {
        missing.push("Build needs: " + (r.buildPackage.missing.join(", ") || "—"));
      }
      if (missing.length) {
        hint.hidden = false;
        hint.textContent = `Selected: ${state.selectedId}. ` + missing.join(" · ");
      } else {
        hint.hidden = false;
        hint.textContent = `Selected: ${state.selectedId}. Ready.`;
      }
    }

    $("buildMissing").textContent = r.buildPackage.ready
      ? ""
      : "Missing: " + r.buildPackage.missing.join(", ");
    $("runBuild").disabled = !r.buildPackage.ready;
    $("cleanupPackage").disabled = !state.selectedId || state.cleanupInProgress;
    renderArticleLists(r.buildPackage.articles || []);
  }

  function renderArticleLists(names) {
    const render = (ulId) => {
      const ul = $(ulId);
      if (!ul) return;
      ul.innerHTML = "";
      if (!names.length) {
        ul.classList.add("muted");
        ul.innerHTML = "<li>No articles uploaded yet.</li>";
        return;
      }
      ul.classList.remove("muted");
      names.forEach((name) => {
        const li = document.createElement("li");
        li.textContent = name;
        ul.appendChild(li);
      });
    };
    render("articlesBuildList");
  }

  function renderTemplatePreview(blocks) {
    const box = $("previewBlocks");
    box.innerHTML = "";
    if (!blocks || !blocks.length) {
      box.innerHTML = "<p class='muted'>No preview blocks.</p>";
      return;
    }
    blocks.forEach((block) => {
      const el = document.createElement("div");
      el.className = "preview-block";
      el.innerHTML = `<div class="preview-marker">${esc(block.marker || "")}</div>
        <div class="preview-value">${esc(block.value || "(empty)")}</div>`;
      box.appendChild(el);
    });
  }

  async function uploadArticlesFrom(inputId, statusId) {
    if (!state.selectedId) {
      alert("Select a blueprint first.");
      return;
    }
    const input = $(inputId);
    const files = input.files;
    if (!files.length) {
      alert("Choose at least one .docx article.");
      return;
    }
    const fd = new FormData();
    for (const f of files) fd.append("articles", f);
    $(statusId).textContent = "Uploading…";
    try {
      const result = await api(`/api/blueprints/${state.selectedId}/articles`, {
        method: "POST",
        body: fd,
      });
      $(statusId).textContent = `Uploaded ${result.articles.length} article(s).`;
      input.value = "";
      await refreshReadiness();
    } catch (e) {
      $(statusId).textContent = e.message;
    }
  }

  $("uploadArticlesBuild").addEventListener("click", () => {
    uploadArticlesFrom("articles", "articlesBuildStatus");
  });

  $("runBuild").addEventListener("click", async () => {
    if (!state.selectedId) return;
    const installToAem = state.settings.deliveryMethod === "install";
    const files = $("articles").files;
    const fd = new FormData();
    for (const f of files) fd.append("articles", f);
    $("buildStatus").textContent = installToAem
      ? "Building and installing to AEM…"
      : "Building…";
    try {
      const result = await api(`/api/blueprints/${state.selectedId}/build-package`, {
        method: "POST",
        body: fd,
      });
      $("buildStatus").textContent = result.installed
        ? (result.installMessage || "Package installed in AEM.")
        : "Package written to " + result.path;
      const link = $("downloadPackage");
      link.hidden = false;
      link.href = `/api/blueprints/${state.selectedId}/download/package`;
      await refreshReadiness();
    } catch (e) {
      $("buildStatus").textContent = e.message;
      if (e.data && e.data.path) {
        const link = $("downloadPackage");
        link.hidden = false;
        link.href = `/api/blueprints/${state.selectedId}/download/package`;
      }
      await refreshReadiness();
    }
  });

  $("cleanupPackage").addEventListener("click", async () => {
    if (!state.selectedId || state.cleanupInProgress) return;
    const packageName = state.packageName || $("packageName").value.trim();
    const packagePath = `/etc/packages/my_packages/${packageName}.zip`;
    const confirmed = confirm(
      `Remove ${packagePath} from AEM Package Manager?\n\n`
      + "If it is installed, AEM will uninstall it before deleting the package archive."
    );
    if (!confirmed) return;

    state.cleanupInProgress = true;
    $("cleanupPackage").disabled = true;
    $("buildStatus").textContent = "Checking package status in AEM…";
    try {
      const result = await api(
        `/api/blueprints/${state.selectedId}/cleanup-package`,
        { method: "POST" }
      );
      $("buildStatus").textContent = result.message;
    } catch (e) {
      $("buildStatus").textContent = e.message;
    } finally {
      state.cleanupInProgress = false;
      $("cleanupPackage").disabled = !state.selectedId;
    }
  });

  async function loadAdaptMappings() {
    const select = $("adaptMapping");
    if (!select) return;
    try {
      const data = await api("/api/adapt/mappings");
      const ids = data.mappings || [];
      select.innerHTML = "";
      const auto = document.createElement("option");
      auto.value = "__auto__";
      auto.textContent = "Auto (detect source + bind to template)";
      select.appendChild(auto);
      ids.forEach((id) => {
        const opt = document.createElement("option");
        opt.value = id;
        opt.textContent = id;
        select.appendChild(opt);
      });
      select.value = "__auto__";
      toggleAdaptAutoFields();
    } catch (e) {
      select.innerHTML = `<option value="">${esc(e.message)}</option>`;
    }
  }

  // keepSelection: keep the template the author already picked (used when re-opening the tab).
  async function loadAdaptTemplates(keepSelection) {
    const select = $("adaptTemplate");
    if (!select) return;
    const previous = keepSelection ? select.value : "";
    try {
      const data = await api("/api/adapt/templates");
      const templates = data.templates || [];
      select.innerHTML = "";
      if (!templates.length) {
        select.innerHTML = '<option value="">No templates in input/templates</option>';
        return;
      }
      templates.forEach((t) => {
        const opt = document.createElement("option");
        opt.value = t.path || t.id;
        opt.textContent = t.id + (t.markers && t.markers.length ? ` (${t.markers.length} markers)` : "");
        select.appendChild(opt);
      });
      if (state.selectedId) {
        const match = templates.find((t) => t.id === state.selectedId);
        if (match) select.value = match.path || match.id;
      }
      if (previous && templates.some((t) => (t.path || t.id) === previous)) {
        select.value = previous;
      }
    } catch (e) {
      select.innerHTML = `<option value="">${esc(e.message)}</option>`;
    }
  }

  async function loadAdaptRecipes() {
    const select = $("adaptRecipe");
    if (!select) return;
    try {
      const data = await api("/api/adapt/recipes");
      const ids = data.recipes || ["auto"];
      select.innerHTML = "";
      ids.forEach((id) => {
        const opt = document.createElement("option");
        opt.value = id;
        opt.textContent = id === "auto" ? "Auto-detect" : id;
        select.appendChild(opt);
      });
      select.value = "auto";
    } catch (e) {
      select.innerHTML = '<option value="auto">Auto-detect</option>';
    }
  }

  function toggleAdaptAutoFields() {
    const auto = $("adaptMapping") && $("adaptMapping").value === "__auto__";
    const template = $("adaptTemplate");
    const recipe = $("adaptRecipe");
    if (template) template.disabled = !auto;
    if (recipe) recipe.disabled = !auto;
  }

  function currentAdaptReview() {
    return state.adapt.reviews[state.adapt.index] || null;
  }

  function renderAdaptReview() {
    const panel = $("adaptReview");
    const review = currentAdaptReview();
    if (!review) {
      panel.hidden = true;
      return;
    }
    panel.hidden = false;
    const total = state.adapt.reviews.length;
    $("adaptIndex").textContent =
      `${state.adapt.index + 1} / ${total}: ${review.sourceFile}`;
    const pageInput = $("adaptPageInput");
    pageInput.max = String(total);
    pageInput.value = String(state.adapt.index + 1);
    $("adaptPageTotal").textContent = `of ${total}`;
    renderAdaptFileSelect();
    renderAdaptApprovedCount();
    $("adaptSourcePlain").textContent = review.sourcePlainText || "(empty)";

    const mapped = $("adaptMappedSlots");
    mapped.innerHTML = "";
    (review.slots || []).forEach((slot) => {
      const el = document.createElement("div");
      el.className = "preview-block";
      el.innerHTML = `<div class="preview-marker">[[${esc(slot.path)}]]</div>
        <div class="preview-value">${esc(slot.value || "(empty)")}</div>`;
      mapped.appendChild(el);
    });

    const hint = $("adaptRecipeHint");
    if (hint) {
      const bits = [];
      if (review.recipeId) bits.push("Recipe: " + review.recipeId);
      if (review.bindStrategy) bits.push("Bind: " + review.bindStrategy);
      hint.textContent = bits.join(" · ");
    }

    const strip = $("adaptSlotStrip");
    strip.innerHTML = "";
    const units = review.units || [];
    (review.slots || []).forEach((slot) => {
      const row = document.createElement("div");
      row.className = "adapt-slot-row";
      const path = document.createElement("code");
      path.textContent = slot.path;
      row.appendChild(path);
      if (units.length) {
        const select = document.createElement("select");
        select.className = "adapt-unit-select";
        select.dataset.path = slot.path;
        const empty = document.createElement("option");
        empty.value = "__empty__";
        empty.textContent = "(leave empty)";
        select.appendChild(empty);
        units.forEach((unit) => {
          const opt = document.createElement("option");
          opt.value = unit.id;
          opt.textContent = unit.label;
          select.appendChild(opt);
        });
        select.value = slot.unitId || "__empty__";
        row.appendChild(select);
      } else {
        const excerpt = document.createElement("div");
        excerpt.className = "muted-cell";
        excerpt.textContent = slot.sourceExcerpt || "";
        row.appendChild(excerpt);
      }
      const preview = document.createElement("div");
      preview.className = "muted-cell";
      preview.textContent = previewSample(slot.value) || "(empty)";
      row.appendChild(preview);
      strip.appendChild(row);
    });

    const dl = $("adaptDownload");
    dl.href = `/api/adapt/download/${encodeURIComponent(state.adapt.jobId)}/${encodeURIComponent(review.adaptedFile)}`;
    dl.download = review.adaptedFile;

    const key = review.adaptedFile;
    $("adaptApprove").checked = !!state.adapt.approved[key];
    $("adaptPrev").disabled = state.adapt.index <= 0;
    $("adaptNext").disabled = state.adapt.index >= state.adapt.reviews.length - 1;
  }

  function renderAdaptFileSelect() {
    const select = $("adaptFileSelect");
    const reviews = state.adapt.reviews;
    if (select.options.length !== reviews.length) {
      select.innerHTML = "";
      reviews.forEach((r, i) => {
        const opt = document.createElement("option");
        opt.value = String(i);
        select.appendChild(opt);
      });
    }
    reviews.forEach((r, i) => {
      const mark = state.adapt.approved[r.adaptedFile] ? "\u2713 " : "";
      select.options[i].textContent = `${mark}${i + 1}. ${r.sourceFile}`;
    });
    select.value = String(state.adapt.index);
  }

  function renderAdaptApprovedCount() {
    const total = state.adapt.reviews.length;
    const approved = state.adapt.reviews.filter((r) => state.adapt.approved[r.adaptedFile]).length;
    $("adaptApprovedCount").textContent = `${approved} of ${total} approved`;
  }

  function goToAdaptReview(index) {
    const total = state.adapt.reviews.length;
    if (!total) return;
    if (Number.isNaN(index) || index < 0 || index >= total) {
      renderAdaptReview();
      return;
    }
    state.adapt.index = index;
    renderAdaptReview();
  }

  function collectAdaptBindings() {
    const selects = document.querySelectorAll("#adaptSlotStrip .adapt-unit-select");
    const bindings = [];
    selects.forEach((sel) => {
      bindings.push({ unit: sel.value, path: sel.dataset.path });
    });
    return bindings;
  }

  $("adaptMapping").addEventListener("change", toggleAdaptAutoFields);

  $("runAdapt").addEventListener("click", async () => {
    const mappingId = $("adaptMapping").value;
    if (!mappingId) {
      alert("Select Auto or a saved mapping.");
      return;
    }
    if (mappingId === "__auto__" && !$("adaptTemplate").value) {
      alert("Select a target template.");
      return;
    }
    const fd = new FormData();
    fd.append("mappingId", mappingId);
    fd.append("template", $("adaptTemplate").value || "");
    fd.append("recipe", $("adaptRecipe").value || "auto");
    const files = $("adaptSources").files;
    for (const f of files) fd.append("sources", f);
    $("adaptStatus").textContent = "Adapting…";
    try {
      const result = await api("/api/adapt/run", { method: "POST", body: fd });
      state.adapt.jobId = result.jobId;
      state.adapt.mappingId = result.mappingId;
      state.adapt.templatePath = result.templatePath || $("adaptTemplate").value;
      state.adapt.reviews = result.reviews || [];
      state.adapt.index = 0;
      state.adapt.approved = {};
      $("adaptStatus").textContent =
        `Adapted ${state.adapt.reviews.length} file(s). Review and adjust slot bindings below.`;
      $("adaptSources").value = "";
      renderAdaptReview();
    } catch (e) {
      $("adaptStatus").textContent = e.message;
      $("adaptReview").hidden = true;
    }
  });

  $("adaptApplyRest").addEventListener("click", async () => {
    if (!state.adapt.jobId) {
      alert("Run adapt first.");
      return;
    }
    const bindings = collectAdaptBindings();
    if (!bindings.length) {
      alert("This job has no editable bindings (saved path mappings cannot be rebound here).");
      return;
    }
    $("adaptBindStatus").textContent = "Rebinding…";
    try {
      const result = await api("/api/adapt/rebind", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ jobId: state.adapt.jobId, bindings }),
      });
      state.adapt.reviews = result.reviews || [];
      $("adaptBindStatus").textContent =
        `Re-adapted all ${state.adapt.reviews.length} file(s) with these slot choices. Approvals are unchanged.`;
      renderAdaptReview();
    } catch (e) {
      $("adaptBindStatus").textContent = e.message;
    }
  });

  $("adaptSaveMapping").addEventListener("click", async () => {
    const id = ($("adaptSaveId").value || "").trim();
    if (!id) {
      alert("Enter a mapping id to save.");
      return;
    }
    const review = currentAdaptReview();
    const template = state.adapt.templatePath || $("adaptTemplate").value;
    if (!template) {
      alert("Select the target template this mapping should use.");
      return;
    }
    $("adaptBindStatus").textContent = "Saving…";
    try {
      const result = await api("/api/adapt/mappings", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          id,
          targetTemplate: template,
          sourceRecipe: review && review.recipeId ? review.recipeId : ($("adaptRecipe").value || "auto"),
          bindStrategy: review && review.bindStrategy ? review.bindStrategy : null,
          bindings: collectAdaptBindings().filter((b) => b.unit && b.unit !== "__empty__"),
        }),
      });
      $("adaptBindStatus").textContent = "Saved " + result.path;
      await loadAdaptMappings();
      $("adaptMapping").value = result.id;
      toggleAdaptAutoFields();
    } catch (e) {
      $("adaptBindStatus").textContent = e.message;
    }
  });

  $("adaptPrev").addEventListener("click", () => {
    if (state.adapt.index > 0) {
      state.adapt.index -= 1;
      renderAdaptReview();
    }
  });
  $("adaptNext").addEventListener("click", () => {
    if (state.adapt.index < state.adapt.reviews.length - 1) {
      state.adapt.index += 1;
      renderAdaptReview();
    }
  });
  $("adaptPageInput").addEventListener("change", () => {
    goToAdaptReview(parseInt($("adaptPageInput").value, 10) - 1);
  });
  $("adaptPageInput").addEventListener("keydown", (e) => {
    if (e.key === "Enter") {
      e.preventDefault();
      goToAdaptReview(parseInt($("adaptPageInput").value, 10) - 1);
    }
  });
  $("adaptFileSelect").addEventListener("change", () => {
    goToAdaptReview(parseInt($("adaptFileSelect").value, 10));
  });
  $("adaptApprove").addEventListener("change", () => {
    const review = currentAdaptReview();
    if (!review) return;
    if ($("adaptApprove").checked) {
      state.adapt.approved[review.adaptedFile] = true;
    } else {
      delete state.adapt.approved[review.adaptedFile];
    }
    renderAdaptFileSelect();
    renderAdaptApprovedCount();
  });
  $("adaptApproveAll").addEventListener("click", () => {
    state.adapt.reviews.forEach((r) => {
      state.adapt.approved[r.adaptedFile] = true;
    });
    renderAdaptReview();
  });
  $("adaptClearApprovals").addEventListener("click", () => {
    state.adapt.approved = {};
    renderAdaptReview();
  });

  $("adaptSendArticles").addEventListener("click", async () => {
    if (!state.selectedId) {
      alert("Select a blueprint first so articles land under input/articles/<id>/.");
      return;
    }
    if (!state.adapt.jobId) {
      alert("Run adapt first.");
      return;
    }
    const files = Object.keys(state.adapt.approved);
    if (!files.length) {
      alert("Approve at least one adapted file.");
      return;
    }
    $("adaptSendStatus").textContent = "Copying…";
    try {
      const result = await api("/api/adapt/send-to-articles", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          jobId: state.adapt.jobId,
          blueprintId: state.selectedId,
          files,
        }),
      });
      $("adaptSendStatus").textContent =
        `Sent ${result.articles.length} file(s) to articles. Opening Build package…`;
      await refreshReadiness();
      showTab("build");
    } catch (e) {
      $("adaptSendStatus").textContent = e.message;
    }
  });

  loadSettings().catch((e) => console.warn("Settings load failed:", e.message));
  loadAdaptMappings().catch(() => {});
  loadAdaptTemplates().catch(() => {});
  loadAdaptRecipes().catch(() => {});
  refreshList().catch((e) => alert(e.message));

  const backToTop = $("backToTop");
  function syncBackToTop() {
    const y = window.scrollY || document.documentElement.scrollTop;
    backToTop.hidden = y < 240;
  }
  window.addEventListener("scroll", syncBackToTop, { passive: true });
  backToTop.addEventListener("click", () => {
    window.scrollTo({ top: 0, behavior: "smooth" });
  });
  syncBackToTop();
})();
