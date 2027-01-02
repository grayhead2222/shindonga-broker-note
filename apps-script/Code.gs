/**
 * 신동아 중개노트 — 서빙고 신동아아파트 매물·계약 관리 웹앱
 * 구글 스프레드시트(데이터) + Apps Script 웹앱(화면)
 *
 * 설치: 스프레드시트 > 확장 프로그램 > Apps Script 에 이 파일(Code.gs)과 Index.html 을 붙여넣고
 *      배포 > 새 배포 > 웹 앱 (실행: 나 / 액세스 권한: 나만) 으로 배포하세요.
 */

const SHEETS = {
  DONG: '동구성',
  UNIT: '세대정보',
  CONTRACT: '계약',
  LISTING: '매물',
  CLIENT: '고객',
  LOG: '상담기록'
};

const HEADERS = {
  '동구성':   ['동', '최저층', '최고층', '라인', '제외호수', '비고', '라인평형'],
  '세대정보': ['동', '호', '평형', '소유자', '소유자연락처', '거주형태', '관리', '관리부동산', '관리부동산연락처', '메모',
    '공동명의', '공동소유자2', '공동소유자2연락처', '공동소유자3', '공동소유자3연락처'],
  '계약':     ['ID', '동', '호', '거래유형', '임대인', '임대인연락처', '임차인', '임차인연락처',
               '보증금', '월세', '계약일', '잔금일', '만료일', '갱신권사용', '재계약상태', '확인일', '메모'],
  '매물':     ['ID', '접수일', '동', '호', '거래유형', '가격', '월세', '의뢰인', '의뢰인연락처',
               '입주가능일', '상태', '광고', '메모', '평형', '네이버매물번호', '노출종료일'],
  '고객':     ['ID', '등록일', '이름', '연락처', '구분', '희망평형', '예산', '월세한도',
               '입주희망일', '상태', '메모'],
  '상담기록': ['ID', '일시', '동', '호', '대상', '내용'],
  '연락처':   ['ID', '동', '호', '이름', '역할', '관계', '연락처', '메모', '출처', '등록일']
};

const ID_PREFIX = { '계약': 'C', '매물': 'L', '고객': 'K', '상담기록': 'G', '연락처': 'P' };

// ───────────────────────── 웹앱 진입점 ─────────────────────────
/**
 * 배포 1개(웹 앱 · 실행: 나 · 액세스: 모든 사용자)로 씁니다.
 * 화면·조회·저장 모두 비밀키가 맞아야 열립니다. (시트 주인이 구글 로그인 상태로 열면 키 없이도 열림)
 *   화면:     …/exec?key=비밀키
 *   팝업 데이터: …/exec?api=phonebook&key=비밀키
 */
function doGet(e) {
  const p = (e && e.parameter) || {};
  if (p.api === 'phonebook') return phonebookResponse_(p.key);
  if (p.api === 'ui') {   // 안드로이드 앱이 직접 그릴 화면 코드 (구글 안내 막대 없이 표시)
    const body = keyOk_(p.key) ? { ok: true, html: HtmlService.createHtmlOutputFromFile('Index').getContent() } : { ok: false, error: 'key' };
    return ContentService.createTextOutput(JSON.stringify(body)).setMimeType(ContentService.MimeType.JSON);
  }
  if (!isOwner_() && !keyOk_(p.key)) {
    return HtmlService.createHtmlOutput('<p style="font-family:sans-serif;padding:24px">접근 권한이 없습니다.</p>');
  }
  return HtmlService.createHtmlOutputFromFile('Index')
    .setTitle('신동아부동산')
    .addMetaTag('viewport', 'width=device-width, initial-scale=1, maximum-scale=1, viewport-fit=cover')
    .addMetaTag('apple-mobile-web-app-capable', 'yes')
    .setXFrameOptionsMode(HtmlService.XFrameOptionsMode.ALLOWALL);
}

function isOwner_() {
  const me = Session.getActiveUser().getEmail();
  return !!me && me === Session.getEffectiveUser().getEmail();
}
function keyOk_(k) {
  const stored = PropertiesService.getScriptProperties().getProperty('POPUP_KEY');
  return !!stored && !!k && String(k) === stored;
}
function assertAccess_(k) {
  if (!isOwner_() && !keyOk_(k)) throw new Error('접근 권한이 없습니다. 비밀키를 확인해 주세요.');
}

// 스프레드시트 메뉴
function onOpen() {
  SpreadsheetApp.getUi().createMenu('중개노트')
    .addItem('시트 구성 점검/생성', 'setup')
    .addItem('연락처 → 세대정보 빈칸 채우기', 'applyContactsToUnits')
    .addItem('단지 구성(라인·평형) 실제 값으로 적용', 'applyRealLayout')
    .addItem('중복 전화번호 정리 (연락처·고객)', 'dedupePhones')
    .addItem('비밀키 새로 만들기', 'createPopupKey')
    .addItem('Gemini API 키 설정 (통화 녹음 요약)', 'setGeminiKey')
    .addItem('시간대 보정 (미국→서울, 1회만)', 'fixTimezoneOnce')
    .addToUi();
}

/** 필요한 시트와 머리글이 없으면 만들어 줍니다. (기존 데이터는 건드리지 않음) */
function setup() {
  const ss = SpreadsheetApp.getActive();
  Object.keys(HEADERS).forEach(name => {
    let sh = ss.getSheetByName(name);
    if (!sh) sh = ss.insertSheet(name);
    const h = HEADERS[name];
    const cur = sh.getLastColumn() ? sh.getRange(1, 1, 1, sh.getLastColumn()).getValues()[0] : [];
    if (cur.filter(String).length === 0) {
      sh.getRange(1, 1, 1, h.length).setValues([h]).setFontWeight('bold').setBackground('#e8eef7');
      sh.setFrozenRows(1);
    } else {
      // 빠진 머리글만 오른쪽에 추가
      h.forEach(col => {
        if (cur.indexOf(col) < 0) {
          sh.getRange(1, sh.getLastColumn() + 1).setValue(col).setFontWeight('bold').setBackground('#e8eef7');
        }
      });
    }
  });
  // ID 비어있는 행에 ID 채우기 (엑셀에서 가져온 자료용)
  Object.keys(ID_PREFIX).forEach(name => fillMissingIds_(ss.getSheetByName(name), ID_PREFIX[name]));
  const fixed = fixPhoneColumns_();
  try { SpreadsheetApp.getUi().alert('시트 구성 점검이 끝났습니다.' + (fixed ? '\n앞자리 0이 빠진 전화번호 ' + fixed + '건을 고쳤습니다.' : '')); } catch (e) {}
}

function fillMissingIds_(sh, prefix) {
  if (!sh || sh.getLastRow() < 2) return;
  const head = sh.getRange(1, 1, 1, sh.getLastColumn()).getValues()[0];
  const c = head.indexOf('ID');
  if (c < 0) return;
  const rng = sh.getRange(2, c + 1, sh.getLastRow() - 1, 1);
  const vals = rng.getValues();
  let n = 0;
  vals.forEach(r => { if (!r[0]) { r[0] = newId_(prefix) + '-' + (++n); } });
  rng.setValues(vals);
}

