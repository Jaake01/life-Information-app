/**
 * 網頁 API（Web App）：給 APP 和 GitHub Actions 用。第 1 階段起，第 2 階段加上 feed／mutes／watch。
 *
 * 部署：Apps Script 編輯器 →「部署 → 新增部署作業 → 網頁應用程式」
 *   執行身分：我　／　誰可以存取：所有人
 * 需要的指令碼屬性：
 *   API_KEY   一串隨機密碼，APP 設定頁和 GitHub Secrets 要填一樣的（可執行 generateApiKey 產生）
 *
 * 請求一律用 POST，內容是 JSON，都要帶 "key"：
 *   APP 用：
 *     {"action": "ping"}
 *     {"action": "pull"}       → items 全部列，加上 feed（資訊卡片）和 mutes（沒興趣清單）
 *     {"action": "push", "rows": [{"row": {...}, "base_updated_at": "..."}]}
 *     {"action": "mute", "id": "...", "scope": "event|brand", "value": "...", "feed_id": "..."}
 *     {"action": "unmute", "scope": "event|brand", "value": "..."}   → 恢復通知
 *   GitHub Actions 用：
 *     {"action": "feed_context"}  → watch、mutes、feed、meta、items_by_feed
 *     {"action": "feed_write", "feed": [...], "items": [...], "notify": [...]}
 *
 * push 的衝突規則（規格書「離線與同步」）：
 *   - 試算表上的版本就是 APP 上次看到的版本（base_updated_at 相同）→ 直接覆蓋
 *   - 試算表在那之後被改過（例如 Claude 改的）→ updated_at 較晚的贏；
 *     輸的版本回傳給 APP 存進「衝突紀錄」
 */

const DATA_SHEET = 'items';
const HEADERS = {
  items: ['id', 'type', 'title', 'body', 'tags', 'start_at', 'end_at', 'all_day', 'remind_at', 'repeat', 'done',
    'pinned', 'source', 'feed_id', 'created_at', 'updated_at', 'deleted', 'color'],
  feed: ['id', 'kind', 'dedupe_key', 'title', 'artist_or_brand', 'venue', 'event_date', 'sale_start', 'deal_start',
    'deal_end', 'price', 'url', 'source_name', 'first_seen', 'stage', 'updated_at', 'deleted'],
  mutes: ['id', 'scope', 'value', 'created_at', 'updated_at', 'deleted'],
  watch: ['id', 'kind', 'keyword', 'region', 'enabled', 'updated_at', 'deleted'],
  meta: ['key', 'value']
};
// 這些欄位一律存成純文字。不這樣做的話，試算表會自作主張改內容：
// ISO 時間和「1/2」變成日期、「0912345678」開頭的 0 不見、「=」開頭被當成公式。
const TEXT_COLUMNS = ['id', 'title', 'body', 'tags', 'start_at', 'end_at', 'remind_at', 'repeat', 'source', 'feed_id',
  'created_at', 'updated_at', 'color', 'dedupe_key', 'artist_or_brand', 'venue', 'event_date', 'sale_start', 'deal_start',
  'deal_end', 'price', 'url', 'source_name', 'first_seen', 'value', 'keyword'];
const DATE_ONLY_COLUMNS = ['event_date', 'deal_start', 'deal_end'];
const BOOL_COLUMNS = ['all_day', 'done', 'pinned', 'deleted', 'enabled'];
const TZ = 'Asia/Taipei';
const FEED_PULL_DAYS = 120; // APP 只拉最近這麼多天的資訊卡片

function doPost(e) {
  try {
    const req = JSON.parse((e && e.postData && e.postData.contents) || '{}');
    const expected = PropertiesService.getScriptProperties().getProperty('API_KEY');
    if (!expected) return json_({ ok: false, error: '伺服器沒有設定 API_KEY' });
    if (req.key !== expected) return json_({ ok: false, error: 'API 金鑰錯誤' });

    switch (req.action) {
      case 'ping':
        return json_({ ok: true, server_time: nowIso_() });
      case 'pull':
        return json_({
          ok: true,
          server_time: nowIso_(),
          rows: readRows_(DATA_SHEET).map(function (r) { return r.obj; }),
          feed: recentFeed_(),
          mutes: readRows_('mutes', true).map(function (r) { return r.obj; })
            .filter(function (m) { return !m.deleted; })
        });
      case 'push':
        return json_({ ok: true, server_time: nowIso_(), results: push_(req.rows || []) });
      case 'mute':
        return json_({ ok: true, server_time: nowIso_(), result: mute_(req) });
      case 'unmute':
        return json_({ ok: true, server_time: nowIso_(), result: unmute_(req) });
      case 'feed_context':
        return json_(feedContext_());
      case 'feed_write':
        return json_({ ok: true, summary: feedWrite_(req) });
      default:
        return json_({ ok: false, error: '不認得的 action：' + req.action });
    }
  } catch (err) {
    console.error(err);
    return json_({ ok: false, error: String(err) });
  }
}

