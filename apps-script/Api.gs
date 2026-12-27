/**
 * 第 1 階段：給 APP 用的網頁 API（Web App）。
 *
 * 部署：Apps Script 編輯器 →「部署 → 新增部署作業 → 網頁應用程式」
 *   執行身分：我　／　誰可以存取：所有人
 * 需要的指令碼屬性：
 *   API_KEY   一串隨機密碼，APP 設定頁要填一樣的（可執行 generateApiKey 產生）
 *
 * 請求一律用 POST，內容是 JSON：
 *   {"key": "...", "action": "ping"}
 *   {"key": "...", "action": "pull"}                       → 回傳 items 全部列
 *   {"key": "...", "action": "push", "rows": [{"row": {...}, "base_updated_at": "..."}]}
 *
 * push 的衝突規則（規格書「離線與同步」）：
 *   - 試算表上的版本就是 APP 上次看到的版本（base_updated_at 相同）→ 直接覆蓋
 *   - 試算表在那之後被改過（例如 Claude 改的）→ updated_at 較晚的贏；
 *     輸的版本回傳給 APP 存進「衝突紀錄」
 */

const DATA_SHEET = 'items';
// 這些欄位一律存成純文字。不這樣做的話，試算表會自作主張改內容：
// ISO 時間和「1/2」變成日期、「0912345678」開頭的 0 不見、「=」開頭被當成公式。
const TEXT_COLUMNS = [
  'id', 'title', 'body', 'tags', 'start_at', 'end_at', 'remind_at', 'repeat',
  'source', 'feed_id', 'created_at', 'updated_at', 'color'
];
// 後來版本才加的欄位；試算表沒有的話，第一次寫入時自動補在最右邊
const EXTRA_COLUMNS = ['color'];
const BOOL_COLUMNS = ['all_day', 'done', 'pinned', 'deleted'];
const TZ = 'Asia/Taipei';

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
        return json_({ ok: true, server_time: nowIso_(), rows: readRows_().map(function (r) { return r.obj; }) });
      case 'push':
        return json_({ ok: true, server_time: nowIso_(), results: push_(req.rows || []) });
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
  ensureColumns_(sheet_());
  formatTextColumns();
  console.log('API_KEY 已設定：%s', key);
}

/** 補上缺少的欄位，加在最右邊，不影響既有欄位的順序。 */
function ensureColumns_(sheet) {
  const header = header_(sheet);
  EXTRA_COLUMNS.forEach(function (name) {
    if (header.indexOf(name) >= 0) return;
    const c = sheet.getLastColumn() + 1;
    if (c > sheet.getMaxColumns()) sheet.insertColumnAfter(sheet.getMaxColumns());
    sheet.getRange(1, c).setValue(name);
  });
}

/** 把文字類欄位設成純文字格式（Claude 用連接器寫入時也不會被轉成日期）。 */
function formatTextColumns() {
  const sheet = sheet_();
  const header = header_(sheet);
  TEXT_COLUMNS.forEach(function (name) {
    const c = header.indexOf(name);
    if (c >= 0) sheet.getRange(2, c + 1, sheet.getMaxRows() - 1, 1).setNumberFormat('@');
  });
}

// ---------------- 讀寫 ----------------

function sheet_() {
  const sheet = SpreadsheetApp.getActive().getSheetByName(DATA_SHEET);
  if (!sheet) throw new Error('找不到分頁 ' + DATA_SHEET);
  return sheet;
}

function header_(sheet) {
  return sheet.getRange(1, 1, 1, sheet.getLastColumn()).getValues()[0].map(function (h) {
    return String(h).trim();
  });
}

/** 讀出所有有 id 的列：[{rowNumber, obj}] */
function readRows_() {
  const sheet = sheet_();
  const values = sheet.getDataRange().getValues();
  const header = values[0].map(function (h) { return String(h).trim(); });
  const out = [];
  for (let r = 1; r < values.length; r++) {
    const obj = {};
    header.forEach(function (name, c) {
      if (name) obj[name] = normalize_(name, values[r][c]);
    });
    if (obj.id) out.push({ rowNumber: r + 1, obj: obj });
  }
  return out;
}

function normalize_(name, v) {
  if (v instanceof Date) {
    return Utilities.formatDate(v, TZ, "yyyy-MM-dd'T'HH:mm:ssXXX");
  }
  if (BOOL_COLUMNS.indexOf(name) >= 0) {
    return v === true || String(v).toUpperCase() === 'TRUE';
  }
  return v === null || v === undefined ? '' : String(v);
}

function push_(incoming) {
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    const sheet = sheet_();
    ensureColumns_(sheet);
    const header = header_(sheet);
    const existing = {};
    readRows_().forEach(function (r) { existing[r.obj.id] = r; });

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

/** 依標題列順序組出一列的值；APP 沒帶的欄位保留試算表原值。 */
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
