"""每天抓一次特價消息（GitHub Actions 執行）。

流程：
  1. 向 Apps Script 網頁 API 拿 watch（要追的關鍵字）、mutes（沒興趣清單）、feed（已收過的消息）
  2. 每個關鍵字抓 Bing 新聞和 Google 新聞 RSS，用規則判讀特價期間與價格
  3. 同一個特價的多則新聞合併；跟 feed 比對，只留下新的
  4. 新消息寫進 feed，有開始日期的在 items 建一筆整天行程（開始當天早上提醒）
  5. Apps Script 寫完後推播第一次通知，並叫手機同步

只用 Python 標準函式庫。環境變數：
  LIFEAPP_API_URL   Apps Script 網頁應用程式網址（…/exec）
  LIFEAPP_API_KEY   同一把 API 金鑰
參數：
  --dry-run         只印出判讀結果，不寫入（沒設環境變數時預設追「三商巧福」）
"""
from __future__ import annotations

import argparse
import html
import json
import os
import re
import sys
import time as _time
import urllib.parse
import urllib.request
import uuid
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from datetime import date, datetime, time, timedelta
from email.utils import parsedate_to_datetime
from zoneinfo import ZoneInfo

from dealparse import Candidate, extract_prices, is_deal, normalize, parse_period, same_deal

TZ = ZoneInfo("Asia/Taipei")
UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36"
# Bing 看到完整瀏覽器 UA 會回網頁而不是 RSS，抓 RSS 用簡短 UA
RSS_UA = "Mozilla/5.0"
LOOKBACK_DAYS = 14          # 只看最近兩週的新聞
OPEN_END_DAYS = 7           # 沒寫結束日的特價，開始 7 天後就當作過期
MAX_ARTICLE_FETCH = 8       # 摘要判讀不到日期時，最多再抓幾篇原文
DEFAULT_REMIND = "09:00"


@dataclass
class Article:
    title: str
    desc: str
    url: str
    source: str
    published: datetime


# ---------------- 網路 ----------------

def http_get(url: str, timeout: int = 20, ua: str = UA) -> str:
    url = urllib.parse.quote(url, safe=":/?&=%#+,;@!$'()*~")  # 網址裡的中文要先編碼
    req = urllib.request.Request(url, headers={"User-Agent": ua, "Accept-Language": "zh-TW,zh;q=0.9"})
    with urllib.request.urlopen(req, timeout=timeout) as res:
        raw = res.read(2_000_000)
        charset = res.headers.get_content_charset() or "utf-8"
    return raw.decode(charset, errors="replace")


class Api:
    def __init__(self, url: str, key: str):
        self.url, self.key = url, key

    def call(self, action: str, **extra) -> dict:
        body = json.dumps({"key": self.key, "action": action, **extra}, ensure_ascii=False).encode()
        req = urllib.request.Request(self.url, data=body, headers={"Content-Type": "application/json"})
        # Apps Script 回 302 轉到 googleusercontent，urllib 會自動改用 GET 跟過去
        with urllib.request.urlopen(req, timeout=90) as res:
            text = res.read().decode("utf-8", errors="replace")
        try:
            data = json.loads(text)
        except json.JSONDecodeError:
            raise RuntimeError(f"API 回應不是 JSON（檢查部署權限）：{text[:200]}")
        if not data.get("ok"):
            raise RuntimeError(f"API 錯誤：{data.get('error')}")
        return data


# ---------------- 新聞來源 ----------------

def _pubdate(s: str) -> datetime | None:
    try:
        return parsedate_to_datetime(s).astimezone(TZ)
    except (TypeError, ValueError):
        return None


def fetch_bing(keyword: str) -> list[Article]:
    """Bing 新聞 RSS：有摘要、連結帶原始新聞網址。"""
    q = urllib.parse.quote(keyword)
    url = f"https://www.bing.com/news/search?q={q}&format=rss&setlang=zh-TW&cc=TW"
    # Bing 偶爾會回一般網頁而不是 RSS，重試幾次
    for attempt in range(6):
        xml = http_get(url, ua=RSS_UA)
        if xml.lstrip().startswith("<?xml") or xml.lstrip().startswith("<rss"):
            break
        _time.sleep(2 + attempt * 2)
    else:
        raise RuntimeError("Bing 連續回傳網頁而不是 RSS")
    out = []
    for it in ET.fromstring(xml).iter("item"):
        link = it.findtext("link") or ""
        real = urllib.parse.parse_qs(urllib.parse.urlparse(link).query).get("url", [link])[0]
        src = next((c.text for c in it if c.tag.endswith("Source")), "") or urllib.parse.urlparse(real).netloc
        pub = _pubdate(it.findtext("pubDate") or "")
        if pub:
            out.append(Article(html.unescape(it.findtext("title") or ""), html.unescape(it.findtext("description") or ""),
                               real, src, pub))
    return out