/** 用瀏覽器打開網址時顯示，確認部署成功。 */
function doGet() {
  return json_({ ok: true, message: '生活 APP API 運作中，請用 POST 呼叫' });
}

/** 產生 API_KEY 並存進指令碼屬性；執行記錄會印出來，複製到 APP 設定頁。 */
function generateApiKey() {
  const key = Utilities.getUuid().replace(/-/g, '') + Utilities.getUuid().replace(/-/g, '');
  PropertiesService.getScriptProperties().setProperty('API_KEY', key);
  ensureColumns_(sheet_(DATA_SHEET), HEADERS.items);
  formatTextColumns();
  console.log('API_KEY 已設定：%s', key);
}

/** 補上缺少的欄位，加在最右邊，不影響既有欄位的順序。回傳補了哪些。 */
function ensureColumns_(sheet, want) {
  const have = sheet.getLastColumn() > 0 ? header_(sheet) : [];
  const missing = want.filter(function (h) { return have.indexOf(h) < 0; });
  if (!missing.length) return missing;
  const start = sheet.getLastColumn() + 1;
  const lack = start + missing.length - 1 - sheet.getMaxColumns();
  if (lack > 0) sheet.insertColumnsAfter(sheet.getMaxColumns(), lack);
  sheet.getRange(1, start, 1, missing.length).setValues([missing]).setFontWeight('bold');
  return missing;
}

/** 把文字類欄位設成純文字格式（Claude 用連接器寫入時也不會被轉成日期）。 */
function formatTextColumns() {
  Object.keys(HEADERS).forEach(function (name) {
    const sheet = SpreadsheetApp.getActive().getSheetByName(name);
    if (!sheet || sheet.getLastColumn() === 0) return;
    const header = header_(sheet);
    TEXT_COLUMNS.forEach(function (col) {
      const c = header.indexOf(col);
      if (c >= 0) sheet.getRange(2, c + 1, sheet.getMaxRows() - 1, 1).setNumberFormat('@');
    });
  });
}

/**
 * 第 2 階段設定：執行一次就好，重複執行也不會壞。
 * - feed、mutes、watch、meta 分頁補上標題列（已有的欄位不動，缺的加在最後）
 * - watch 沒有任何特價關鍵字時，加一筆「三商巧福」
 * - meta 加 deal_remind_time = 09:00（特價開始當天早上提醒的時間）
 */
function setupPhase2() {
  const ss = SpreadsheetApp.getActive();
  Object.keys(HEADERS).forEach(function (name) {
    let sheet = ss.getSheetByName(name);
    if (!sheet) sheet = ss.insertSheet(name);
    const added = ensureColumns_(sheet, HEADERS[name]);
    if (added.length) console.log('%s 分頁補上欄位：%s', name, added.join(', '));
    sheet.setFrozenRows(1);
  });
  formatTextColumns();

  const now = nowIso_();
  const watch = readRows_('watch');
  if (!watch.some(function (r) { return r.obj.kind === 'deal' && !r.obj.deleted; })) {
    appendObjects_('watch', [{ id: Utilities.getUuid(), kind: 'deal', keyword: '三商巧福', region: '',
      enabled: true, updated_at: now, deleted: false }]);
    console.log('watch 加入關鍵字：三商巧福');
  }
  const meta = readMeta_();
  if (!meta.deal_remind_time) {
    appendObjects_('meta', [{ key: 'deal_remind_time', value: '09:00' }]);
    console.log('meta 加入 deal_remind_time = 09:00');
  }
  console.log('第 2 階段設定完成');
}

