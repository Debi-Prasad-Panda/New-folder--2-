const STORAGE_KEY = "luminatv_webos_source_v1";

const state = {
  tab: "live",
  source: JSON.parse(localStorage.getItem(STORAGE_KEY) || "null"),
  live: [],
  movies: [],
  series: [],
  queue: [],
  queueIndex: 0,
  hls: null,
  isVod: false
};

const el = (id) => document.getElementById(id);

function init() {
  document.querySelectorAll(".nav-btn").forEach((btn) => {
    btn.addEventListener("click", () => switchTab(btn.dataset.tab));
  });

  el("search-input").addEventListener("input", renderGrid);
  el("language-filter").addEventListener("change", renderGrid);
  el("save-source-btn").addEventListener("click", saveAndSyncSource);
  el("preset-india-btn").addEventListener("click", () => {
    el("source-mode").value = "m3u";
    el("server-url").value = "https://iptv-org.github.io/iptv/countries/in.m3u";
    saveAndSyncSource();
  });
  el("preset-global-btn").addEventListener("click", () => {
    el("source-mode").value = "m3u";
    el("server-url").value = "https://iptv-org.github.io/iptv/index.m3u";
    saveAndSyncSource();
  });
  el("close-modal-btn").addEventListener("click", closeEpisodesModal);
  el("player-back-btn").addEventListener("click", stopPlayer);
  el("player-play-btn").addEventListener("click", togglePlayPause);
  el("player-prev-btn").addEventListener("click", () => zap(-1));
  el("player-next-btn").addEventListener("click", () => zap(1));
  el("player-seek").addEventListener("input", (e) => {
    const video = el("video-player");
    if (video.duration) {
      video.currentTime = (Number(e.target.value) / 100) * video.duration;
    }
  });

  el("video-player").addEventListener("timeupdate", () => {
    const video = el("video-player");
    if (state.isVod && video.duration) {
      el("player-seek").value = String((video.currentTime / video.duration) * 100);
    }
  });

  document.addEventListener("keydown", handleRemoteKeys);

  if (state.source) {
    el("source-mode").value = state.source.mode;
    el("server-url").value = state.source.url;
    el("username").value = state.source.username || "";
    el("password").value = state.source.password || "";
    syncFromSource();
  } else {
    switchTab("settings");
  }
}

function handleRemoteKeys(e) {
  // webOS Back button is keyCode 461; Escape/Backspace for desktop testing
  if (e.keyCode === 461 || e.key === "Escape") {
    if (!el("player-overlay").classList.contains("hidden")) {
      stopPlayer();
      return;
    }
    if (!el("episodes-modal").classList.contains("hidden")) {
      closeEpisodesModal();
      return;
    }
  }
}

function switchTab(tab) {
  state.tab = tab;
  document.querySelectorAll(".nav-btn").forEach((b) => {
    b.classList.toggle("active", b.dataset.tab === tab);
  });
  const titles = {
    live: "Live TV",
    movies: "Movies",
    series: "Web Series",
    settings: "Source Setup"
  };
  el("page-title").textContent = titles[tab] || "LuminaTV";
  el("content-grid").classList.toggle("hidden", tab === "settings");
  el("settings-panel").classList.toggle("hidden", tab !== "settings");
  if (tab !== "settings") renderGrid();
}

async function saveAndSyncSource() {
  const source = {
    mode: el("source-mode").value,
    url: el("server-url").value.trim().replace(/\/+$/, ""),
    username: el("username").value.trim(),
    password: el("password").value
  };
  if (!source.url) {
    el("sync-feedback").textContent = "Please enter a valid server or playlist URL.";
    return;
  }
  state.source = source;
  localStorage.setItem(STORAGE_KEY, JSON.stringify(source));
  await syncFromSource();
}