def fetch_google(keyword: str) -> list[Article]:
    """Google 新聞 RSS：只有標題，當補充來源。"""
    q = urllib.parse.quote(f'"{keyword}" when:{LOOKBACK_DAYS}d')
    xml = http_get(f"https://news.google.com/rss/search?q={q}&hl=zh-TW&gl=TW&ceid=TW:zh-Hant", ua=RSS_UA)
    out = []
    for it in ET.fromstring(xml).iter("item"):
        src = it.findtext("source") or ""
        title = html.unescape(it.findtext("title") or "")
        if src and title.endswith(" - " + src):
            title = title[: -len(src) - 3]
        pub = _pubdate(it.findtext("pubDate") or "")
        if pub:
            out.append(Article(title, "", it.findtext("link") or "", src, pub))
    return out


def article_text(url: str) -> str:
    """抓新聞原文，取 meta 描述和 <p> 段落文字。Google 新聞的轉址連結抓不到，直接略過。"""
    if not url or "news.google.com" in url:
        return ""
    try:
        page = http_get(url, timeout=15)
    except Exception as e:  # noqa: BLE001 抓不到原文不影響其他消息
        print(f"  （抓原文失敗 {url}：{e}）")
        return ""
    page = re.sub(r"(?is)<(script|style)[^>]*>.*?</\1>", " ", page)
    metas = re.findall(r'(?is)<meta[^>]+(?:name|property)="(?:og:)?description"[^>]+content="([^"]*)"', page)
    paras = re.findall(r"(?is)<p[^>]*>(.*?)</p>", page)
    text = " ".join(metas + paras[:40])
    return html.unescape(re.sub(r"<[^>]+>", " ", text))


# ---------------- 判讀與比對 ----------------

def candidates_for(keyword: str, now: datetime) -> list[Candidate]:
    articles: list[Article] = []
    for fetch in (fetch_bing, fetch_google):
        try:
            got = fetch(keyword)
            print(f"  {fetch.__name__}: {len(got)} 則")
            articles += got
        except Exception as e:  # noqa: BLE001 一個來源壞掉，另一個照跑
            print(f"  ⚠ {fetch.__name__} 失敗：{e}")

    today = now.date()
    # 同標題的新聞（Bing 和 Google 都有）只留摘要最長的那則
    by_title: dict[str, Article] = {}
    for a in articles:
        key = re.sub(r"\W", "", normalize(a.title))
        if key not in by_title or len(a.desc) > len(by_title[key].desc):
            by_title[key] = a

    fetched = 0
    out: list[Candidate] = []
    for a in sorted(by_title.values(), key=lambda a: a.published):
        if (now - a.published).days > LOOKBACK_DAYS or not is_deal(a.title, a.desc, keyword):
            continue
        pub = a.published.date()
        text = f"{a.title}。{a.desc}"
        # 先只看提到品牌之後的文字；沒有結束日就抓原文再看一次；都沒有才看整段摘要
        period = parse_period(text, pub, keyword, fallback=False)
        if period.end is None and fetched < MAX_ARTICLE_FETCH and "news.google.com" not in a.url:
            fetched += 1
            body = article_text(a.url)
            if body:
                p2 = parse_period(f"{text}。{body}", pub, keyword, fallback=False)
                if p2.end or (p2.start and not period.start):
                    period = p2
        if not period.ok():
            period = parse_period(text, pub, keyword)
        prices = extract_prices(a.title, keyword) or extract_prices(text, keyword)
        c = Candidate(keyword, a.title, a.url, a.source, pub, period.start, period.end, prices, [a.title])
        # 已經結束的特價不通知
        if c.end and c.end < today:
            continue
        if not c.end and (c.start or pub) < today - timedelta(days=OPEN_END_DAYS):
            continue
        out.append(c)

    # 同一個特價的多則新聞合併成一個
    clusters: list[Candidate] = []
    for c in out:
        for k in clusters:
            if same_deal(k.start, k.end, k.prices, k.published, c.start, c.end, c.prices, c.published):
                merge_into(k, c)
                break
        else:
            clusters.append(c)
    return clusters