/** 手動測試：發一則假的特價通知到手機，確認 APP 會跳資訊通知。 */
function sendTestDealNotice() {
  sendFcm_({
    type: 'feed', kind: 'deal', feed_id: 'test-' + Date.now(), dedupe_key: 'test', brand: '測試品牌',
    item_id: '', url: 'https://www.google.com/search?q=%E4%B8%89%E5%95%86%E5%B7%A7%E7%A6%8F',
    title: '🏷 測試品牌 特價 99元', body: '這是測試通知｜確認通知和三個按鈕都正常', ts: String(Date.now())
  });
}

// ---------------- 第 2 階段：資訊（feed）與沒興趣（mutes） ----------------

function recentFeed_() {
  const cutoff = Date.now() - FEED_PULL_DAYS * 86400000;
  return readRows_('feed', true).map(function (r) { return r.obj; }).filter(function (f) {
    return !f.deleted && time_(f.first_seen || f.updated_at) >= cutoff;
  });
}

function readMeta_() {
  const sheet = SpreadsheetApp.getActive().getSheetByName('meta');
  const out = {};
  if (!sheet || sheet.getLastRow() < 2) return out;
  sheet.getRange(2, 1, sheet.getLastRow() - 1, 2).getValues().forEach(function (r) {
    if (r[0]) out[String(r[0]).trim()] = r[1] instanceof Date ? Utilities.formatDate(r[1], TZ, 'HH:mm') : String(r[1]);
  });
  return out;
}

function feedContext_() {
  const itemsByFeed = {};
  readRows_(DATA_SHEET).forEach(function (r) {
    const o = r.obj;
    if (o.feed_id) itemsByFeed[o.feed_id] = { id: o.id, start_at: o.start_at, end_at: o.end_at, deleted: o.deleted };
  });
  return {
    ok: true,
    server_time: nowIso_(),
    watch: readRows_('watch', true).map(function (r) { return r.obj; }),
    mutes: readRows_('mutes', true).map(function (r) { return r.obj; }),
    feed: readRows_('feed', true).map(function (r) { return r.obj; }),
    meta: readMeta_(),
    items_by_feed: itemsByFeed
  };
}

/** GitHub Actions 寫入新消息：feed 與 items 依 id 新增或更新，再推播通知與同步訊號。 */
function feedWrite_(req) {
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  let summary;
  try {
    const f = upsertObjects_('feed', req.feed || []);
    const i = upsertObjects_(DATA_SHEET, req.items || []);
    summary = 'feed 新增 ' + f.inserted + '、更新 ' + f.updated + '；items 新增 ' + i.inserted + '、更新 ' + i.updated;
  } finally {
    lock.releaseLock();
  }
  // Apps Script 自己寫入不會觸發 onChange，所以這裡直接叫手機同步
  const failed = [];
  const attempt = function (fn) { try { fn(); } catch (err) { console.error(err); failed.push(String(err)); } };
  attempt(function () { sendSyncSignal_('actions', 'FEED', true); });
  // 不用 collapse_key：手機離線時 FCM 最多只替每支手機保留 4 種，超過的會被丟掉；重送由 APP 用 feed_id 擋
  (req.notify || []).forEach(function (n) {
    attempt(function () {
      sendFcm_({
        type: 'feed', kind: 'deal', feed_id: String(n.feed_id || ''), dedupe_key: String(n.dedupe_key || ''),
        brand: String(n.brand || ''), item_id: String(n.item_id || ''), url: String(n.url || ''),
        title: String(n.title || ''), body: String(n.body || ''), ts: String(Date.now())
      });
    });
  });
  console.log('feed_write：%s，通知 %s 則', summary, (req.notify || []).length);
  // 讓 GitHub Actions 那邊顯示失敗，才會發現推播壞了
  if (failed.length) throw new Error('資料已寫入（' + summary + '），但有 ' + failed.length + ' 則推播沒送出：' + failed[0]);
  return summary + '；通知 ' + (req.notify || []).length + ' 則';
}

/**
 * APP 按「沒興趣」：寫一筆 mutes，並把相關的行事曆項目設成刪除。
 *   scope=event：value 是 dedupe_key，刪掉 feed_id 那則消息建立的行程
 *   scope=brand：value 是品牌名稱，刪掉這個品牌還沒結束的特價行程
 * 用 APP 產生的 id 去重，同一個請求重送不會寫兩筆。
 */