async function syncFromSource() {
  const s = state.source;
  if (!s) return;
  el("sync-feedback").textContent = "Syncing...";
  el("source-status").textContent = "Syncing...";
  try {
    if (s.mode === "xtream") {
      const base = `${s.url}/player_api.php?username=${encodeURIComponent(s.username)}&password=${encodeURIComponent(s.password)}`;
      const [liveRes, vodRes, seriesRes] = await Promise.all([
        fetch(`${base}&action=get_live_streams`).then((r) => r.json()).catch(() => []),
        fetch(`${base}&action=get_vod_streams`).then((r) => r.json()).catch(() => []),
        fetch(`${base}&action=get_series`).then((r) => r.json()).catch(() => [])
      ]);
      state.live = (Array.isArray(liveRes) ? liveRes : []).map((c) => ({
        id: String(c.stream_id),
        title: c.name || "Channel",
        meta: c.category_id ? `Cat ${c.category_id}` : "Live",
        url: `${s.url}/live/${encodeURIComponent(s.username)}/${encodeURIComponent(s.password)}/${c.stream_id}.m3u8`
      }));
      state.movies = (Array.isArray(vodRes) ? vodRes : []).map((m) => {
        const ext = m.container_extension || "mp4";
        return {
          id: String(m.stream_id),
          title: m.name || "Movie",
          meta: [m.year, m.rating ? `★ ${m.rating}` : null].filter(Boolean).join(" • ") || "Movie",
          url: `${s.url}/movie/${encodeURIComponent(s.username)}/${encodeURIComponent(s.password)}/${m.stream_id}.${ext}`
        };
      });
      state.series = (Array.isArray(seriesRes) ? seriesRes : []).map((sr) => ({
        id: String(sr.series_id),
        title: sr.name || "Series",
        meta: [sr.releaseDate ? sr.releaseDate.slice(0, 4) : null, sr.rating ? `★ ${sr.rating}` : null].filter(Boolean).join(" • ") || "Series"
      }));
    } else if (s.mode === "m3u") {
      const text = await fetch(s.url).then((r) => r.text());
      state.live = parseM3u(text);
      state.movies = [];
      state.series = [];
    } else {
      const headers = s.password ? { "X-API-Key": s.password } : {};
      const data = await fetch(s.url, { headers }).then((r) => r.json());
      const items = Array.isArray(data) ? data : (data.channels || []);
      state.live = items.map((c, idx) => ({
        id: String(c.id || idx),
        title: c.name || c.title || "Channel",
        meta: c.category || c.group || "Live",
        url: c.streamUrl || c.url
      })).filter((c) => c.url);
    }
    el("source-status").textContent = `${state.live.length} Live • ${state.movies.length} Movies`;
    el("sync-feedback").textContent = `Synced ${state.live.length} channels, ${state.movies.length} movies, ${state.series.length} series.`;
    switchTab("live");
  } catch (err) {
    el("source-status").textContent = "Sync error";
    el("sync-feedback").textContent = `Sync failed: ${err.message}`;
  }
}

function parseM3u(text) {
  const lines = text.split(/\r?\n/);
  const out = [];
  let currentTitle = "";
  for (const line of lines) {
    const trimmed = line.trim();
    if (trimmed.startsWith("#EXTINF:")) {
      const idx = trimmed.indexOf(",");
      currentTitle = idx >= 0 ? trimmed.slice(idx + 1).trim() : "Channel";
    } else if (trimmed && !trimmed.startsWith("#")) {
      out.push({ id: String(out.length + 1), title: currentTitle || `Channel ${out.length + 1}`, meta: "Live", url: trimmed });
      currentTitle = "";
    }
  }
  return out;
}

