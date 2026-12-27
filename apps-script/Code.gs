/**
 * Google Sheets 有變動 → 發 FCM 靜默訊號叫手機同步（第 0 階段起）。
 * 第 2 階段起也負責發「資訊通知」（sendFcm_，由 Api.gs 的 feed_write 呼叫）。
 *
 * 設定方式見 docs/PHASE0_SETUP.md。需要的「指令碼屬性」(Script Properties)：
 *   FCM_SERVICE_ACCOUNT_JSON  Firebase 服務帳戶金鑰 JSON 的完整內容
 *
 * 會用到的函式：
 *   installTriggers()      只要執行一次，安裝 onChange 觸發器
 *   sendTestSignal()       手動發一則訊號，測 APP 收不收得到
 *   installFallbackTrigger() 備案：如果 onChange 對 API 寫入不觸發，改用每分鐘檢查
 *   removeAllTriggers()    清掉本專案所有觸發器
 *
 * 注意：這支程式「不寫入」試算表（避免自己觸發自己），紀錄只寫在「執行項目」記錄與指令碼屬性。
 */

const FCM_TOPIC = 'sync';
// 短時間內連續變動只發一次（毫秒）。APP 每次都是整份同步，少發幾次不會漏資料。
const THROTTLE_MS = 5000;

// ---------------- 觸發器 ----------------

/** 安裝可安裝的 onChange 觸發器（簡單觸發器 onEdit 不會被 API 寫入觸發，所以不用它）。 */
function installTriggers() {
  removeTriggersFor_('onSheetChange');
  ScriptApp.newTrigger('onSheetChange')
    .forSpreadsheet(SpreadsheetApp.getActive())
    .onChange()
    .create();
  console.log('已安裝 onChange 觸發器');
}

/** onChange 觸發器的處理函式。changeType：EDIT、INSERT_ROW、REMOVE_ROW、OTHER…… */
function onSheetChange(e) {
  const changeType = (e && e.changeType) || 'UNKNOWN';
  const who = (e && e.user && e.user.getEmail && e.user.getEmail()) || '(未知)';
  console.log('onChange 觸發：changeType=%s user=%s', changeType, who);
  recordFire_('onChange', changeType);
  sendSyncSignal_('apps_script', changeType);
}

/**
 * 備案：每分鐘檢查檔案最後修改時間，有變就發訊號。
 * 只有在測出「Claude 寫入不會觸發 onChange」時才裝。
 */
function installFallbackTrigger() {
  removeTriggersFor_('checkModified');
  ScriptApp.newTrigger('checkModified').timeBased().everyMinutes(1).create();
  PropertiesService.getScriptProperties()
    .setProperty('LAST_MODIFIED', String(getLastModified_()));
  console.log('已安裝每分鐘檢查的備案觸發器');
}

function checkModified() {
  const props = PropertiesService.getScriptProperties();
  const last = Number(props.getProperty('LAST_MODIFIED') || 0);
  const now = getLastModified_();
  if (now > last) {
    props.setProperty('LAST_MODIFIED', String(now));
    console.log('偵測到檔案修改：%s', new Date(now).toISOString());
    recordFire_('poll', 'MODIFIED');
    sendSyncSignal_('apps_script_poll', 'MODIFIED');
  }
}

function removeAllTriggers() {
  ScriptApp.getProjectTriggers().forEach(function (t) { ScriptApp.deleteTrigger(t); });
  console.log('已移除所有觸發器');
}

// ---------------- 手動測試 ----------------

/** 在編輯器裡直接執行，確認「Apps Script → FCM → 手機」這段通不通。 */
function sendTestSignal() {
  sendSyncSignal_('manual_test', 'TEST', true);
}

/** 看最近幾次觸發紀錄（onChange 有沒有被 Claude / API 寫入觸發，就看這裡）。 */
function showFireLog() {
  const log = PropertiesService.getScriptProperties().getProperty('FIRE_LOG') || '(無)';
  console.log(log);
}

// ---------------- FCM ----------------

function sendSyncSignal_(source, changeType, force) {
  const props = PropertiesService.getScriptProperties();
  const lock = LockService.getScriptLock();
  lock.waitLock(10000);
  try {
    const lastSent = Number(props.getProperty('LAST_SENT') || 0);
    if (!force && Date.now() - lastSent < THROTTLE_MS) {
      console.log('節流：%s ms 內已發過，略過', THROTTLE_MS);
      return;
    }
    props.setProperty('LAST_SENT', String(Date.now()));
  } finally {
    lock.releaseLock();
  }

  sendFcm_({
    type: 'sync',
    ts: String(Date.now()),
    source: source,
    change: String(changeType)
  }, 'sync');
}