function mute_(req) {
  if (['event', 'brand'].indexOf(req.scope) < 0 || !req.value) throw new Error('mute 需要 scope（event/brand）與 value');
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    const now = nowIso_();
    const mutes = readRows_('mutes').map(function (r) { return r.obj; });
    const exists = mutes.some(function (m) {
      return (req.id && m.id === req.id) || (!m.deleted && m.scope === req.scope && m.value === req.value);
    });
    if (!exists) {
      appendObjects_('mutes', [{ id: req.id || Utilities.getUuid(), scope: req.scope, value: req.value,
        created_at: now, updated_at: now, deleted: false }]);
    }

    let feedIds = [];
    if (req.scope === 'event' && req.feed_id) feedIds = [req.feed_id];
    if (req.scope === 'brand') {
      feedIds = readRows_('feed').map(function (r) { return r.obj; })
        .filter(function (f) { return f.artist_or_brand === req.value; })
        .map(function (f) { return f.id; });
    }
    const nowMs = Date.now();
    const sheet = sheet_(DATA_SHEET);
    const header = header_(sheet);
    let removed = 0;
    readRows_(DATA_SHEET).forEach(function (r) {
      const o = r.obj;
      if (o.deleted || !o.feed_id || feedIds.indexOf(o.feed_id) < 0) return;
      // 品牌封鎖只刪還沒結束的；單則封鎖一律刪
      if (req.scope === 'brand' && o.end_at && time_(o.end_at) < nowMs) return;
      o.deleted = true;
      o.updated_at = now;
      writeRows_(sheet, r.rowNumber, [toValues_(header, o, null)]);
      removed++;
    });
    return { muted: !exists, removed_items: removed };
  } finally {
    lock.releaseLock();
  }
}

/** 恢復通知：把符合的沒興趣紀錄標成刪除。已經刪掉的行程由 APP 自己決定要不要放回來。 */
function unmute_(req) {
  if (['event', 'brand'].indexOf(req.scope) < 0 || !req.value) throw new Error('unmute 需要 scope（event/brand）與 value');
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    const now = nowIso_();
    const hits = readRows_('mutes').map(function (r) { return r.obj; }).filter(function (m) {
      return !m.deleted && m.scope === req.scope && m.value === req.value;
    });
    upsertObjects_('mutes', hits.map(function (m) { return { id: m.id, deleted: true, updated_at: now }; }));
    return { unmuted: hits.length };
  } finally {
    lock.releaseLock();
  }
}

// ---------------- 讀寫 ----------------

function sheet_(name) {
  const sheet = SpreadsheetApp.getActive().getSheetByName(name || DATA_SHEET);
  if (!sheet) throw new Error('找不到分頁 ' + (name || DATA_SHEET) + '（第 2 階段請先執行 setupPhase2）');
  return sheet;
}

function header_(sheet) {
  return sheet.getRange(1, 1, 1, Math.max(sheet.getLastColumn(), 1)).getValues()[0].map(function (h) {
    return String(h).trim();
  });
}

/** 讀出某分頁所有有 id 的列：[{rowNumber, obj}]。optional=true 時分頁不存在就回傳空陣列。 */
function readRows_(name, optional) {
  const sheet = SpreadsheetApp.getActive().getSheetByName(name);
  if (!sheet) {
    if (optional) return [];
    throw new Error('找不到分頁 ' + name + '（第 2 階段請先執行 setupPhase2）');
  }
  if (sheet.getLastRow() < 1) return [];
  const values = sheet.getDataRange().getValues();
  const header = values[0].map(function (h) { return String(h).trim(); });
  const out = [];
  for (let r = 1; r < values.length; r++) {
    const obj = {};
    header.forEach(function (col, c) {
      if (col) obj[col] = normalize_(col, values[r][c]);
    });
    if (obj.id) out.push({ rowNumber: r + 1, obj: obj });
  }
  return out;
}

function normalize_(name, v) {
  if (v instanceof Date) {
    if (DATE_ONLY_COLUMNS.indexOf(name) >= 0) return Utilities.formatDate(v, TZ, 'yyyy-MM-dd');
    return Utilities.formatDate(v, TZ, "yyyy-MM-dd'T'HH:mm:ssXXX");
  }
  if (BOOL_COLUMNS.indexOf(name) >= 0) {
    if (name === 'enabled' && (v === '' || v === null)) return true; // 空白當作啟用
    return v === true || String(v).toUpperCase() === 'TRUE';
  }
  return v === null || v === undefined ? '' : String(v);
}