// ───────────────────────── 데이터 읽기 ─────────────────────────
function getAll(key) {
  assertAccess_(key);
  const out = {};
  Object.keys(HEADERS).forEach(name => { out[name] = readSheet_(name); });
  out.today = Utilities.formatDate(new Date(), 'Asia/Seoul', 'yyyy-MM-dd');
  return out;
}

function readSheet_(name) {
  const sh = SpreadsheetApp.getActive().getSheetByName(name);
  if (!sh || sh.getLastRow() < 2) return [];
  const values = sh.getRange(1, 1, sh.getLastRow(), sh.getLastColumn()).getValues();
  const head = values.shift().map(String);
  const tz = 'Asia/Seoul';
  return values
    .filter(r => r.some(v => v !== '' && v !== null))
    .map(r => {
      const o = {};
      head.forEach((h, i) => {
        if (!h) return;
        let v = r[i];
        if (v instanceof Date) {
          v = (h === '일시')
            ? Utilities.formatDate(v, tz, 'yyyy-MM-dd HH:mm')
            : Utilities.formatDate(v, tz, 'yyyy-MM-dd');
        }
        o[h] = (v === null || v === undefined) ? '' : v;
      });
      return o;
    });
}

// ───────────────────────── 저장 / 삭제 ─────────────────────────
/**
 * 레코드 저장. ID가 있는 시트는 ID로, 세대정보는 동+호로 찾아 수정하고 없으면 새로 추가합니다.
 */
function saveRecord(key, sheetName, rec) {
  assertAccess_(key);
  if (!HEADERS[sheetName]) throw new Error('알 수 없는 시트: ' + sheetName);
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    const sh = getOrCreate_(sheetName);
    ensureCols_(sh, sheetName);
    const head = sh.getRange(1, 1, 1, sh.getLastColumn()).getValues()[0].map(String);
    const hasId = head.indexOf('ID') >= 0;
    if (hasId && !rec.ID) rec.ID = newId_(ID_PREFIX[sheetName] || 'X');

    const row = findRow_(sh, head, sheetName, rec);
    assertNoDupPhone_(sh, head, sheetName, rec, row);
    const rowValues = head.map(h => toCell_(h, rec[h]));
    if (row > 0) {
      // 화면에서 넘어오지 않은 칸은 기존 값 유지
      const old = sh.getRange(row, 1, 1, head.length).getValues()[0];
      const merged = head.map((h, i) => (h in rec) ? rowValues[i] : old[i]);
      sh.getRange(row, 1, 1, head.length).setValues([merged]);
    } else {
      sh.appendRow(rowValues);
    }
    return rec;
  } finally {
    lock.releaseLock();
  }
}

/** 새로 생긴 머리글(예: 세대정보 '관리')이 시트에 없으면 오른쪽 끝에 추가 */
function ensureCols_(sh, sheetName) {
  const want = HEADERS[sheetName] || [];
  const lastCol = sh.getLastColumn();
  const cur = lastCol ? sh.getRange(1, 1, 1, lastCol).getValues()[0].map(String) : [];
  if (!cur.filter(String).length) return;
  want.forEach(col => {
    if (cur.indexOf(col) < 0) {
      sh.getRange(1, sh.getLastColumn() + 1).setValue(col).setFontWeight('bold').setBackground('#e8eef7');
      cur.push(col);
    }
  });
}

function deleteRecord(authKey, sheetName, key) {
  assertAccess_(authKey);
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    const sh = SpreadsheetApp.getActive().getSheetByName(sheetName);
    if (!sh) return false;
    const head = sh.getRange(1, 1, 1, sh.getLastColumn()).getValues()[0].map(String);
    const row = findRow_(sh, head, sheetName, key);
    if (row > 0) { sh.deleteRow(row); return true; }
    return false;
  } finally {
    lock.releaseLock();
  }
}

function findRow_(sh, head, sheetName, rec) {
  const last = sh.getLastRow();
  if (last < 2) return -1;
  const data = sh.getRange(2, 1, last - 1, head.length).getValues();
  const idCol = head.indexOf('ID');
  if (idCol >= 0) {
    if (!rec.ID) return -1;
    for (let i = 0; i < data.length; i++) if (String(data[i][idCol]) === String(rec.ID)) return i + 2;
    return -1;
  }
  // 세대정보: 동+호가 키
  const dc = head.indexOf('동'), hc = head.indexOf('호');
  if (dc >= 0 && hc >= 0) {
    for (let i = 0; i < data.length; i++) {
      if (String(data[i][dc]) === String(rec['동']) && String(data[i][hc]) === String(rec['호'])) return i + 2;
    }
  }
  return -1;
}

function toCell_(h, v) {
  if (v === undefined || v === null) return '';
  if (String(h).indexOf('연락처') >= 0 && String(v).trim() !== '') return "'" + String(v).trim();   // 전화번호는 글자로 저장(앞의 0 유지)
  if (typeof v === 'string') {
    if (/^\d{4}-\d{2}-\d{2}$/.test(v)) {
      const p = v.split('-').map(Number);
      return new Date(p[0], p[1] - 1, p[2]);
    }
    if (/^\d{4}-\d{2}-\d{2}[ T]\d{2}:\d{2}$/.test(v)) {
      const [d, t] = v.split(/[ T]/);
      const p = d.split('-').map(Number), q = t.split(':').map(Number);
      return new Date(p[0], p[1] - 1, p[2], q[0], q[1]);
    }
    if (['보증금', '월세', '가격', '예산', '월세한도', '최저층', '최고층'].indexOf(h) >= 0 && v.trim() !== '') {
      const n = Number(v.replace(/,/g, ''));
      if (!isNaN(n)) return n;
    }
  }
  return v;
}

function getOrCreate_(name) {
  const ss = SpreadsheetApp.getActive();
  let sh = ss.getSheetByName(name);
  if (!sh) {
    sh = ss.insertSheet(name);
    sh.getRange(1, 1, 1, HEADERS[name].length).setValues([HEADERS[name]]).setFontWeight('bold');
    sh.setFrozenRows(1);
  }
  return sh;
}

/**
 * 메뉴: 시트 시간대가 미국 태평양(UTC-8)이던 동안 앱이 저장한 날짜·시간을 서울 기준으로 바로잡음 (1회만)
 * - 상담기록 '일시': 시간대를 바꾸기 전(CUTOFF)에 앱이 만든 줄만 +17시간(여름시간이면 +16시간)
 * - 날짜 칸(계약일·만료일 등): 앱이 저장해서 '전날 오전 7·8시'로 들어간 값만 다음날 0시로
 * - 시트에 직접 입력한 날짜(0시)는 건드리지 않음
 */
