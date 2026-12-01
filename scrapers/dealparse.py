"""特價消息的規則判讀：日期區間、價格、是不是特價、去重鍵。只用標準函式庫。

判讀順序：先看「從第一次提到品牌那句開始」的文字，找不到才看整段文字。
判讀不到日期時回傳 None，由呼叫端決定怎麼處理（不排開始當天的提醒）。
"""
from __future__ import annotations

import re
from dataclasses import dataclass, field
from datetime import date, timedelta

# 全形數字與符號 → 半形
_TRANS = str.maketrans("０１２３４５６７８９／～〜－—–：（）", "0123456789/~~---:()")

DEAL_WORDS = re.compile(
    r"特價|優惠|限時|限定|現折|折扣|[0-9一二三四五六七八九]折|現省|省\d|買[一1]送[一1]|半價|週年慶|生日慶|"
    r"加價|下殺|好康|降價|直降|免費|銅板|元起|開吃"
)
EXCLUDE_WORDS = re.compile(r"收購|併購|營收|股價|財報|股東|法說|展店|徵才|裁員|上市|上櫃|罰|食安|漲價")

_MD = r"(?:(?P<{p}y>20\d\d)[/年-])?(?P<{p}m>1[0-2]|0?[1-9])\s*[/月]\s*(?P<{p}d>3[01]|[12]\d|0?[1-9])日?"
_WEEKDAY = r"(?:\s*\([一二三四五六日天]\))?"
_SEP = r"\s*(?:起)?\s*(?:至|到|~|-|－|~|起至|起到)\s*"
# 第二個日期可以只寫「21日」（同一個月）
_END_SHORT = r"(?P<eshort>3[01]|[12]\d|0?[1-9])日"

RANGE_RE = re.compile(_MD.format(p="s") + _WEEKDAY + _SEP + "(?:" + _MD.format(p="e") + "|" + _END_SHORT + ")" + _WEEKDAY)
UNTIL_RE = re.compile(r"(?:即日起|今天起|今日起|即起|從今天)\s*(?:至|到|~|-)\s*" + _MD.format(p="e"))
BEFORE_RE = re.compile(_MD.format(p="e") + _WEEKDAY + r"\s*(?:前|止|為止|截止)")
TODAY_DAY_START_RE = re.compile(r"今\s*\(\s*(?P<sd>3[01]|[12]\d|0?[1-9])\s*\)\s*日?\s*起")
START_RE = re.compile(_MD.format(p="s") + _WEEKDAY + r"\s*(?:起|開始|開賣|登場)")
END_AFTER_RE = re.compile(r"(?:起至|起到|至|到)\s*" + _MD.format(p="e"))
FROM_TODAY_RE = re.compile(r"即日起|今天起|今日起|今起|即起")
DAYS_RE = re.compile(r"(?:連吃|連續|一連|限時|連)\s*(?P<n>\d{1,2}|[一二三四五六七八九十]{1,2})\s*天")
PRICE_RE = re.compile(r"(?<!\d)(?P<v>\d{2,4})\s*元(?!起跳)")
ORIG_PRICE_RE = re.compile(r"原價\s*(?P<v>\d{2,4})\s*元")

_CN_NUM = {"一": 1, "二": 2, "三": 3, "四": 4, "五": 5, "六": 6, "七": 7, "八": 8, "九": 9, "十": 10}


def normalize(text: str) -> str:
    text = (text or "").translate(_TRANS)
    text = re.sub(r"\s+", " ", text)
    return text


def _cn_int(s: str) -> int:
    if s.isdigit():
        return int(s)
    if len(s) == 1:
        return _CN_NUM.get(s, 0)
    if s[0] == "十":
        return 10 + _CN_NUM.get(s[1], 0)
    if s[-1] == "十":
        return _CN_NUM.get(s[0], 0) * 10
    return _CN_NUM.get(s[0], 0) * 10 + _CN_NUM.get(s[-1], 0)


def _mkdate(y: str | None, m: str, d: str, ref: date) -> date | None:
    try:
        if y:
            return date(int(y), int(m), int(d))
        cand = date(ref.year, int(m), int(d))
    except ValueError:
        return None
    # 沒寫年份：取離發布日最近的那一年（12 月底的新聞寫 1/5 是明年）
    if (cand - ref).days < -120:
        cand = cand.replace(year=ref.year + 1)
    elif (cand - ref).days > 240:
        cand = cand.replace(year=ref.year - 1)
    return cand


def focus(text: str, keyword: str | None) -> str:
    """從第一個提到品牌的句子開始往後取（同一篇新聞介紹多家店時，前面別家的日期、價格不算）。"""
    if not keyword:
        return text
    i = text.find(keyword)
    if i < 0:
        return text
    starts = [m.end() for m in re.finditer(r"[。！!；;?？]", text[:i])]
    return text[starts[-1] if starts else 0:]


@dataclass
class Period:
    start: date | None = None
    end: date | None = None

    def ok(self) -> bool:
        return self.start is not None or self.end is not None


