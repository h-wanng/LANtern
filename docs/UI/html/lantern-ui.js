const viewButtons = Array.from(document.querySelectorAll(".view-option"));
const views = Array.from(document.querySelectorAll(".prototype-view"));
const toast = document.getElementById("toast");
const toastText = toast.querySelector("span");
let toastTimer;

function showToast(message) {
  toastText.textContent = message;
  toast.classList.add("show");
  window.clearTimeout(toastTimer);
  toastTimer = window.setTimeout(function () {
    toast.classList.remove("show");
  }, 2200);
}

function switchPrototype(name) {
  document.body.classList.toggle("tv-mode", name === "tv");
  viewButtons.forEach(function (button) {
    const active = button.dataset.view === name;
    button.classList.toggle("active", active);
    button.setAttribute("aria-pressed", String(active));
  });
  views.forEach(function (view) {
    view.classList.toggle("active", view.id === name + "-view");
  });
  if (name === "tv") {
    window.setTimeout(function () {
      const activeItem = document.querySelector(".tv-nav-item.active");
      if (activeItem) activeItem.focus();
    }, 40);
  }
}

viewButtons.forEach(function (button) {
  button.addEventListener("click", function () {
    switchPrototype(button.dataset.view);
  });
});

const pcTitles = {
  overview: "总览",
  library: "媒体库",
  devices: "设备",
  settings: "设置",
  logs: "日志"
};

function switchPcPage(name) {
  document.querySelectorAll(".pc-nav-item").forEach(function (item) {
    item.classList.toggle("active", item.dataset.pcPage === name);
  });
  document.querySelectorAll(".pc-page").forEach(function (panel) {
    panel.classList.toggle("active", panel.dataset.pcPanel === name);
  });
  document.getElementById("pc-title").textContent = pcTitles[name] || pcTitles.overview;
  document.querySelectorAll("[data-pc-header-action]").forEach(function (action) {
    action.hidden = action.dataset.pcHeaderAction !== name;
  });
}

document.querySelectorAll("[data-pc-page]").forEach(function (item) {
  item.addEventListener("click", function () {
    switchPcPage(item.dataset.pcPage);
  });
});

document.querySelectorAll("[data-pc-jump]").forEach(function (item) {
  item.addEventListener("click", function () {
    switchPcPage(item.dataset.pcJump);
  });
});

const folderDialog = document.getElementById("folder-dialog");
document.querySelectorAll("[data-action='open-folder-dialog']").forEach(function (button) {
  button.addEventListener("click", function () {
    folderDialog.showModal();
  });
});

document.querySelector("[data-action='add-folder']").addEventListener("click", function () {
  const name = document.getElementById("folder-name").value.trim() || "新目录";
  showToast(name + " 已添加");
});

document.querySelectorAll("[data-action='scan']").forEach(function (button) {
  button.addEventListener("click", function (event) {
    const target = event.currentTarget;
    const content = target.innerHTML;
    target.disabled = true;
    target.textContent = "扫描中";
    window.setTimeout(function () {
      target.disabled = false;
      target.innerHTML = content;
      showToast("扫描完成");
    }, 900);
  });
});

document.querySelector("[data-action='save-settings']").addEventListener("click", function () {
  showToast("设置已保存");
});

document.querySelectorAll("[data-settings-tab]").forEach(function (button) {
  button.addEventListener("click", function () {
    const name = button.dataset.settingsTab;
    document.querySelectorAll("[data-settings-tab]").forEach(function (item) {
      item.classList.toggle("active", item === button);
    });
    document.querySelectorAll("[data-settings-panel]").forEach(function (panel) {
      panel.classList.toggle("active", panel.dataset.settingsPanel === name);
    });
  });
});

const tvPanels = Array.from(document.querySelectorAll(".tv-page"));
const catalogTitle = document.getElementById("catalog-title");
const catalogCount = document.getElementById("catalog-count");
const tvSectionLabel = document.getElementById("tv-section-label");
const tvView = document.getElementById("tv-view");
const tvServerLabel = document.querySelector("[data-tv-server-label]");
let tvConnected = new URLSearchParams(window.location.search).get("connected") !== "0";
const catalogLabels = {
  movies: ["电影", "128 部"],
  series: ["剧集", "58 部"],
  favorites: ["收藏", "12 部"],
  history: ["历史", "最近 30 天"]
};

function switchTvPage(name) {
  const panelName = name === "home" ? "home" : (name === "tv-settings" ? "tv-settings" : (name === "connection" ? "connection" : "catalog"));
  tvPanels.forEach(function (panel) {
    panel.classList.toggle("active", panel.dataset.tvPanel === panelName);
  });
  document.querySelectorAll(".tv-nav-item").forEach(function (item) {
    item.classList.toggle("active", item.dataset.tvPage === name);
  });
  if (catalogLabels[name]) {
    catalogTitle.textContent = catalogLabels[name][0];
    catalogCount.textContent = tvConnected ? catalogLabels[name][1] : "未连接";
    tvSectionLabel.textContent = catalogLabels[name][0];
  } else {
    tvSectionLabel.textContent = name === "tv-settings" ? "设置" : (name === "connection" ? "添加连接" : "首页");
  }
  window.setTimeout(function () {
    const target = document.querySelector(".tv-page.active .tv-focusable");
    if (target) target.focus();
  }, 20);
}