const TZ_FIX_CUTOFF = new Date('2026-12-26T13:44:00+09:00');   // 시트 시간대를 서울로 바꾼 시각
function fixTimezoneOnce() {
  const ui = SpreadsheetApp.getUi();
  const props = PropertiesService.getScriptProperties();
  if (props.getProperty('TZ_FIXED')) { ui.alert('이미 보정했습니다 (' + props.getProperty('TZ_FIXED') + '). 다시 실행하지 않습니다.'); return; }
  const ss = SpreadsheetApp.getActive();
  if (ss.getSpreadsheetTimeZone() !== 'Asia/Seoul') { ui.alert('먼저 파일 → 설정에서 시간대를 (GMT+09:00) 서울로 바꿔 주세요.'); return; }
  if (ui.alert('시간대 보정', '미국 시간으로 저장된 날짜·시간을 서울 시간으로 바로잡습니다. 한 번만 실행됩니다.\n(만약을 위해 파일 → 사본 만들기로 사본을 먼저 만들어 두시길 권합니다)\n\n진행할까요?', ui.ButtonSet.YES_NO) !== ui.Button.YES) return;
  const r = fixTimezone_();
  props.setProperty('TZ_FIXED', Utilities.formatDate(new Date(), 'Asia/Seoul', 'yyyy-MM-dd HH:mm'));
  ui.alert('보정 완료\n상담기록 시간 ' + r.dt + '건, 날짜 칸 ' + r.d + '건을 고쳤습니다.');
}
function idTime_(id) {
  id = String(id || '');
  const m = id.match(/^[A-Z](\d{12})\d{2}$/);   // 시트가 만든 번호: 접두+yyMMddHHmmss(서울)+2자리
  if (m) { const t = m[1]; return new Date('20' + t.slice(0, 2) + '-' + t.slice(2, 4) + '-' + t.slice(4, 6) + 'T' + t.slice(6, 8) + ':' + t.slice(8, 10) + ':' + t.slice(10, 12) + '+09:00'); }
  const b = id.match(/^[A-Z]([0-9a-z]{8})/);    // 앱이 만든 번호: 접두+밀리초(36진법)
  if (b) { const ms = parseInt(b[1], 36); if (ms > 1.7e12 && ms < 2.2e12) return new Date(ms); }
  return null;
}
function laShiftMs_(d) {   // 서울과 LA의 시차 (보통 17시간, 여름시간이면 16시간)
  const z = Utilities.formatDate(d, 'America/Los_Angeles', 'Z');   // -0800 / -0700
  return (9 - Number(z.slice(0, 3))) * 3600000;
}
function fixTimezone_() {
  const ss = SpreadsheetApp.getActive();
  let dt = 0, dOnly = 0;
  ss.getSheets().forEach(sh => {
    if (sh.getLastRow() < 2 || sh.getLastColumn() < 1) return;
    const rng = sh.getRange(1, 1, sh.getLastRow(), sh.getLastColumn());
    const vals = rng.getValues();
    const head = vals[0].map(String);
    const idCol = head.indexOf('ID');
    for (let r = 1; r < vals.length; r++) {
      for (let c = 0; c < head.length; c++) {
        const v = vals[r][c];
        if (!(v instanceof Date) || isNaN(v)) continue;
        let nv = null;
        if (head[c] === '일시') {
          const t = idCol >= 0 ? idTime_(vals[r][idCol]) : null;
          if (t && t < TZ_FIX_CUTOFF) nv = new Date(v.getTime() + laShiftMs_(v));
        } else {
          const hh = Number(Utilities.formatDate(v, 'Asia/Seoul', 'H')), mm = Number(Utilities.formatDate(v, 'Asia/Seoul', 'm'));
          if ((hh === 7 || hh === 8) && mm === 0) {
            const y = Utilities.formatDate(new Date(v.getTime() + 24 * 3600000), 'Asia/Seoul', 'yyyy-MM-dd');
            nv = new Date(y + 'T00:00:00+09:00');
          }
        }
        if (nv) { sh.getRange(r + 1, c + 1).setValue(nv); if (head[c] === '일시') dt++; else dOnly++; }
      }
    }
  });
  return { dt: dt, d: dOnly };
}

function newId_(prefix) {
  return prefix + Utilities.formatDate(new Date(), 'Asia/Seoul', 'yyMMddHHmmss') +
    Math.floor(Math.random() * 90 + 10);
}

// ───────────────────────── (선택) 만료 알림 메일 ─────────────────────────
/**
 * 매일 아침 실행되도록 트리거를 걸면, 갱신 협의가 필요한 계약을 메일로 보내 줍니다.
 * Apps Script > 트리거 > 함수: dailyDigest / 시간 기반 / 일 단위 / 오전 8~9시
 */
function dailyDigest() {
  const tz = 'Asia/Seoul';
  const today = new Date(Utilities.formatDate(new Date(), tz, 'yyyy-MM-dd') + 'T00:00:00');
  const contracts = readSheet_('계약').filter(c => c['거래유형'] !== '매매' && c['만료일']);
  const lines = [];
  contracts.forEach(c => {
    const end = new Date(c['만료일'] + 'T00:00:00');
    const d = Math.round((end - today) / 86400000);
    const done = ['갱신완료', '종료'].indexOf(c['재계약상태']) >= 0;
    if (!done && d >= 0 && d <= 185) {
      lines.push({ d, t: `D-${d}  ${c['동']}동 ${c['호']}호  ${c['거래유형']}  임차인 ${c['임차인'] || '-'} / 임대인 ${c['임대인'] || '-'}  [${c['재계약상태'] || '미확인'}]` });
    }
  });
  if (!lines.length) return;
  lines.sort((a, b) => a.d - b.d);
  const body = '갱신요구권 행사기간(만료 6개월~2개월 전)에 들어온 계약입니다.\n\n' +
    lines.map(l => l.t).join('\n');
  MailApp.sendEmail(Session.getEffectiveUser().getEmail(), `[중개노트] 만료 도래 계약 ${lines.length}건`, body);
}

// ───────────────────────── 안드로이드 전화 팝업용 데이터 ─────────────────────────
/**
 * 비밀키를 새로 만듭니다. (메뉴: 중개노트 > 비밀키 새로 만들기)
 * 다시 실행하면 이전 키는 즉시 쓸 수 없게 됩니다. 새 키를 안드로이드 앱 설정에 넣어 주세요.
 */
function createPopupKey() {
  const chars = 'ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789';
  let key = '';
  for (let i = 0; i < 32; i++) key += chars.charAt(Math.floor(Math.random() * chars.length));
  PropertiesService.getScriptProperties().setProperty('POPUP_KEY', key);
  Logger.log('비밀키: ' + key);
  try {
    SpreadsheetApp.getUi().alert('비밀키 (안드로이드 앱 설정에 입력하세요)\n\n' + key);
  } catch (e) {}
  return key;
}

function phonebookResponse_(key) {
  let body;
  if (!keyOk_(key)) body = { ok: false, error: 'key' };
  else body = buildPhonebook_();
  return ContentService.createTextOutput(JSON.stringify(body)).setMimeType(ContentService.MimeType.JSON);
}