/**
 * 發一則只帶資料的 FCM 訊息給所有裝了 APP 的手機（topic）。
 * 只放 data、不放 notification → 由 APP 自己決定要不要跳通知、跳什麼。
 * collapseKey（可省略）：手機離線時，同一個 key 的多則訊息只保留最後一則。
 */
function sendFcm_(data, collapseKey) {
  const sa = getServiceAccount_();
  const url = 'https://fcm.googleapis.com/v1/projects/' + sa.project_id + '/messages:send';
  const body = {
    message: {
      topic: FCM_TOPIC,
      data: data,
      android: {
        priority: 'HIGH',      // 高優先權才能在休眠（Doze）時馬上叫醒手機
        ttl: '86400s'
      }
    }
  };
  if (collapseKey) body.message.android.collapse_key = collapseKey;
  const res = UrlFetchApp.fetch(url, {
    method: 'post',
    contentType: 'application/json',
    headers: { Authorization: 'Bearer ' + getAccessToken_(sa) },
    payload: JSON.stringify(body),
    muteHttpExceptions: true
  });
  const code = res.getResponseCode();
  if (code !== 200) {
    throw new Error('FCM 發送失敗 HTTP ' + code + '：' + res.getContentText());
  }
  console.log('FCM 已送出（%s）：%s', data.type, res.getContentText());
}

function getServiceAccount_() {
  const raw = PropertiesService.getScriptProperties().getProperty('FCM_SERVICE_ACCOUNT_JSON');
  if (!raw) throw new Error('缺少指令碼屬性 FCM_SERVICE_ACCOUNT_JSON，請看 docs/PHASE0_SETUP.md');
  return JSON.parse(raw);
}

/** 用服務帳戶自己簽 JWT 換 OAuth access token，快取 50 分鐘。 */
function getAccessToken_(sa) {
  const cache = CacheService.getScriptCache();
  const cached = cache.get('FCM_ACCESS_TOKEN');
  if (cached) return cached;

  const now = Math.floor(Date.now() / 1000);
  const header = { alg: 'RS256', typ: 'JWT' };
  const claim = {
    iss: sa.client_email,
    scope: 'https://www.googleapis.com/auth/firebase.messaging',
    aud: 'https://oauth2.googleapis.com/token',
    iat: now,
    exp: now + 3600
  };
  const enc = function (o) {
    return Utilities.base64EncodeWebSafe(JSON.stringify(o)).replace(/=+$/, '');
  };
  const unsigned = enc(header) + '.' + enc(claim);
  const sig = Utilities.base64EncodeWebSafe(
    Utilities.computeRsaSha256Signature(unsigned, sa.private_key)
  ).replace(/=+$/, '');

  const res = UrlFetchApp.fetch('https://oauth2.googleapis.com/token', {
    method: 'post',
    payload: {
      grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
      assertion: unsigned + '.' + sig
    },
    muteHttpExceptions: true
  });
  if (res.getResponseCode() !== 200) {
    throw new Error('換 access token 失敗：' + res.getContentText());
  }
  const token = JSON.parse(res.getContentText()).access_token;
  cache.put('FCM_ACCESS_TOKEN', token, 50 * 60);
  return token;
}

// ---------------- 小工具 ----------------

function getLastModified_() {
  return DriveApp.getFileById(SpreadsheetApp.getActive().getId()).getLastUpdated().getTime();
}

function removeTriggersFor_(handler) {
  ScriptApp.getProjectTriggers().forEach(function (t) {
    if (t.getHandlerFunction() === handler) ScriptApp.deleteTrigger(t);
  });
}

/** 把觸發紀錄存在指令碼屬性（不寫進試算表，避免再次觸發 onChange）。保留最近 30 筆。 */
function recordFire_(kind, changeType) {
  const props = PropertiesService.getScriptProperties();
  const lines = (props.getProperty('FIRE_LOG') || '').split('\n').filter(String);
  lines.unshift(new Date().toISOString() + '  ' + kind + '  ' + changeType);
  props.setProperty('FIRE_LOG', lines.slice(0, 30).join('\n'));
}