function push_(incoming) {
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    const sheet = sheet_(DATA_SHEET);
    ensureColumns_(sheet, HEADERS.items);
    const header = header_(sheet);
    const existing = {};
    readRows_(DATA_SHEET).forEach(function (r) { existing[r.obj.id] = r; });

    const results = [];
    const appends = [];
    incoming.forEach(function (entry) {
      const row = entry.row || {};
      const base = entry.base_updated_at || null;
      if (!row.id) return;
      const cur = existing[row.id];

      if (!cur) {
        appends.push(toValues_(header, row, null));
        results.push({ id: row.id, status: 'inserted' });
        return;
      }
      const server = cur.obj;
      if (server.updated_at === row.updated_at) {
        // 同一版本已經寫過（例如上次同步寫入成功但 APP 沒收到回應）
        results.push({ id: row.id, status: 'updated' });
        return;
      }
      if (base && server.updated_at === base) {
        writeRow_(sheet, cur.rowNumber, toValues_(header, row, server));
        results.push({ id: row.id, status: 'updated' });
        return;
      }
      // 兩邊都改過：updated_at 較晚的贏
      if (time_(row.updated_at) > time_(server.updated_at)) {
        writeRow_(sheet, cur.rowNumber, toValues_(header, row, server));
        results.push({ id: row.id, status: 'updated', overwritten: server });
      } else {
        results.push({ id: row.id, status: 'rejected', server: server });
      }
    });

    if (appends.length) {
      const start = sheet.getLastRow() + 1;
      writeRows_(sheet, start, appends);
    }
    return results;
  } finally {
    lock.releaseLock();
  }
}

/** 依 id 新增或更新多筆（沒帶的欄位保留原值）。回傳 {inserted, updated}。 */
function upsertObjects_(name, objs) {
  if (!objs.length) return { inserted: 0, updated: 0 };
  const sheet = sheet_(name);
  const header = header_(sheet);
  const existing = {};
  readRows_(name).forEach(function (r) { existing[r.obj.id] = r; });
  const appends = [];
  let updated = 0;
  objs.forEach(function (o) {
    if (!o.id) return;
    const cur = existing[o.id];
    if (cur) {
      writeRow_(sheet, cur.rowNumber, toValues_(header, o, cur.obj));
      updated++;
    } else {
      // 新的一列：沒帶 created_at 就補上
      const row = header.indexOf('created_at') >= 0 && !o.created_at ? Object.assign({ created_at: nowIso_() }, o) : o;
      appends.push(toValues_(header, row, null));
    }
  });
  if (appends.length) writeRows_(sheet, sheet.getLastRow() + 1, appends);
  return { inserted: appends.length, updated: updated };
}

function appendObjects_(name, objs) {
  const sheet = sheet_(name);
  const header = header_(sheet);
  writeRows_(sheet, sheet.getLastRow() + 1, objs.map(function (o) { return toValues_(header, o, null); }));
}

/** 依標題列順序組出一列的值；沒帶的欄位保留試算表原值。 */
function toValues_(header, row, server) {
  return header.map(function (name) {
    let v = Object.prototype.hasOwnProperty.call(row, name) ? row[name] : (server ? server[name] : '');
    if (BOOL_COLUMNS.indexOf(name) >= 0) return v === true || String(v).toUpperCase() === 'TRUE';
    return v === null || v === undefined ? '' : String(v);
  });
}

function writeRow_(sheet, rowNumber, values) {
  writeRows_(sheet, rowNumber, [values]);
}

function writeRows_(sheet, startRow, rows) {
  const header = header_(sheet);
  const range = sheet.getRange(startRow, 1, rows.length, header.length);
  // 先設成純文字，再寫值
  TEXT_COLUMNS.forEach(function (name) {
    const c = header.indexOf(name);
    if (c >= 0) sheet.getRange(startRow, c + 1, rows.length, 1).setNumberFormat('@');
  });
  range.setValues(rows);
}

function time_(iso) {
  const t = new Date(iso).getTime();
  return isNaN(t) ? 0 : t;
}

function nowIso_() {
  return Utilities.formatDate(new Date(), TZ, "yyyy-MM-dd'T'HH:mm:ssXXX");
}

function json_(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}