function normPhone_(v) {
  let d = String(v || '').replace(/[^0-9]/g, '');
  if (!d) return '';
  if (d.indexOf('82') === 0 && d.length >= 11) d = '0' + d.slice(2);
  else if (d.charAt(0) !== '0') d = '0' + d;   // 시트가 숫자로 바꾸며 앞의 0을 지운 번호 복원 (1022991574 → 01022991574)
  return d;
}

/** 연락처 칸의 숫자로 바뀐 번호를 0이 붙은 글자로 되돌림 (setup에서 자동 실행) */
function fixPhoneColumns_() {
  const ss = SpreadsheetApp.getActive();
  let fixed = 0;
  Object.keys(HEADERS).forEach(name => {
    const sh = ss.getSheetByName(name);
    if (!sh || sh.getLastRow() < 2) return;
    const head = sh.getRange(1, 1, 1, sh.getLastColumn()).getValues()[0].map(String);
    head.forEach((h, i) => {
      if (h.indexOf('연락처') < 0) return;
      const rng = sh.getRange(2, i + 1, sh.getLastRow() - 1, 1);
      const vals = rng.getValues();
      let changed = false;
      vals.forEach(r => {
        const v = r[0];
        if (v === '' || v === null) return;
        const s = String(v);
        if (typeof v === 'number' || /^[1-9]/.test(s.replace(/[^0-9]/g, ''))) {
          r[0] = "'" + normPhone_(s); changed = true; fixed++;
        }
      });
      if (changed) { rng.setNumberFormat('@'); rng.setValues(vals.map(r => [String(r[0]).replace(/^'/, '')])); }
    });
  });
  return fixed;
}

function money_(v) {
  const n = Number(v);
  if (!n) return '';
  if (n >= 10000) {
    const e = Math.floor(n / 10000), m = n % 10000;
    return e + '억' + (m ? ' ' + m.toLocaleString() : '');
  }
  return n.toLocaleString() + '만';
}

/** 전화번호 → 이 사람이 누구인지(역할·동호·계약 요약·최근 상담) */
function buildPhonebook_() {
  const tz = 'Asia/Seoul';
  const todayStr = Utilities.formatDate(new Date(), tz, 'yyyy-MM-dd');
  const today = new Date(todayStr + 'T00:00:00');
  const dayDiff = s => s ? Math.round((new Date(s + 'T00:00:00') - today) / 86400000) : null;
  const D = v => String(v).replace(/동$/, '');

  const units = readSheet_('세대정보');
  const pyOf = (d, h) => {
    const u = units.find(x => D(x['동']) === D(d) && String(x['호']) === String(h));
    return u && u['평형'] ? String(u['평형']).replace(/평/, '') + '평' : '';
  };
  const logs = readSheet_('상담기록').sort((a, b) => String(b['일시']).localeCompare(String(a['일시'])));
  const logsFor = (d, h, name) => logs
    .filter(g => (d && D(g['동']) === D(d) && String(g['호']) === String(h)) ||
                 (name && String(g['대상'] || '').indexOf(name) >= 0))
    .slice(0, 3)
    .map(g => String(g['일시']).slice(2, 10).replace(/-/g, '.') + ' ' + String(g['내용'] || '').slice(0, 60));

  const people = {};
  const add = (phone, rec) => {
    const k = normPhone_(phone);
    if (k.length < 9) return;
    (people[k] = people[k] || []).push(rec);
  };

  readSheet_('계약').forEach(c => {
    const sale = c['거래유형'] === '매매';
    const dd = dayDiff(c['만료일']);
    if (!sale && dd !== null && dd < -365) return; // 1년 넘게 지난 임대차는 제외
    const d = D(c['동']), h = String(c['호']);
    let line = c['거래유형'] + ' ' + money_(c['보증금']) + (Number(c['월세']) ? ' / 월 ' + c['월세'] + '만' : '');
    if (!sale && c['만료일']) {
      line += ' · 만료 ' + c['만료일'] + (dd >= 0 ? ' (D-' + dd + ')' : ' (만료됨)');
      line += ' · 재계약 ' + (c['재계약상태'] || '미확인');
    } else if (sale && c['잔금일']) {
      line += ' · 잔금 ' + c['잔금일'];
    }
    const base = { unit: d + '-' + h, py: pyOf(d, h), line: line, date: String(c['잔금일'] || c['계약일'] || '') };
    add(c['임대인연락처'], Object.assign({ name: c['임대인'] || '', role: sale ? '매도인' : '임대인', logs: logsFor(d, h, c['임대인']) }, base));
    add(c['임차인연락처'], Object.assign({ name: c['임차인'] || '', role: sale ? '매수인' : '임차인', logs: logsFor(d, h, c['임차인']) }, base));
  });

  units.forEach(u => {
    const d = D(u['동']), h = String(u['호']);
    add(u['소유자연락처'], {
      name: u['소유자'] || '', role: '소유자', unit: d + '-' + h, py: pyOf(d, h),
      line: [u['공동소유자2'] ? '공동명의' : '', u['거주형태'], u['메모']].filter(v => v).join(' · '), date: '', logs: logsFor(d, h, u['소유자'])
    });
    // 공동소유자: 대표 소유자 이름과 함께 표시
    [2, 3].forEach(n => {
      if (!u['공동소유자' + n] && !u['공동소유자' + n + '연락처']) return;
      add(u['공동소유자' + n + '연락처'], {
        name: u['공동소유자' + n] || '', role: '공동소유자', unit: d + '-' + h, py: pyOf(d, h),
        line: ['공동명의' + (u['소유자'] ? ' (대표 ' + u['소유자'] + ')' : ''), u['거주형태'], u['메모']].filter(v => v).join(' · '),
        date: '', logs: logsFor(d, h, u['공동소유자' + n])
      });
    });
  });

  readSheet_('매물').forEach(l => {
    const d = D(l['동']), h = String(l['호']);
    add(l['의뢰인연락처'], {
      name: l['의뢰인'] || '', role: '매물 의뢰인', unit: d + '-' + h, py: pyOf(d, h),
      line: l['거래유형'] + ' ' + money_(l['가격']) + (Number(l['월세']) ? ' / 월 ' + l['월세'] + '만' : '') + ' · ' + (l['상태'] || ''),
      date: String(l['접수일'] || ''), logs: logsFor(d, h, l['의뢰인'])
    });
  });

  readSheet_('고객').forEach(k => {
    add(k['연락처'], {
      name: k['이름'] || '', role: '고객(' + (k['구분'] || '') + ')', unit: '', py: k['희망평형'] ? k['희망평형'] + '평 희망' : '',
      line: '예산 ' + (money_(k['예산']) || '-') + (Number(k['월세한도']) ? ' / 월 ' + k['월세한도'] + '만' : '') + ' · ' + (k['상태'] || ''),
      date: String(k['등록일'] || ''), logs: logsFor('', '', k['이름'])
    });
  });

  // 세대 관련 연락처(폰 연락처에서 가져온 가족 등): 그 세대의 현재 계약 요약을 함께 표시
  const contracts = readSheet_('계약');
  const unitLine = (d, h) => {
    const list = contracts.filter(c => D(c['동']) === D(d) && String(c['호']) === String(h))
      .sort((a, b) => String(b['잔금일'] || b['계약일']).localeCompare(String(a['잔금일'] || a['계약일'])));
    const c = list[0];
    if (!c) return '';
    let line = c['거래유형'] + ' ' + money_(c['보증금']) + (Number(c['월세']) ? ' / 월 ' + c['월세'] + '만' : '');
    if (c['거래유형'] !== '매매' && c['만료일']) line += ' · 만료 ' + c['만료일'];
    return line + (c['임차인'] ? ' · 임차인 ' + c['임차인'] : '');
  };
  readSheet_('연락처').forEach(p => {
    const d = D(p['동']), h = String(p['호']);
    add(p['연락처'], {
      name: p['이름'] || '', role: [p['역할'], p['관계']].filter(v => v).join(' ') || '관련 연락처',
      unit: d ? d + '-' + h : '', py: d ? pyOf(d, h) : '',
      line: [unitLine(d, h), p['메모']].filter(v => v).join(' · '), date: '', logs: d ? logsFor(d, h, '') : []
    });
  });

  Object.keys(people).forEach(k => {
    people[k].sort((a, b) => String(b.date).localeCompare(String(a.date)));
    // 같은 세대의 '소유자' 항목은 임대인·매도인 항목이 있으면 생략
    people[k] = people[k].filter(r => !((r.role === '소유자' || r.role === '공동소유자') && people[k].some(o => o !== r && o.unit === r.unit && o.role !== '소유자' && o.role !== '공동소유자')));
    people[k] = people[k].slice(0, 4);
  });
  return { ok: true, updated: Utilities.formatDate(new Date(), tz, 'yyyy-MM-dd HH:mm'), count: Object.keys(people).length, people: people };
}

// ───────────────────────── 안드로이드 앱 → 시트 기록 (POST) ─────────────────────────
/**
 * 안드로이드 앱이 보내는 요청 (본문 JSON, 모두 비밀키 필요)
 *   { key, action:'log', row:{일시, 동, 호, 대상, 내용} }      → 상담기록에 한 줄 추가
 *   { key, action:'summarize', audio:base64, mime, context }  → 통화 녹음을 Gemini로 요약해 돌려줌
 *   { key, action:'importContacts', rows:[{동,호,이름,역할,관계,연락처,메모}] } → 연락처 탭에 추가(같은 번호·세대는 건너뜀)
 */
function doPost(e) {
  let out;
  try {
    const req = JSON.parse((e && e.postData && e.postData.contents) || '{}');
    if (!keyOk_(req.key)) out = { ok: false, error: 'key' };
    else if (req.action === 'log') out = { ok: true, saved: saveRecord(req.key, '상담기록', req.row || {}) };
    else if (req.action === 'rpc') out = { ok: true, result: rpc_(req.key, req.fn, req.args || []) };
    else if (req.action === 'importContacts') out = Object.assign({ ok: true }, importContacts_(req.rows || []));
    else if (req.action === 'summarize') out = { ok: true, summary: summarizeAudio_(req.audio, req.mime, req.context) };
    else out = { ok: false, error: 'action' };
  } catch (err) {
    out = { ok: false, error: String(err && err.message || err) };
  }
  return ContentService.createTextOutput(JSON.stringify(out)).setMimeType(ContentService.MimeType.JSON);
}

/** 메뉴: Gemini API 키 입력 (Google AI Studio에서 발급) */
function setGeminiKey() {
  const ui = SpreadsheetApp.getUi();
  const r = ui.prompt('Gemini API 키', 'Google AI Studio(aistudio.google.com)에서 발급한 키를 붙여넣으세요.', ui.ButtonSet.OK_CANCEL);
  if (r.getSelectedButton() !== ui.Button.OK) return;
  const k = r.getResponseText().trim();
  if (!k) return;
  PropertiesService.getScriptProperties().setProperty('GEMINI_KEY', k);
  ui.alert('저장했습니다. 이 키는 스크립트 속성에만 보관되고 앱에는 전달되지 않습니다.');
}

function summarizeAudio_(b64, mime, context) {
  const props = PropertiesService.getScriptProperties();
  const apiKey = props.getProperty('GEMINI_KEY');
  if (!apiKey) throw new Error('시트 메뉴에서 Gemini API 키를 먼저 설정해 주세요');
  if (!b64) throw new Error('녹음 파일이 비어 있습니다');
  const preferred = props.getProperty('GEMINI_MODEL');
  // 비용 우선: 가장 저렴한 Flash-Lite부터 시도하고, 붐비거나 없을 때만 Flash로 넘어감
  // (스크립트 속성 GEMINI_MODEL로 직접 지정 가능)
  const models = [preferred, 'gemini-3.1-flash-lite', 'gemini-flash-lite-latest', 'gemini-3.5-flash', 'gemini-flash-latest']
    .filter((m, i, a) => m && a.indexOf(m) === i);
  const prompt =
    '다음은 서빙고 신동아아파트 전문 공인중개사무소(신동아부동산)와 고객의 통화 녹음입니다.\n' +
    '상대방 정보: ' + (context || '알 수 없음') + '\n\n' +
    '한국어로 아래 형식에 맞춰 짧게 정리해 주세요. 인사말·잡담은 빼고, 없는 항목은 생략하세요.\n' +
    '요약: (핵심 2~3문장)\n' +
    '확인 사항: (금액, 날짜, 계약 조건, 동·호수 등 구체적으로 나온 내용)\n' +
    '할 일: (중개사가 후속으로 할 일)\n' +
    '녹음이 비어 있거나 알아들을 수 없으면 "내용 확인 불가"라고만 쓰세요.';
  const body = {
    contents: [{ parts: [{ inline_data: { mime_type: mime || 'audio/mp4', data: b64 } }, { text: prompt }] }],
    generationConfig: { temperature: 0.2 }
  };
  let json = null, lastErr = '', used = '', fails = 0;
  const t0 = Date.now();
  // 혼잡(429/500/503/504)이면 잠깐 쉬고 한 번 더, 그래도 안 되면 다음 모델로. 모델 없음(404)도 다음 모델로.
  outer:
  for (let i = 0; i < models.length; i++) {
    for (let attempt = 0; attempt < 2; attempt++) {
      if (Date.now() - t0 > 150000) break outer;   // 앱 대기시간(약 3분) 안에 끝내기
      const res = UrlFetchApp.fetch('https://generativelanguage.googleapis.com/v1beta/models/' + encodeURIComponent(models[i]) + ':generateContent', {
        method: 'post', contentType: 'application/json', payload: JSON.stringify(body),
        headers: { 'x-goog-api-key': apiKey }, muteHttpExceptions: true
      });
      const code = res.getResponseCode();
      let j = {};
      try { j = JSON.parse(res.getContentText() || '{}'); } catch (e) {}
      if (code === 200) { json = j; used = models[i]; break outer; }
      fails++;
      lastErr = 'Gemini 오류 (' + code + '): ' + ((j.error && j.error.message) || '').slice(0, 200);
      const busy = code === 429 || code === 500 || code === 503 || code === 504;
      if (busy && attempt === 0) { Utilities.sleep(2500); continue; }
      if (busy || code === 404) continue outer;
      break outer;   // 키 오류 등은 바로 알림
    }
  }
  if (!json) throw new Error(/\((429|500|503|504)\)/.test(lastErr) ? 'Gemini가 지금 혼잡합니다. 잠시 후 [다시 요약]을 눌러 주세요.' : lastErr);
  const parts = (((json.candidates || [])[0] || {}).content || {}).parts || [];
  const text = parts.map(p => p.text || '').join('').trim();
  logSummary_(used, json.usageMetadata || {}, text, context, fails);
  return text || '내용 확인 불가';
}

/** 요약마다 어떤 모델이 썼는지·토큰 수를 '요약로그' 탭에 남김 (품질·비용 비교용) */
function logSummary_(model, usage, text, context, fails) {
  try {
    const head = ['일시', '모델', '입력토큰', '출력토큰', '글자수', '실패후재시도', '대상', '요약 앞부분'];
    let sh = SpreadsheetApp.getActive().getSheetByName('요약로그');
    if (!sh) { sh = SpreadsheetApp.getActive().insertSheet('요약로그'); sh.appendRow(head); sh.setFrozenRows(1); }
    sh.appendRow([
      Utilities.formatDate(new Date(), 'Asia/Seoul', 'yyyy-MM-dd HH:mm'), model,
      usage.promptTokenCount || '', usage.candidatesTokenCount || '', (text || '').length, fails || 0,
      context || '', String(text || '').replace(/\s+/g, ' ').slice(0, 120)
    ]);
  } catch (e) {}
}

/** 폰 연락처에서 가져온 세대 관련 연락처를 '연락처' 탭에 추가 (같은 번호+동+호는 건너뜀) */
function importContacts_(rows) {
  const lock = LockService.getScriptLock();
  lock.waitLock(30000);
  try {
    const sh = getOrCreate_('연락처');
    const head = sh.getRange(1, 1, 1, sh.getLastColumn()).getValues()[0].map(String);
    const D = v => String(v).replace(/동$/, '');
    const seen = {};
    readSheet_('연락처').forEach(r => { seen[normPhone_(r['연락처'])] = 1; });   // 같은 번호는 한 번만
    const today = Utilities.formatDate(new Date(), 'Asia/Seoul', 'yyyy-MM-dd');
    const out = [];
    let skipped = 0;
    rows.forEach((r, i) => {
      const phone = normPhone_(r['연락처']);
      const k = phone;
      if (phone.length < 9 || seen[k]) { skipped++; return; }
      seen[k] = 1;
      const rec = Object.assign({}, r, { ID: newId_('P') + i, 연락처: phone, 출처: r['출처'] || '폰 연락처', 등록일: today });
      out.push(head.map(h => toCell_(h, rec[h])));
    });
    if (out.length) sh.getRange(sh.getLastRow() + 1, 1, out.length, head.length).setValues(out);
    const filled = fillOwnersFromContacts_(rows);
    return { added: out.length, skipped: skipped, ownersFilled: filled };
  } finally {
    lock.releaseLock();
  }
}

/**
 * 연락처 중 역할이 소유자·임대인이고 관계가 비어 있는(본인으로 보이는) 것만,
 * 세대정보의 소유자·소유자연락처가 비어 있을 때 채웁니다. 이미 적힌 내용은 바꾸지 않습니다.
 * @return 채운 세대 수
 */
function fillOwnersFromContacts_(contacts) {
  const D = v => String(v).replace(/동$/, '');
  const cand = {};
  (contacts || []).forEach(p => {
    const role = String(p['역할'] || ''), rel = String(p['관계'] || '').trim();
    if ((role !== '소유자' && role !== '임대인') || rel) return;
    const k = D(p['동']) + '-' + String(p['호']);
    if (!p['동'] || !p['호'] || cand[k]) return;
    cand[k] = { name: String(p['이름'] || '').trim(), phone: normPhone_(p['연락처']) };
  });
  const keys = Object.keys(cand);
  if (!keys.length) return 0;

  const sh = getOrCreate_('세대정보');
  const last = sh.getLastRow();
  const head = sh.getRange(1, 1, 1, sh.getLastColumn()).getValues()[0].map(String);
  const cD = head.indexOf('동'), cH = head.indexOf('호'), cO = head.indexOf('소유자'), cP = head.indexOf('소유자연락처');
  if (cD < 0 || cH < 0 || cO < 0 || cP < 0) return 0;
  const data = last >= 2 ? sh.getRange(2, 1, last - 1, head.length).getValues() : [];
  const rowOf = {};
  data.forEach((r, i) => { rowOf[D(r[cD]) + '-' + String(r[cH])] = i; });

  let filled = 0;
  const appendRows = [];
  keys.forEach(k => {
    const c = cand[k];
    const i = rowOf[k];
    if (i === undefined) {
      const [d, h] = k.split('-');
      const rec = head.map(() => '');
      rec[cD] = Number(d) || d; rec[cH] = Number(h) || h; rec[cO] = c.name; rec[cP] = c.phone;
      appendRows.push(rec);
      filled++;
      return;
    }
    let changed = false;
    if (!String(data[i][cO]).trim() && c.name) { data[i][cO] = c.name; changed = true; }
    if (!String(data[i][cP]).trim() && c.phone) { data[i][cP] = c.phone; changed = true; }
    if (changed) {
      sh.getRange(i + 2, cO + 1).setValue(data[i][cO]);
      sh.getRange(i + 2, cP + 1).setValue(data[i][cP]);
      filled++;
    }
  });
  if (appendRows.length) sh.getRange(sh.getLastRow() + 1, 1, appendRows.length, head.length).setValues(appendRows);
  return filled;
}

/** 메뉴: 이미 들어와 있는 연락처 탭 전체를 기준으로 세대정보 빈칸 채우기 */
function applyContactsToUnits() {
  const n = fillOwnersFromContacts_(readSheet_('연락처'));
  try { SpreadsheetApp.getUi().alert('세대정보 ' + n + '세대의 빈칸(소유자·소유자연락처)을 채웠습니다.'); } catch (e) {}
  return n;
}

/**
 * 매물 엑셀(네이버 매물현황 등) 일괄 등록. 화면에서 읽은 행을 받아 네이버매물번호로 비교합니다.
 *  - 같은 번호·같은 가격 → 건너뜀 / 가격만 다름 → 가격을 새 값으로 바꾸고 메모에 이전 가격 남김 / 없는 번호 → 새로 등록
 *  commit=false 이면 결과만 미리 계산해서 돌려줌 (시트는 바꾸지 않음)
 */
function importListings(key, rows, commit) {
  assertAccess_(key);
  const lock = LockService.getScriptLock();
  lock.waitLock(30000);
  try {
    const sh = getOrCreate_('매물');
    ensureCols_(sh, '매물');
    const head = sh.getRange(1, 1, 1, sh.getLastColumn()).getValues()[0].map(String);
    const col = h => head.indexOf(h);
    const last = sh.getLastRow();
    const data = last > 1 ? sh.getRange(2, 1, last - 1, head.length).getValues() : [];
    const byNo = {};
    data.forEach((r, i) => { const no = String(r[col('네이버매물번호')] || '').trim(); if (no) byNo[no] = { row: i + 2, r: r }; });
    const today = Utilities.formatDate(new Date(), 'Asia/Seoul', 'yyyy-MM-dd');
    const md = Utilities.formatDate(new Date(), 'Asia/Seoul', 'M/d');
    const num = v => Number(String(v == null ? '' : v).replace(/[^0-9.]/g, '')) || 0;
    const won = v => { v = num(v); if (!v) return '-'; const e = Math.floor(v / 10000), m = v % 10000; return (e ? e + '억' : '') + (m ? (e ? ' ' : '') + m.toLocaleString() + '만' : ''); };
    const res = { added: [], updated: [], same: 0, invalid: [] };
    const seen = {};
    const newRows = [];
    rows.forEach((x, i) => {
      const no = String(x['네이버매물번호'] || '').trim();
      if (!no || !x['거래유형'] || !num(x['가격'])) { res.invalid.push(no || ('행 ' + (i + 2))); return; }
      if (seen[no]) { res.same++; return; }
      seen[no] = 1;
      const old = byNo[no];
      if (!old) {
        res.added.push({ no: no, type: x['거래유형'], py: x['평형'] || '', price: won(x['가격']) });
        const rec = Object.assign({}, x, { ID: newId_('L') + String(i).padStart(3, '0'), 상태: x['상태'] || '광고중', 광고: '등록' });
        newRows.push(head.map(h => toCell_(h, rec[h])));
        return;
      }
      const p0 = num(old.r[col('가격')]), m0 = num(old.r[col('월세')]);
      const p1 = num(x['가격']), m1 = num(x['월세']);
      const endCell = x['노출종료일'] || '';
      if (p0 === p1 && (m0 === m1 || !m1)) {
        res.same++;
        if (commit && endCell && col('노출종료일') >= 0) sh.getRange(old.row, col('노출종료일') + 1).setValue(toCell_('노출종료일', endCell));
        return;
      }
      const from = won(p0) + (m0 ? ' / ' + m0 + '만' : ''), to = won(p1) + (m1 ? ' / ' + m1 + '만' : '');
      res.updated.push({ no: no, type: x['거래유형'], py: x['평형'] || '', from: from, to: to });
      if (commit) {
        sh.getRange(old.row, col('가격') + 1).setValue(p1);
        if (m1) sh.getRange(old.row, col('월세') + 1).setValue(m1);
        if (endCell && col('노출종료일') >= 0) sh.getRange(old.row, col('노출종료일') + 1).setValue(toCell_('노출종료일', endCell));
        const memo = String(old.r[col('메모')] || '');
        sh.getRange(old.row, col('메모') + 1).setValue((memo ? memo + '\n' : '') + md + ' 가격 변경: ' + from + ' → ' + to + ' (엑셀)');
      }
    });
    if (commit && newRows.length) sh.getRange(sh.getLastRow() + 1, 1, newRows.length, head.length).setValues(newRows);
    res.committed = !!commit;
    return res;
  } finally {
    lock.releaseLock();
  }
}

/** 앱 화면에서 오는 데이터 요청 (비밀키 확인 후 허용된 함수만 실행) */
function rpc_(key, fn, args) {
  const allowed = { getAll: getAll, saveRecord: saveRecord, deleteRecord: deleteRecord, importListings: importListings };
  if (!allowed[fn]) throw new Error('허용되지 않은 요청: ' + fn);
  return allowed[fn].apply(null, [key].concat(args));
}

// ───────────────────────── 서빙고 신동아 실제 단지 구성 ─────────────────────────
// 4호 라인 없음. 7호라인 동 = 1·2·3·5·6·7호(78세대), 9호라인 동 = 1·2·3·5·6·7·8·9호(104세대), 전 동 13층
const L6 = [1, 2, 3, 5, 6, 7], L8 = [1, 2, 3, 5, 6, 7, 8, 9];
const REAL_LAYOUT = {
  1: { lines: L8, py: 31 },  2: { lines: L6, py: 55 },  3: { lines: L6, py: 55 },
  5: { lines: L6, py: 46 },  6: { lines: L8, py: 46 },  7: { lines: L6, py: 69 },
  8: { lines: L8, py: 55 },  9: { lines: L6, py: { 1: 31, 2: 31, 3: 46, 5: 46, 6: 31, 7: 31 } },
  10: { lines: L8, py: 31 }, 11: { lines: L6, py: 69 }, 12: { lines: L6, py: 69 },
  13: { lines: L8, py: 46 }, 14: { lines: L8, py: 55 }, 15: { lines: L6, py: 46 }, 16: { lines: L6, py: 46 }
};

/**
 * 메뉴: 동구성·세대정보를 실제 라인·평형으로 바로잡음.
 * 세대정보에 이미 입력된 소유자·연락처·거주형태·메모는 그대로 유지하고 평형만 고칩니다.
 * 단지에 없는 호수(예: x04호)에 입력 내용이 있으면 맨 아래에 '확인 필요'로 남겨 둡니다.
 */
function applyRealLayout() {
  const ss = SpreadsheetApp.getActive();
  const pyOf = (d, l) => { const p = REAL_LAYOUT[d].py; return typeof p === 'number' ? p : p[l]; };

  // 1) 동구성
  const dsh = getOrCreate_('동구성');
  const dhead = HEADERS['동구성'];
  const drows = Object.keys(REAL_LAYOUT).map(Number).sort((a, b) => a - b).map(d => {
    const L = REAL_LAYOUT[d].lines;
    const groups = [];
    L.forEach(l => {
      const py = pyOf(d, l), g = groups[groups.length - 1];
      if (g && g.py === py) g.to = l; else groups.push({ from: l, to: l, py: py });
    });
    const linePy = groups.map(g => (g.from === g.to ? g.from : g.from + '-' + g.to) + ':' + g.py).join(',');
    const rec = { 동: d, 최저층: 1, 최고층: 13, 라인: L.join(','), 제외호수: '', 비고: (13 * L.length) + '세대 (4호 라인 없음)', 라인평형: linePy };
    return dhead.map(h => rec[h] === undefined ? '' : rec[h]);
  });
  dsh.clearContents();
  dsh.getRange(1, 1, 1, dhead.length).setValues([dhead]).setFontWeight('bold');
  dsh.getRange(2, 1, drows.length, dhead.length).setValues(drows);

  // 2) 세대정보 (기존 입력 보존)
  const ush = getOrCreate_('세대정보');
  const uhead = ush.getRange(1, 1, 1, ush.getLastColumn()).getValues()[0].map(String);
  const col = n => uhead.indexOf(n);
  const old = ush.getLastRow() >= 2 ? ush.getRange(2, 1, ush.getLastRow() - 1, uhead.length).getValues() : [];
  const D = v => String(v).replace(/동$/, '');
  const autoMemo = /평형 확인 필요[^·]*/;
  const byKey = {};
  old.forEach(r => { byKey[D(r[col('동')]) + '-' + String(r[col('호')])] = r; });

  const out = [];
  let kept = 0;
  Object.keys(REAL_LAYOUT).map(Number).sort((a, b) => a - b).forEach(d => {
    for (let f = 13; f >= 1; f--) {
      REAL_LAYOUT[d].lines.forEach(l => {
        const ho = f * 100 + l, k = d + '-' + ho;
        const r = byKey[k] ? byKey[k].slice() : uhead.map(() => '');
        if (byKey[k]) { kept++; delete byKey[k]; }
        r[col('동')] = d; r[col('호')] = ho; r[col('평형')] = pyOf(d, l);
        if (col('메모') >= 0) r[col('메모')] = String(r[col('메모')] || '').replace(autoMemo, '').trim();
        out.push(r);
      });
    }
  });
  out.sort((a, b) => (a[col('동')] - b[col('동')]) || (a[col('호')] - b[col('호')]));
  // 단지에 없는 호수 중 입력 내용이 있는 것은 남김
  const leftovers = Object.keys(byKey).map(k => byKey[k]).filter(r =>
    ['소유자', '소유자연락처', '거주형태'].some(n => col(n) >= 0 && String(r[col(n)]).trim() !== '') ||
    (col('메모') >= 0 && String(r[col('메모')]).replace(autoMemo, '').trim() !== ''));
  leftovers.forEach(r => {
    if (col('메모') >= 0) r[col('메모')] = ('※ 단지 구성에 없는 호수 — 확인 필요 ' + String(r[col('메모')] || '').replace(autoMemo, '')).trim();
    out.push(r);
  });
  ush.getRange(2, 1, Math.max(ush.getLastRow() - 1, 1), uhead.length).clearContent();
  ush.getRange(2, 1, out.length, uhead.length).setValues(out);
  if (col('소유자연락처') >= 0) ush.getRange(2, col('소유자연락처') + 1, out.length, 1).setNumberFormat('@');
  fixPhoneColumns_();

  const total = out.length - leftovers.length;
  const msg = '단지 구성을 적용했습니다.\n동구성 15개 동 · 세대정보 ' + total + '세대 (기존 입력 유지 ' + kept + '세대)' +
    (leftovers.length ? '\n단지에 없는 호수에 입력된 내용 ' + leftovers.length + '건은 맨 아래에 "확인 필요"로 남겼습니다.' : '');
  try { SpreadsheetApp.getUi().alert(msg); } catch (e) {}
  return msg;
}

// ───────────────────────── 전화번호 중복 방지 ─────────────────────────
const PHONE_UNIQUE = { '연락처': '연락처', '고객': '연락처' };   // 탭: 번호 칸

/** 연락처·고객 탭에 같은 번호가 이미 있으면 저장하지 않음 */
function assertNoDupPhone_(sh, head, sheetName, rec, selfRow) {
  const field = PHONE_UNIQUE[sheetName];
  if (!field || !(field in rec)) return;
  const p = normPhone_(rec[field]);
  if (p.length < 9) return;
  const c = head.indexOf(field);
  if (c < 0 || sh.getLastRow() < 2) return;
  const vals = sh.getRange(2, 1, sh.getLastRow() - 1, head.length).getValues();
  for (let i = 0; i < vals.length; i++) {
    if (i + 2 === selfRow) continue;
    if (normPhone_(vals[i][c]) === p) {
      const o = {}; head.forEach((h, j) => o[h] = vals[i][j]);
      const who = [o['동'] ? o['동'] + '동 ' + o['호'] + '호' : '', o['이름'], o['역할'], o['관계'], o['구분']].filter(v => v).join(' ');
      throw new Error('이미 등록된 번호입니다' + (who ? ' (' + who + ')' : '') + '. 기존 항목을 수정해 주세요.');
    }
  }
}

/**
 * 메뉴: 연락처·고객 탭의 같은 번호를 하나로 합침.
 * 내용이 가장 많이 채워진 줄을 남기고, 그 줄의 빈 칸은 지워지는 줄의 값으로 채움.
 */
function dedupePhones() {
  const report = [];
  Object.keys(PHONE_UNIQUE).forEach(name => {
    const sh = SpreadsheetApp.getActive().getSheetByName(name);
    if (!sh || sh.getLastRow() < 3) { report.push(name + ': 중복 없음'); return; }
    const head = sh.getRange(1, 1, 1, sh.getLastColumn()).getValues()[0].map(String);
    const c = head.indexOf(PHONE_UNIQUE[name]);
    if (c < 0) return;
    const n = sh.getLastRow() - 1;
    const vals = sh.getRange(2, 1, n, head.length).getValues();
    const filled = r => r.filter(v => v !== '' && v !== null).length;
    const groups = {}, order = [];
    vals.forEach((r, i) => {
      const p = normPhone_(r[c]);
      const k = p.length >= 9 ? p : '__row' + i;   // 번호 없는 줄은 그대로 둠
      if (!groups[k]) { groups[k] = []; order.push(k); }
      groups[k].push(r);
    });
    let removed = 0;
    const out = order.map(k => {
      const g = groups[k];
      if (g.length === 1) return g[0];
      removed += g.length - 1;
      const best = g.slice().sort((a, b) => filled(b) - filled(a))[0].slice();
      const cd = head.indexOf('동'), ch = head.indexOf('호'), cm = head.indexOf('메모');
      const unit = r => cd < 0 ? '' : (String(r[cd]).trim() ? String(r[cd]).replace(/동$/, '') + '동 ' + r[ch] + '호' : '');
      const others = [];
      g.forEach(r => {
        const same = !unit(best) || !unit(r) || unit(best) === unit(r);
        if (same) r.forEach((v, j) => { if ((best[j] === '' || best[j] === null) && v !== '' && v !== null) best[j] = v; });
        else if (others.indexOf(unit(r)) < 0) others.push(unit(r));   // 다른 세대에 있던 같은 번호는 메모로 남김
      });
      if (others.length && cm >= 0) best[cm] = (String(best[cm] || '') + ' [같은 번호 다른 세대: ' + others.join(', ') + ']').trim();
      return best;
    });
    out.forEach(r => { if (String(r[c]).trim() !== '') r[c] = normPhone_(r[c]); });
    sh.getRange(2, 1, n, head.length).clearContent();
    if (out.length) {
      sh.getRange(2, c + 1, out.length, 1).setNumberFormat('@');
      sh.getRange(2, 1, out.length, head.length).setValues(out);
    }
    report.push(name + ': ' + removed + '줄 정리 (남은 ' + out.length + '줄)');
  });
  const msg = '중복 전화번호 정리 결과\n' + report.join('\n');
  try { SpreadsheetApp.getUi().alert(msg); } catch (e) {}
  return msg;
}