function setTvConnectionState(connected) {
  tvConnected = connected;
  tvView.classList.toggle("is-disconnected", !connected);
  tvServerLabel.textContent = connected ? "书房 Mac Studio" : "未连接";
  document.querySelectorAll("[data-add-server-label]").forEach(function (label) {
    label.textContent = connected ? "添加其他服务器" : "添加服务器";
  });
  if (catalogTitle && catalogLabels[document.querySelector(".tv-nav-item.active")?.dataset.tvPage]) {
    const activeName = document.querySelector(".tv-nav-item.active").dataset.tvPage;
    catalogCount.textContent = connected ? catalogLabels[activeName][1] : "未连接";
  }
}

setTvConnectionState(tvConnected);

document.querySelectorAll("[data-tv-page]").forEach(function (item) {
  item.addEventListener("click", function () {
    switchTvPage(item.dataset.tvPage);
  });
});

const tvSettingCategories = Array.from(document.querySelectorAll("[data-tv-setting-category]"));
const tvSettingPanels = Array.from(document.querySelectorAll("[data-tv-setting-panel]"));

function switchTvSettingCategory(name) {
  tvSettingCategories.forEach(function (item) {
    item.classList.toggle("active", item.dataset.tvSettingCategory === name);
  });
  tvSettingPanels.forEach(function (panel) {
    panel.classList.toggle("active", panel.dataset.tvSettingPanel === name);
  });
}

tvSettingCategories.forEach(function (item) {
  item.addEventListener("click", function () {
    switchTvSettingCategory(item.dataset.tvSettingCategory);
  });
});

document.querySelectorAll("[data-setting-title]").forEach(function (item) {
  item.addEventListener("click", function () {
    showToast(item.dataset.settingTitle + "设置已打开");
  });
});

document.querySelectorAll("[data-action='connect-server']").forEach(function (item) {
  item.addEventListener("click", function () {
    setTvConnectionState(true);
    showToast("已连接到书房 Mac Studio");
    switchTvPage("home");
  });
});

document.querySelector("[data-action='tv-play']").addEventListener("click", function () {
  showToast("正在播放《群星之外》");
});

document.querySelectorAll("[data-title]").forEach(function (item) {
  item.addEventListener("click", function () {
    showToast("已选择《" + item.dataset.title + "》");
  });
});

function visibleTvItems() {
  return Array.from(document.querySelectorAll("#tv-view.active .tv-focusable")).filter(function (item) {
    const rect = item.getBoundingClientRect();
    return rect.width > 0 && rect.height > 0;
  });
}

function moveTvFocus(direction) {
  const items = visibleTvItems();
  const current = document.activeElement;
  if (!items.includes(current)) {
    if (items[0]) items[0].focus();
    return;
  }
  const origin = current.getBoundingClientRect();
  const ox = origin.left + origin.width / 2;
  const oy = origin.top + origin.height / 2;
  const candidates = items.filter(function (item) {
    return item !== current;
  }).map(function (item) {
    const rect = item.getBoundingClientRect();
    const dx = rect.left + rect.width / 2 - ox;
    const dy = rect.top + rect.height / 2 - oy;
    const valid = direction === "left" ? dx < -4 : direction === "right" ? dx > 4 : direction === "up" ? dy < -4 : dy > 4;
    if (!valid) return null;
    const primary = direction === "left" || direction === "right" ? Math.abs(dx) : Math.abs(dy);
    const secondary = direction === "left" || direction === "right" ? Math.abs(dy) : Math.abs(dx);
    return { item: item, score: primary + secondary * 2 };
  }).filter(Boolean).sort(function (a, b) {
    return a.score - b.score;
  });
  if (candidates[0]) candidates[0].item.focus();
}

document.addEventListener("keydown", function (event) {
  if (!document.body.classList.contains("tv-mode")) return;
  const directions = {
    ArrowLeft: "left",
    ArrowRight: "right",
    ArrowUp: "up",
    ArrowDown: "down"
  };
  if (directions[event.key]) {
    event.preventDefault();
    moveTvFocus(directions[event.key]);
  } else if (event.key === "Escape") {
    event.preventDefault();
    switchTvPage("home");
  }
});

function updateTvTime() {
  document.getElementById("tv-time").textContent = new Intl.DateTimeFormat("zh-CN", {
    hour: "2-digit",
    minute: "2-digit",
    hour12: false
  }).format(new Date());
}

updateTvTime();
window.setInterval(updateTvTime, 30000);

const pageParams = new URLSearchParams(window.location.search);
const requestedView = pageParams.get("view");
if (requestedView === "tv" || requestedView === "pc") switchPrototype(requestedView);

const requestedPcPage = pageParams.get("pcPage");
if (requestedPcPage && pcTitles[requestedPcPage]) switchPcPage(requestedPcPage);

const requestedTvPage = pageParams.get("tvPage");
if (requestedTvPage && (catalogLabels[requestedTvPage] || requestedTvPage === "home" || requestedTvPage === "tv-settings" || requestedTvPage === "connection")) {
  switchTvPage(requestedTvPage);
}