def merge_into(k: Candidate, c: Candidate) -> None:
    from dealparse import merge
    # 有完整期間的那則當代表（標題、網址）
    if c.start and c.end and not (k.start and k.end):
        k.title, k.url, k.source_name = c.title, c.url, c.source_name
    merge(k, c)


def _d(s: str) -> date | None:
    m = re.match(r"(\d{4})-(\d\d)-(\d\d)", s or "")
    return date(int(m[1]), int(m[2]), int(m[3])) if m else None


def _prices(s: str) -> list[int]:
    return sorted({int(v) for v in re.findall(r"\d{2,4}", s or "")})


def _bool(v) -> bool:
    return v is True or str(v).strip().upper() == "TRUE"


def remind_time(meta: dict) -> time:
    m = re.search(r"(\d{1,2}):(\d{2})", str(meta.get("deal_remind_time") or DEFAULT_REMIND))
    return time(int(m[1]), int(m[2])) if m else time(9, 0)


def iso(dt: datetime) -> str:
    return dt.astimezone(TZ).isoformat(timespec="seconds")


def period_label(start: date | None, end: date | None) -> str:
    f = lambda d: f"{d.month}/{d.day}"  # noqa: E731
    if start and end:
        return f"{f(start)}–{f(end)}" if start != end else f(start)
    if start:
        return f"{f(start)} 起"
    if end:
        return f"到 {f(end)}"
    return "日期未定"


def price_label(prices: list[int]) -> str:
    return "、".join(f"{p}元" for p in prices[:4])


def make_item(feed: dict, start: date, end: date | None, rt: time, now: datetime, item_id: str | None = None) -> dict:
    last = end or start
    remind = datetime.combine(start, rt, TZ)
    brand = feed["artist_or_brand"]
    price = feed.get("price") or ""
    return {
        "id": item_id or str(uuid.uuid4()),
        "type": "event",
        "title": f"{brand} 特價" + (f" {price}" if price else ""),
        "body": f"{feed['title']}\n{feed['url']}",
        "tags": "特價",
        "start_at": iso(datetime.combine(start, time(0), TZ)),
        "end_at": iso(datetime.combine(last + timedelta(days=1), time(0), TZ)),
        "all_day": True,
        "remind_at": iso(remind) if remind > now else "",
        "repeat": "",
        "done": False,
        "pinned": False,
        "source": "actions",
        "feed_id": feed["id"],
        "updated_at": iso(now),
        "deleted": False,
    }


def untouched(item: dict, start: date | None) -> bool:
    """行程的日期是不是還維持自動建立時的樣子（開始日一天）。使用者自己改過日期就不要再動。"""
    return bool(start) and _d(item.get("start_at")) == start and _d(item.get("end_at")) == start + timedelta(days=1)