function renderGrid() {
  const grid = el("content-grid");
  const query = el("search-input").value.trim().toLowerCase();
  const items = state.tab === "live" ? state.live : state.tab === "movies" ? state.movies : state.series;
  const filtered = items.filter((item) => !query || item.title.toLowerCase().includes(query));

  grid.innerHTML = "";
  if (filtered.length === 0) {
    grid.innerHTML = `<div class="muted">No items found.</div>`;
    return;
  }

  filtered.slice(0, 200).forEach((item, idx) => {
    const btn = document.createElement("button");
    btn.className = "media-card focusable";
    btn.tabIndex = 0;
    btn.innerHTML = `<div class="media-card-title">${escapeHtml(item.title)}</div><div class="media-card-meta">${escapeHtml(item.meta || "")}</div>`;
    btn.addEventListener("click", () => {
      if (state.tab === "series") {
        openSeriesEpisodes(item);
      } else {
        playQueue(filtered, idx, state.tab === "movies");
      }
    });
    grid.appendChild(btn);
  });
}

async function openSeriesEpisodes(series) {
  const s = state.source;
  if (!s || s.mode !== "xtream") return;
  el("modal-series-title").textContent = series.title;
  el("episodes-list").innerHTML = `<div class="muted">Loading episodes...</div>`;
  el("episodes-modal").classList.remove("hidden");

  try {
    const url = `${s.url}/player_api.php?username=${encodeURIComponent(s.username)}&password=${encodeURIComponent(s.password)}&action=get_series_info&series_id=${encodeURIComponent(series.id)}`;
    const data = await fetch(url).then((r) => r.json());
    const episodesObj = data.episodes || {};
    const episodes = [];
    Object.keys(episodesObj).forEach((season) => {
      (episodesObj[season] || []).forEach((ep) => {
        const ext = ep.container_extension || "mp4";
        episodes.push({
          id: String(ep.id),
          title: `${series.title} • S${season}E${ep.episode_num || ""} ${ep.title || ""}`,
          meta: `Season ${season}`,
          url: `${s.url}/series/${encodeURIComponent(s.username)}/${encodeURIComponent(s.password)}/${ep.id}.${ext}`
        });
      });
    });

    const list = el("episodes-list");
    list.innerHTML = "";
    episodes.forEach((ep, idx) => {
      const btn = document.createElement("button");
      btn.className = "secondary-btn focusable";
      btn.tabIndex = 0;
      btn.textContent = ep.title;
      btn.addEventListener("click", () => {
        closeEpisodesModal();
        playQueue(episodes, idx, true);
      });
      list.appendChild(btn);
    });
  } catch (err) {
    el("episodes-list").innerHTML = `<div class="muted">Failed to load episodes: ${err.message}</div>`;
  }
}

function closeEpisodesModal() {
  el("episodes-modal").classList.add("hidden");
}

function playQueue(queue, index, isVod) {
  state.queue = queue;
  state.queueIndex = index;
  state.isVod = isVod;
  const item = queue[index];
  if (!item) return;

  el("player-title").textContent = item.title;
  el("player-subtitle").textContent = isVod ? "On Demand" : "LIVE";
  el("player-seek").classList.toggle("hidden", !isVod);
  el("player-overlay").classList.remove("hidden");

  const video = el("video-player");
  if (state.hls) {
    state.hls.destroy();
    state.hls = null;
  }

  if (window.Hls && window.Hls.isSupported() && item.url.includes(".m3u8")) {
    const hls = new window.Hls();
    hls.loadSource(item.url);
    hls.attachMedia(video);
    state.hls = hls;
  } else {
    video.src = item.url;
  }
  video.play().catch(() => {});
  el("player-play-btn").focus();
}

function togglePlayPause() {
  const video = el("video-player");
  if (video.paused) video.play().catch(() => {});
  else video.pause();
}

function zap(delta) {
  if (!state.queue.length) return;
  const next = (state.queueIndex + delta + state.queue.length) % state.queue.length;
  playQueue(state.queue, next, state.isVod);
}

function stopPlayer() {
  const video = el("video-player");
  video.pause();
  video.removeAttribute("src");
  if (state.hls) {
    state.hls.destroy();
    state.hls = null;
  }
  el("player-overlay").classList.add("hidden");
}

function escapeHtml(str) {
  return String(str).replace(/[&<>"']/g, (c) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", "\"": "&quot;", "'": "&#39;"
  }[c]));
}

init();
