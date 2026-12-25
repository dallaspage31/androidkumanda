package com.kumandan.tv.network

object WebConsoleHtml {
    val HTML: String = """
<!DOCTYPE html>
<html lang="tr">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Kumandan TV Web Konsolu</title>
<style>
  :root { --bg:#0b0f17; --card:#172033; --border:#283548; --cyan:#38bdf8; --green:#22c55e; --red:#ef4444; --amber:#f59e0b; --text:#f8fafc; --muted:#94a3b8; }
  * { box-sizing:border-box; }
  body { margin:0; padding:16px; font-family:system-ui,-apple-system,sans-serif; background:var(--bg); color:var(--text); }
  .wrap { max-width:960px; margin:0 auto; display:grid; gap:14px; }
  .card { background:var(--card); border:1px solid var(--border); border-radius:12px; padding:16px; }
  h1 { margin:0 0 4px 0; font-size:22px; color:var(--cyan); }
  h2 { margin:0 0 10px 0; font-size:16px; color:var(--text); }
  .muted { color:var(--muted); font-size:13px; }
  .row { display:flex; flex-wrap:wrap; gap:8px; align-items:center; }
  button, select, input[type="text"], input[type="password"] {
    background:#1e293b; color:var(--text); border:1px solid #334155;
    border-radius:8px; padding:9px 14px; font-size:14px;
  }
  button { cursor:pointer; font-weight:600; }
  button.primary { background:#0284c7; border-color:var(--cyan); }
  button.danger { background:#7f1d1d; border-color:var(--red); }
  input[type="text"], input[type="password"] { flex:1; min-width:160px; }
  pre { background:#090d14; border:1px solid var(--border); border-radius:8px; padding:10px; font-size:12px; max-height:260px; overflow:auto; white-space:pre-wrap; word-break:break-word; }
  .badge { display:inline-block; padding:3px 9px; border-radius:99px; font-size:12px; font-weight:700; background:#1e293b; }
  .ok { color:var(--green); border:1px solid var(--green); }
  .warn { color:var(--amber); border:1px solid var(--amber); }
  .pillBtn { font-size:12px; padding:6px 10px; border-radius:99px; background:#0f172a; border:1px solid #334155; }
  table { width:100%; border-collapse:collapse; font-size:13px; }
  td, th { text-align:left; padding:8px; border-bottom:1px solid var(--border); vertical-align:middle; }
  .pinBanner { background:#261d0d; border:1px solid var(--amber); display:none; }
  .modalBackdrop { display:none; position:fixed; inset:0; background:rgba(0,0,0,0.75); z-index:999; align-items:center; justify-content:center; padding:16px; }
  .modalBox { width:100%; max-width:680px; background:var(--card); border:1px solid var(--border); border-radius:12px; padding:16px; }
  .modalBox textarea { width:100%; height:260px; background:#090d14; color:var(--text); border:1px solid #334155; border-radius:8px; padding:10px; font-family:monospace; font-size:12px; }
</style>
</head>
<body>
<div class="wrap">
  <div class="card">
    <div class="row" style="justify-content:space-between;">
      <div>
        <h1>Kumandan Web Konsolu</h1>
        <div id="statusSummary" class="muted">Yükleniyor...</div>
      </div>
      <div class="row">
        <button class="primary" onclick="copyReport()">📋 Tanı Raporunu Kopyala</button>
        <button class="danger" onclick="resetAll()">Tüm Ayarları Sıfırla</button>
      </div>
    </div>
  </div>

  <div id="pinBannerCard" class="card pinBanner">
    <div class="row">
      <div style="flex:1;">
        <b style="color:var(--amber);">🔒 Bu TV PIN Korumalı</b>
        <div class="muted">Değişiklik yapmak için TV ekranındaki 4 haneli PIN kodunu girin.</div>
      </div>
      <input type="password" id="pinInput" placeholder="4 haneli PIN" style="max-width:160px;">
      <button class="primary" onclick="savePin()">PIN Kaydet</button>
    </div>
  </div>

  <div class="card">
    <h2>⌨️ TV Tarayıcısına Hızlı Metin / Arama Gönder</h2>
    <div class="muted" style="margin-bottom:8px;">Kumanda klavyesiyle uğraşmadan film adını veya aranacak kelimeyi doğrudan TV tarayıcısındaki kutuya yazar.</div>
    <div class="row">
      <input type="text" id="remoteTextInput" placeholder="Örn. film adı, arama kelimesi...">
      <button class="primary" onclick="sendRemoteText(true)">Yaz ve Ara</button>
      <button onclick="sendRemoteText(false)">Sadece Yaz</button>
    </div>
    <div id="remoteTextMsg" class="muted" style="margin-top:6px;"></div>
  </div>

  <div class="card">
    <h2>🌐 Tarayıcı, Hızlı Giriş Kısayolları &amp; Launcher</h2>
    <div class="row" style="margin-bottom:10px;">
      <label class="muted"><input type="checkbox" id="launcherChk" onchange="saveFlags()"> Home Koruması (ADB'siz Launcher)</label>
      <label class="muted"><input type="checkbox" id="watchdogChk" onchange="saveFlags()"> Sony TV Watchdog</label>
      <label class="muted"><input type="checkbox" id="liveTvChk" onchange="saveFlags()"> Canlı TV (tvx) Kalıcı Engel</label>
      <label class="muted"><input type="checkbox" id="adBlockChk" onchange="saveFlags()"> Reklam Engelleyici</label>
      <label class="muted"><input type="checkbox" id="redirectChk" onchange="saveFlags()"> Yönlendirme Koruması</label>
      <label class="muted"><input type="checkbox" id="desktopUaChk" onchange="saveFlags()"> Masaüstü Görünümü (Bazı sitelerde Cloudflare engelleyebilir)</label>
    </div>
    <div class="row" style="margin-bottom:10px;">
      <select id="zoomSelect" onchange="saveFlags()">
        <option value="100">Yakınlaştırma: %100</option>
        <option value="115">Yakınlaştırma: %115</option>
        <option value="130">Yakınlaştırma: %130</option>
        <option value="150">Yakınlaştırma: %150</option>
      </select>
      <select id="cursorSelect" onchange="saveFlags()">
        <option value="0">İmleç Hızı: Hassas</option>
        <option value="1">İmleç Hızı: Dengeli</option>
        <option value="2">İmleç Hızı: Hızlı</option>
      </select>
      <button onclick="openInTv('')">🌐 TV'de Tarayıcıyı Aç</button>
    </div>
    <div class="row" style="margin-bottom:10px;">
      <input type="text" id="bmTitleInput" placeholder="Site Başlığı (örn. Favori Dizi Sitesi)">
      <input type="text" id="bmUrlInput" placeholder="https://...">
      <button class="primary" onclick="addBookmark()">+ Kısayol Ekle</button>
      <button onclick="openInTv(document.getElementById('bmUrlInput').value)">TV'de Aç</button>
    </div>
    <table>
      <thead><tr><th>Başlık</th><th>Adres</th><th></th></tr></thead>
      <tbody id="bookmarksBody"></tbody>
    </table>
  </div>

  <div class="card">
    <h2>🎮 Tuş Kuralları &amp; Sony RMF-TX310E Ekle/Düzenle</h2>
    <div class="muted" style="margin-bottom:8px;">TV veya Amazon/Google Play gibi bir tuşa TV karşısında basıp aşağıdaki algılanan listeden tek tıkla kural ekleyebilir ya da mevcut kuralı düzenleyebilirsiniz.</div>
    <div style="margin-bottom:10px;">
      <div class="muted" style="margin-bottom:4px;"><b>Son Basılan Tuşlar (Tek Tıkla Seç):</b></div>
      <div id="recentKeysRow" class="row"></div>
    </div>
    <div style="margin-bottom:12px;">
      <div class="muted" style="margin-bottom:4px;"><b>Sony RMF-TX310E Hazır Tuşlar:</b></div>
      <div id="presetsRow" class="row"></div>
    </div>

    <div class="row" style="margin-bottom:10px; background:#0f172a; padding:10px; border-radius:8px;">
      <input type="hidden" id="ruleIdInput">
      <input type="text" id="ruleLabelInput" placeholder="Tuş Adı (örn. TV Tuşu)">
      <input type="text" id="ruleKeyInput" placeholder="keyCode" style="max-width:95px;">
      <input type="text" id="ruleScanInput" placeholder="scanCode" style="max-width:95px;">
      <select id="ruleActionSelect"></select>
      <select id="ruleAppSelect"><option value="">-- Uygulama Seç (Gerekirse) --</option></select>
      <input type="text" id="ruleUrlInput" placeholder="Site URL (OPEN_BROWSER_URL için)">
      <select id="ruleLongActionSelect"><option value="">Uzun Basış: Yok</option></select>
      <label class="muted"><input type="checkbox" id="ruleMatchKeyOnlyChk" checked> IR+BT Esnek Eşle</label>
      <button class="primary" onclick="saveRule()">Kuralı Kaydet</button>
      <button onclick="clearRuleForm()">Temizle</button>
    </div>

    <table>
      <thead><tr><th>Tuş</th><th>Kodlar</th><th>Kısa / Uzun Aksiyon</th><th></th></tr></thead>
      <tbody id="rulesBody"></tbody>
    </table>
  </div>

  <div class="card">
    <h2>📦 Telefondan APK Güncelle, GitHub OTA &amp; Yedekleme</h2>
    <div class="row" style="margin-bottom:10px;">
      <input type="file" id="apkInput" accept=".apk">
      <button class="primary" onclick="uploadApk()">APK Yükle ve TV'de Kur</button>
    </div>
    <div class="row" style="margin-bottom:10px;">
      <input type="text" id="otaUrlInput" placeholder="https://api.github.com/repos/dallaspage31/androidkumanda/releases/latest">
      <button onclick="triggerOta(false)">Güncelleme Kontrol Et</button>
      <button onclick="triggerOta(true)">Zorla Kur</button>
    </div>
    <div class="row">
      <button onclick="downloadBackup()">⬇️ Yedeği İndir (.json)</button>
      <input type="file" id="backupInput" accept=".json">
      <button onclick="restoreBackup()">⬆️ Yedeği Geri Yükle</button>
    </div>
    <div id="otaMsg" class="muted" style="margin-top:8px;"></div>
  </div>

  <div class="card">
    <div class="row" style="justify-content:space-between; margin-bottom:8px;">
      <h2 style="margin:0;">Canlı Tanı Logları</h2>
      <div class="row">
        <button onclick="copyLogs()">Logları Kopyala</button>
        <button onclick="clearLogs()">Temizle</button>
        <button onclick="refreshAll()">Yenile</button>
      </div>
    </div>
    <pre id="logsPre"></pre>
  </div>
</div>

<div id="copyModal" class="modalBackdrop">
  <div class="modalBox">
    <div class="row" style="justify-content:space-between; margin-bottom:8px;">
      <h2 style="margin:0;">Metni Seç ve Kopyala</h2>
      <button onclick="closeCopyModal()">Kapat</button>
    </div>
    <div class="muted" style="margin-bottom:8px;">HTTP bağlantısında tarayıcı otomatik panoya erişemedi; aşağıdakini seçip Kopyala deyin.</div>
    <textarea id="copyModalArea" readonly></textarea>
  </div>
</div>

<script>
let lastStatus = null;
let lastLogsText = '';
let cachedAppsLoaded = false;

function getPin() {
  return localStorage.getItem('kumandan_pin') || '';
}

function savePin() {
  const val = document.getElementById('pinInput').value.trim();
  localStorage.setItem('kumandan_pin', val);
  refreshAll();
}

function apiFetch(url, opts) {
  opts = opts || {};
  opts.headers = Object.assign({}, opts.headers || {});
  const pin = getPin();
  if (pin) opts.headers['X-Kumandan-Pin'] = pin;
  return fetch(url, opts);
}

function copyTextSafe(text, okMsg) {
  if (window.isSecureContext && navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(text).then(function() {
      alert(okMsg);
    }).catch(function() {
      legacyCopy(text, okMsg);
    });
    return;
  }
  legacyCopy(text, okMsg);
}

function legacyCopy(text, okMsg) {
  try {
    var ta = document.createElement('textarea');
    ta.value = text;
    ta.style.position = 'fixed';
    ta.style.left = '-9999px';
    ta.style.top = '0';
    document.body.appendChild(ta);
    ta.focus();
    ta.select();
    var ok = document.execCommand('copy');
    document.body.removeChild(ta);
    if (ok) {
      alert(okMsg);
      return;
    }
  } catch (e) {}
  showCopyModal(text);
}

function showCopyModal(text) {
  var modal = document.getElementById('copyModal');
  var box = document.getElementById('copyModalArea');
  box.value = text;
  modal.style.display = 'flex';
  box.focus();
  box.select();
}

function closeCopyModal() {
  document.getElementById('copyModal').style.display = 'none';
}

function fillRuleForm(label, keyCode, scanCode, id, actionType, targetPkg, targetUrl, longAction, matchOnly) {
  document.getElementById('ruleIdInput').value = id || '';
  document.getElementById('ruleLabelInput').value = label || '';
  document.getElementById('ruleKeyInput').value = keyCode != null ? keyCode : '';
  document.getElementById('ruleScanInput').value = scanCode != null ? scanCode : '';
  if (actionType) document.getElementById('ruleActionSelect').value = actionType;
  if (targetPkg != null) document.getElementById('ruleAppSelect').value = targetPkg;
  document.getElementById('ruleUrlInput').value = targetUrl || '';
  document.getElementById('ruleLongActionSelect').value = longAction || '';
  document.getElementById('ruleMatchKeyOnlyChk').checked = matchOnly !== false;
  document.getElementById('ruleLabelInput').scrollIntoView({ behavior: 'smooth', block: 'center' });
}

function clearRuleForm() {
  fillRuleForm('', '', '', '', 'BLOCK_NONE', '', '', '', true);
}

async function ensureAppsLoaded() {
  if (cachedAppsLoaded) return;
  try {
    const res = await apiFetch('/api/apps');
    const data = await res.json();
    const sel = document.getElementById('ruleAppSelect');
    const curVal = sel.value;
    sel.innerHTML = '<option value="">-- Uygulama Seç (LAUNCH_APP ise) --</option>';
    for (const a of (data.apps || [])) {
      const opt = document.createElement('option');
      opt.value = a.packageName;
      opt.textContent = a.label + ' (' + a.packageName + ')';
      opt.dataset.label = a.label;
      sel.appendChild(opt);
    }
    sel.value = curVal;
    cachedAppsLoaded = true;
  } catch (e) {}
}

function populateActionSelects(actions) {
  const shortSel = document.getElementById('ruleActionSelect');
  const longSel = document.getElementById('ruleLongActionSelect');
  if (shortSel.options.length === 0 && actions) {
    for (const a of actions) {
      const o1 = document.createElement('option');
      o1.value = a.name;
      o1.textContent = a.titleTr;
      shortSel.appendChild(o1);

      const o2 = document.createElement('option');
      o2.value = a.name;
      o2.textContent = 'Uzun: ' + a.titleTr;
      longSel.appendChild(o2);
    }
  }
}

async function refreshAll() {
  try {
    const [stRes, logRes] = await Promise.all([apiFetch('/api/status'), apiFetch('/api/logs')]);
    const st = await stRes.json();
    const lg = await logRes.json();
    lastStatus = st;
    lastLogsText = lg.text || '';

    document.getElementById('pinBannerCard').style.display = st.pinRequired ? 'block' : 'none';
    if (st.pinRequired && !document.getElementById('pinInput').value && getPin()) {
      document.getElementById('pinInput').value = getPin();
    }

    document.getElementById('statusSummary').innerHTML =
      'Sürüm: <b>v' + st.appVersion + '</b> · Cihaz: <b>' + esc(st.device) + '</b> · Android ' + esc(st.androidVersion) + ' (API ' + st.apiLevel + ') · ' +
      'Erişilebilirlik: <span class="badge ' + (st.serviceConnected ? 'ok' : 'warn') + '">' +
      (st.serviceConnected ? 'AKTİF' : 'KAPALI') + '</span>';

    populateActionSelects(st.actions);
    ensureAppsLoaded();

    document.getElementById('watchdogChk').checked = !!st.config.watchdogEnabled;
    document.getElementById('launcherChk').checked = !!st.config.launcherTakeoverEnabled;
    document.getElementById('liveTvChk').checked = !!st.config.alwaysBlockLiveTv;
    document.getElementById('adBlockChk').checked = st.config.adBlockEnabled !== false;
    document.getElementById('redirectChk').checked = st.config.strictRedirectGuard !== false;
    document.getElementById('desktopUaChk').checked = !!st.config.desktopUserAgent;

    var zoomSel = document.getElementById('zoomSelect');
    if (document.activeElement !== zoomSel) zoomSel.value = String(st.config.browserZoomPercent || 100);
    var curSel = document.getElementById('cursorSelect');
    if (document.activeElement !== curSel) curSel.value = String(st.config.cursorSpeedMode != null ? st.config.cursorSpeedMode : 1);

    if (document.activeElement !== document.getElementById('otaUrlInput')) {
      document.getElementById('otaUrlInput').value = st.config.otaUrl || '';
    }

    const rkRow = document.getElementById('recentKeysRow');
    rkRow.innerHTML = '';
    if (!st.recentKeys || st.recentKeys.length === 0) {
      rkRow.innerHTML = '<span class="muted">Henüz tuş algılanmadı.</span>';
    } else {
      for (const k of st.recentKeys) {
        const b = document.createElement('button');
        b.className = 'pillBtn';
        b.textContent = k.friendlyLabel + ' (' + k.keyCode + '/' + k.scanCode + ') · ' + k.timestamp;
        b.onclick = () => fillRuleForm(k.friendlyLabel, k.keyCode, k.scanCode, '', 'BLOCK_NONE', '', '', '', true);
        rkRow.appendChild(b);
      }
    }

    const prRow = document.getElementById('presetsRow');
    if (prRow.childElementCount === 0 && st.presets) {
      for (const p of st.presets) {
        const b = document.createElement('button');
        b.className = 'pillBtn';
        b.textContent = p.label;
        b.title = p.description;
        b.onclick = () => fillRuleForm(p.label, p.keyCode, p.scanCode, '', 'BLOCK_NONE', '', '', '', true);
        prRow.appendChild(b);
      }
    }

    const bmb = document.getElementById('bookmarksBody');
    bmb.innerHTML = '';
    for (const bm of (st.bookmarks || [])) {
      const tr = document.createElement('tr');
      tr.innerHTML = '<td><b>' + esc(bm.title) + '</b></td>' +
        '<td class="muted">' + esc(bm.url) + '</td>' +
        '<td class="row"><button class="primary" onclick="openInTv(\'' + escAttr(bm.url) + '\')">TV\'de Aç</button>' +
        '<button onclick="editBookmarkPrompt(\'' + escAttr(bm.id) + '\', \'' + escAttr(bm.title) + '\', \'' + escAttr(bm.url) + '\')">Düzenle</button>' +
        '<button class="danger" onclick="delBookmark(\'' + escAttr(bm.id) + '\')">Sil</button></td>';
      bmb.appendChild(tr);
    }

    const tb = document.getElementById('rulesBody');
    tb.innerHTML = '';
    if (!st.rules || st.rules.length === 0) {
      tb.innerHTML = '<tr><td colspan="4" class="muted">Henüz kural yok. Yukarıdan hazır Sony tuşlarını veya son basılan tuşu seçebilirsiniz.</td></tr>';
    } else {
      for (const r of st.rules) {
        const tr = document.createElement('tr');
        const longDesc = r.longPressActionTitleTr ? ' <br><span class="muted">Uzun: ' + esc(r.longPressActionTitleTr) + '</span>' : '';
        const appInfo = r.targetAppLabel ? ' (' + r.targetAppLabel + ')' : (r.targetUrl ? ' (' + r.targetUrl + ')' : '');
        tr.innerHTML = '<td><b>' + esc(r.label) + '</b></td>' +
          '<td>key=' + r.keyCode + ', scan=' + r.scanCode + '</td>' +
          '<td>' + esc(r.actionTitleTr + appInfo) + longDesc + '</td>' +
          '<td class="row"></td>';
        const btnCell = tr.lastElementChild;
        const editBtn = document.createElement('button');
        editBtn.textContent = 'Düzenle';
        editBtn.onclick = () => fillRuleForm(
          r.label, r.keyCode, r.scanCode, r.id, r.actionType,
          r.targetPackage || '', r.targetUrl || '', r.longPressActionType || '', !!r.matchKeyCodeOnly
        );
        const delBtn = document.createElement('button');
        delBtn.className = 'danger';
        delBtn.textContent = 'Sil';
        delBtn.onclick = () => delRule(r.id);
        btnCell.appendChild(editBtn);
        btnCell.appendChild(delBtn);
        tb.appendChild(tr);
      }
    }
    document.getElementById('logsPre').textContent = lastLogsText;
  } catch (e) {}
}

function esc(s) {
  return String(s).replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
}
function escAttr(s) {
  return String(s).replace(/['"\\]/g, '');
}

async function sendRemoteText(submit) {
  const txt = document.getElementById('remoteTextInput').value;
  const msg = document.getElementById('remoteTextMsg');
  if (!txt) { msg.textContent = 'Önce bir metin yazın.'; return; }
  const res = await apiFetch('/api/browser/input', {
    method:'POST',
    headers:{'Content-Type':'application/json'},
    body: JSON.stringify({ text: txt, submit: submit })
  });
  const data = await res.json();
  msg.textContent = data.message || (data.ok ? 'Gönderildi.' : 'Hata.');
  if (data.ok && submit) document.getElementById('remoteTextInput').value = '';
}

async function addBookmark() {
  const title = document.getElementById('bmTitleInput').value.trim();
  const url = document.getElementById('bmUrlInput').value.trim();
  if (!url) return;
  await apiFetch('/api/bookmarks', { method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({title, url}) });
  document.getElementById('bmTitleInput').value = '';
  document.getElementById('bmUrlInput').value = '';
  refreshAll();
}

function editBookmarkPrompt(id, oldTitle, oldUrl) {
  const title = prompt('Başlık:', oldTitle);
  if (title === null) return;
  const url = prompt('Yeni URL:', oldUrl);
  if (!url) return;
  apiFetch('/api/bookmarks', { method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({id, title, url}) })
    .then(() => refreshAll());
}

async function delBookmark(id) {
  await apiFetch('/api/bookmarks/' + encodeURIComponent(id), { method:'DELETE' });
  refreshAll();
}

async function openInTv(url) {
  await apiFetch('/api/browser/open', { method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({url: url || ''}) });
}

async function saveRule() {
  const appSel = document.getElementById('ruleAppSelect');
  const selectedOpt = appSel.options[appSel.selectedIndex];
  const targetAppLabel = selectedOpt && selectedOpt.dataset ? (selectedOpt.dataset.label || '') : '';
  const body = {
    id: document.getElementById('ruleIdInput').value,
    label: document.getElementById('ruleLabelInput').value,
    keyCode: parseInt(document.getElementById('ruleKeyInput').value || '0', 10),
    scanCode: parseInt(document.getElementById('ruleScanInput').value || '0', 10),
    actionType: document.getElementById('ruleActionSelect').value,
    targetPackage: appSel.value,
    targetAppLabel: targetAppLabel,
    targetUrl: document.getElementById('ruleUrlInput').value,
    longPressActionType: document.getElementById('ruleLongActionSelect').value,
    matchKeyCodeOnly: document.getElementById('ruleMatchKeyOnlyChk').checked
  };
  const res = await apiFetch('/api/rules', {
    method:'POST',
    headers:{'Content-Type':'application/json'},
    body: JSON.stringify(body)
  });
  const data = await res.json();
  if (!data.ok) {
    alert(data.message || 'Kural kaydedilemedi.');
    return;
  }
  clearRuleForm();
  refreshAll();
}

async function saveFlags() {
  const body = {
    watchdogEnabled: document.getElementById('watchdogChk').checked,
    launcherTakeoverEnabled: document.getElementById('launcherChk').checked,
    alwaysBlockLiveTv: document.getElementById('liveTvChk').checked,
    adBlockEnabled: document.getElementById('adBlockChk').checked,
    strictRedirectGuard: document.getElementById('redirectChk').checked,
    desktopUserAgent: document.getElementById('desktopUaChk').checked,
    browserZoomPercent: parseInt(document.getElementById('zoomSelect').value, 10),
    cursorSpeedMode: parseInt(document.getElementById('cursorSelect').value, 10)
  };
  await apiFetch('/api/config', { method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify(body) });
  refreshAll();
}

async function delRule(id) {
  await apiFetch('/api/rules/' + encodeURIComponent(id), { method:'DELETE' });
  refreshAll();
}

async function resetAll() {
  if (!confirm('Tüm tuş kuralları ve ayarlar sıfırlansın mı?')) return;
  await apiFetch('/api/reset', { method:'POST' });
  refreshAll();
}

function uploadApk() {
  const f = document.getElementById('apkInput').files[0];
  const msg = document.getElementById('otaMsg');
  if (!f) { msg.textContent = 'Önce bir .apk dosyası seçin.'; return; }
  msg.textContent = 'Yükleniyor: %0 (' + Math.round(f.size / 1024) + ' KB)...';
  var xhr = new XMLHttpRequest();
  xhr.open('POST', '/api/upload-apk', true);
  if (getPin()) xhr.setRequestHeader('X-Kumandan-Pin', getPin());
  xhr.upload.onprogress = function(ev) {
    if (ev.lengthComputable && ev.total > 0) {
      var pct = Math.min(100, Math.round((ev.loaded / ev.total) * 100));
      msg.textContent = 'Yükleniyor: %' + pct + ' (' + Math.round(ev.loaded / 1024) + ' / ' + Math.round(ev.total / 1024) + ' KB)...';
    }
  };
  xhr.onload = function() {
    try {
      var data = JSON.parse(xhr.responseText || '{}');
      msg.textContent = data.message || ('Tamamlandı (HTTP ' + xhr.status + ').');
    } catch (e) {
      msg.textContent = 'Sunucu yanıtı okunamadı (HTTP ' + xhr.status + ').';
    }
  };
  xhr.onerror = function() {
    msg.textContent = 'Bağlantı hatası! TV ve telefon aynı ağda mı?';
  };
  xhr.send(f);
}

async function triggerOta(forceInstall) {
  const otaUrl = document.getElementById('otaUrlInput').value;
  await apiFetch('/api/config', { method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({otaUrl}) });
  const msg = document.getElementById('otaMsg');
  msg.textContent = 'GitHub üzerinden kontrol ediliyor...';
  const res = await apiFetch('/api/ota-check', {
    method:'POST',
    headers:{'Content-Type':'application/json'},
    body:JSON.stringify({otaUrl, forceInstall})
  });
  const data = await res.json();
  msg.textContent = data.message || 'Tamamlandı.';
}

async function downloadBackup() {
  const res = await apiFetch('/api/backup/export');
  if (!res.ok) { alert('Yedek indirilemedi (PIN kontrol edin).'); return; }
  const text = await res.text();
  const blob = new Blob([text], { type: 'application/json' });
  const a = document.createElement('a');
  a.href = URL.createObjectURL(blob);
  a.download = 'kumandan-yedek.json';
  a.click();
}

async function restoreBackup() {
  const f = document.getElementById('backupInput').files[0];
  if (!f) { alert('Önce bir .json yedek dosyası seçin.'); return; }
  const text = await f.text();
  const res = await apiFetch('/api/backup/import', { method:'POST', headers:{'Content-Type':'application/json'}, body: text });
  const data = await res.json();
  document.getElementById('otaMsg').textContent = data.ok ? '✅ Yedek geri yüklendi.' : '❌ Yedek yüklenemedi.';
  refreshAll();
}

async function clearLogs() {
  await apiFetch('/api/logs/clear', { method:'POST' });
  refreshAll();
}

function copyLogs() {
  copyTextSafe(lastLogsText, 'Loglar panoya kopyalandı.');
}

function copyReport() {
  const st = lastStatus;
  if (!st) return;
  const report = [
    '=== KUMANDAN TANI RAPORU ===',
    'Surum: v' + st.appVersion,
    'Cihaz: ' + st.device + ' | Android ' + st.androidVersion + ' (API ' + st.apiLevel + ')',
    'Erisilebilirlik: ' + (st.serviceConnected ? 'AKTIF' : 'KAPALI'),
    'Ayarlar: ' + JSON.stringify(st.config),
    '',
    '--- Tanimli Tuslar (' + st.rules.length + ') ---',
    JSON.stringify(st.rules),
    '',
    '--- Son Loglar ---',
    lastLogsText
  ].join('\n');
  copyTextSafe(report, 'Tam tanı raporu panoya kopyalandı! Sohbete yapıştırabilirsin.');
}

refreshAll();
setInterval(refreshAll, 2500);
</script>
</body>
</html>
    """.trimIndent()
}