def plan(ctx: dict, now: datetime, fetcher=candidates_for) -> dict:
    """比對抓到的消息與試算表現況，算出要寫入什麼。fetcher 可換掉方便測試。"""
    today = now.date()
    rt = remind_time(ctx.get("meta") or {})
    mutes = [m for m in ctx.get("mutes", []) if not _bool(m.get("deleted"))]
    muted_brands = {m["value"] for m in mutes if m.get("scope") == "brand"}
    muted_events = {m["value"] for m in mutes if m.get("scope") == "event"}
    feed_rows = [f for f in ctx.get("feed", []) if f.get("kind") == "deal"]
    items_by_feed = ctx.get("items_by_feed") or {}

    feed_upserts: list[dict] = []
    item_upserts: list[dict] = []
    notify: list[dict] = []

    watch = [w for w in ctx.get("watch", []) if w.get("kind") == "deal" and _bool(w.get("enabled", True))
             and not _bool(w.get("deleted")) and w.get("keyword")]
    for w in watch:
        kw = str(w["keyword"]).strip()
        print(f"■ {kw}")
        if kw in muted_brands:
            print("  已封鎖這個品牌，略過")
            continue
        for c in fetcher(kw, now):
            label = f"{period_label(c.start, c.end)} {price_label(c.prices)}｜{c.title}"
            existing = next((f for f in feed_rows if f.get("artist_or_brand") == kw and (
                f.get("dedupe_key") == c.dedupe_key() or same_deal(
                    _d(f.get("deal_start")), _d(f.get("deal_end")), _prices(f.get("price")),
                    _d(f.get("first_seen")) or today, c.start, c.end, c.prices, c.published))), None)

            if existing is None:
                feed = {
                    "id": str(uuid.uuid4()), "kind": "deal", "dedupe_key": c.dedupe_key(), "title": c.title,
                    "artist_or_brand": kw, "venue": "", "event_date": "", "sale_start": "",
                    "deal_start": c.start.isoformat() if c.start else "",
                    "deal_end": c.end.isoformat() if c.end else "",
                    "price": price_label(c.prices), "url": c.url, "source_name": c.source_name,
                    "first_seen": iso(now), "stage": "news_sent", "updated_at": iso(now), "deleted": False,
                }
                if feed["dedupe_key"] in muted_events:
                    print(f"  已封鎖：{label}")
                    continue
                print(f"  🆕 {label}")
                feed_rows.append(feed)
                feed_upserts.append(feed)
                item = make_item(feed, c.start, c.end, rt, now) if c.start else None
                if item:
                    item_upserts.append(item)
                notify.append({
                    "feed_id": feed["id"], "dedupe_key": feed["dedupe_key"], "brand": kw,
                    "item_id": item["id"] if item else "", "url": c.url,
                    "title": f"🏷 {kw} 特價" + (f" {feed['price']}" if feed["price"] else ""),
                    "body": f"{period_label(c.start, c.end)}｜{c.title}",
                })
                continue

            # 已收過：只補上之前判讀不到的日期，不再通知
            if _bool(existing.get("deleted")) or existing.get("dedupe_key") in muted_events:
                continue
            old_s, old_e = _d(existing.get("deal_start")), _d(existing.get("deal_end"))
            new_s, new_e = old_s or c.start, old_e or c.end
            if (new_s, new_e) == (old_s, old_e):
                print(f"  （已通知過）{label}")
                continue
            print(f"  ✏ 補上日期 {period_label(new_s, new_e)}：{existing.get('title')}")
            updated = {**existing, "deal_start": new_s.isoformat() if new_s else "",
                       "deal_end": new_e.isoformat() if new_e else "", "updated_at": iso(now)}
            existing.update(updated)
            feed_upserts.append(updated)
            linked = items_by_feed.get(existing["id"])
            if linked is None:
                if new_s:
                    item_upserts.append(make_item(updated, new_s, new_e, rt, now))
            elif new_s and not _bool(linked.get("deleted")) and untouched(linked, old_s):
                # 只帶日期：標題、提醒、打勾等使用者可能改過，沒帶的欄位試算表會保留原值
                fresh = make_item(updated, new_s, new_e, rt, now, linked["id"])
                item_upserts.append({k: fresh[k] for k in ("id", "start_at", "end_at", "updated_at")})

    # 開始日已到的消息，stage 記成 start_sent（第二次通知由手機本機的提醒負責）
    for f in feed_rows:
        s = _d(f.get("deal_start"))
        if f.get("stage") == "news_sent" and s and s <= today and not _bool(f.get("deleted")):
            if not any(u["id"] == f["id"] for u in feed_upserts):
                feed_upserts.append({**f, "stage": "start_sent", "updated_at": iso(now)})
            else:
                next(u for u in feed_upserts if u["id"] == f["id"])["stage"] = "start_sent"

    return {"feed": feed_upserts, "items": item_upserts, "notify": notify}


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    url, key = os.environ.get("LIFEAPP_API_URL", "").strip(), os.environ.get("LIFEAPP_API_KEY", "").strip()
    now = datetime.now(TZ).replace(microsecond=0)
    api = Api(url, key) if url and key else None
    if api is None and not args.dry_run:
        if os.environ.get("GITHUB_EVENT_NAME") == "schedule":
            # 還沒設定的人不要每天收到一封失敗通知信
            print("::warning::還沒設定 LIFEAPP_API_URL / LIFEAPP_API_KEY，略過。設定方式見 docs/PHASE2_SETUP.md")
            return 0
        print("::error::缺少 LIFEAPP_API_URL / LIFEAPP_API_KEY，請照 docs/PHASE2_SETUP.md 設定 Secrets")
        return 1

    if api:
        ctx = api.call("feed_context")
    else:
        print("（沒有 API 設定，用預設關鍵字試跑）")
        ctx = {"watch": [{"kind": "deal", "keyword": "三商巧福", "enabled": True}], "mutes": [], "feed": [], "meta": {}}

    result = plan(ctx, now)
    print(f"\n要寫入：feed {len(result['feed'])} 筆、行事曆 {len(result['items'])} 筆、通知 {len(result['notify'])} 則")
    if args.dry_run:
        print(json.dumps(result, ensure_ascii=False, indent=2))
        return 0
    if result["feed"] or result["items"]:
        res = api.call("feed_write", **result)
        print(f"已寫入：{res.get('summary')}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