def _period_in(text: str, ref: date) -> Period:
    m = RANGE_RE.search(text)
    if m:
        s = _mkdate(m["sy"], m["sm"], m["sd"], ref)
        if m["eshort"]:
            e = _mkdate(m["sy"], m["sm"], m["eshort"], ref) if s else None
            if s and e and e < s:  # 11月28日至3日 → 跨月
                nm = s.replace(day=1) + timedelta(days=32)
                e = _mkdate(str(nm.year), str(nm.month), m["eshort"], ref)
        else:
            e = _mkdate(m["ey"], m["em"], m["ed"], s or ref)
            if s and e and e < s:
                e = e.replace(year=e.year + 1)
        if s and e and 0 <= (e - s).days <= 92:
            return Period(s, e)

    m = UNTIL_RE.search(text)
    if m:
        e = _mkdate(m["ey"], m["em"], m["ed"], ref)
        if e:
            return Period(ref if ref <= e else None, e)

    start: date | None = None
    m = TODAY_DAY_START_RE.search(text)
    if m:
        try:
            start = ref.replace(day=int(m["sd"]))
        except ValueError:
            start = None
    if start is None:
        m = START_RE.search(text)
        if m:
            start = _mkdate(m["sy"], m["sm"], m["sd"], ref)

    end: date | None = None
    m = BEFORE_RE.search(text)
    if m:
        end = _mkdate(m["ey"], m["em"], m["ed"], start or ref)

    if start is not None and end is None:
        m = END_AFTER_RE.search(text)
        if m:
            end = _mkdate(m["ey"], m["em"], m["ed"], start)

    if start is None and (end is not None or FROM_TODAY_RE.search(text)):
        start = ref
    if start is not None and end is None:
        m = DAYS_RE.search(text)
        if m:
            n = _cn_int(m["n"])
            if 1 <= n <= 60:
                end = start + timedelta(days=n - 1)
    if start and end and end < start:
        end = None
    return Period(start, end)


def parse_period(text: str, ref: date, keyword: str | None = None, fallback: bool = True) -> Period:
    """從新聞文字判讀特價期間。ref 是新聞發布日（台北時間）。
    fallback=False 時只看提到品牌之後的文字，找不到就回傳空的 Period。"""
    text = normalize(text)
    focused = focus(text, keyword)
    if focused != text:
        p = _period_in(focused, ref)
        if p.ok() or not fallback:
            return p
    return _period_in(text, ref)


def extract_prices(text: str, keyword: str | None = None) -> list[int]:
    """特價金額（排除「原價 xxx 元」），由小到大、不重複。"""
    text = normalize(text)
    focused = focus(text, keyword)
    if PRICE_RE.search(ORIG_PRICE_RE.sub("", focused)):
        text = focused
    text = ORIG_PRICE_RE.sub("", text)
    vals = {int(m["v"]) for m in PRICE_RE.finditer(text)}
    return sorted(v for v in vals if 10 <= v <= 3000)


def is_deal(title: str, desc: str, keyword: str) -> bool:
    title, desc = normalize(title), normalize(desc)
    if keyword not in title and keyword not in desc:
        return False
    if EXCLUDE_WORDS.search(title):
        return False
    return bool(DEAL_WORDS.search(title) or DEAL_WORDS.search(desc))


@dataclass
class Candidate:
    """一則新聞判讀後的結果；同一個特價的多則新聞會合併成一個。"""
    keyword: str
    title: str
    url: str
    source_name: str
    published: date
    start: date | None = None
    end: date | None = None
    prices: list[int] = field(default_factory=list)
    titles: list[str] = field(default_factory=list)

    def dedupe_key(self) -> str:
        if self.start or self.end:
            return f"deal|{self.keyword}|{self.start or ''}|{self.end or ''}"
        y, w, _ = self.published.isocalendar()
        p = "-".join(str(v) for v in self.prices[:3]) or "na"
        return f"deal|{self.keyword}|p{p}|{y}W{w:02d}"


def same_deal(a_start, a_end, a_prices, a_pub, b_start, b_end, b_prices, b_pub) -> bool:
    """判斷兩則消息是不是同一個特價：日期區間重疊，或是發布日相近且有相同價格。"""
    def rng(s, e, pub):
        s2 = s or pub
        e2 = e or (s2 + timedelta(days=6))
        return s2, e2

    shared_price = bool(set(a_prices) & set(b_prices))
    a_has = a_start is not None or a_end is not None
    b_has = b_start is not None or b_end is not None
    if a_has and b_has:
        if a_start == b_start and a_end == b_end:
            return True
        as_, ae = rng(a_start, a_end, a_pub)
        bs, be = rng(b_start, b_end, b_pub)
        overlap = as_ <= be and bs <= ae
        return overlap and (shared_price or not a_prices or not b_prices)
    # 至少一邊沒有日期：發布日相差 7 天內、價格有交集
    return abs((a_pub - b_pub).days) <= 7 and shared_price


def merge(into: Candidate, other: Candidate) -> None:
    """把同一個特價的另一則新聞資訊補進來（日期以有寫的為準，區間取最完整的）。"""
    if into.start is None or (other.start and other.end and not into.end):
        into.start = other.start or into.start
    if into.end is None and other.end is not None:
        into.end = other.end
    into.prices = sorted(set(into.prices) | set(other.prices))
    into.titles.append(other.title)
    if other.published < into.published:
        into.published = other.published
