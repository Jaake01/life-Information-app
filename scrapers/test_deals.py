"""deals.plan 的單元測試：用假的新聞來源，不連網路。"""
import unittest
from datetime import date, datetime

from dealparse import Candidate
from deals import TZ, plan

K = "三商巧福"
NOW = datetime(2026, 11, 16, 10, 0, tzinfo=TZ)


def fake(cands):
    return lambda kw, now: [Candidate(**{**c, "titles": [c["title"]]}) for c in cands]


def ctx(feed=None, mutes=None, items_by_feed=None):
    return {"watch": [{"kind": "deal", "keyword": K, "enabled": True, "deleted": False}],
            "mutes": mutes or [], "feed": feed or [], "meta": {"deal_remind_time": "08:30"},
            "items_by_feed": items_by_feed or {}}


C1 = dict(keyword=K, title="三商巧福半筋半肉139", url="https://x/1", source_name="udn", published=date(2026, 11, 16),
          start=date(2026, 11, 17), end=date(2026, 11, 21), prices=[119, 139])


class PlanTest(unittest.TestCase):
    def test_new_deal_creates_feed_item_notify(self):
        r = plan(ctx(), NOW, fake([C1]))
        self.assertEqual(len(r["feed"]), 1)
        self.assertEqual(len(r["notify"]), 1)
        item = r["items"][0]
        self.assertEqual(item["start_at"], "2026-11-17T00:00:00+08:00")
        self.assertEqual(item["end_at"], "2026-11-22T00:00:00+08:00")
        self.assertEqual(item["remind_at"], "2026-11-17T08:30:00+08:00")
        self.assertEqual(item["feed_id"], r["feed"][0]["id"])
        self.assertEqual(r["notify"][0]["item_id"], item["id"])

    def test_started_today_has_no_past_reminder(self):
        r = plan(ctx(), NOW, fake([{**C1, "start": date(2026, 11, 16)}]))
        self.assertEqual(r["items"][0]["remind_at"], "")
        self.assertEqual(r["feed"][0]["stage"], "start_sent")

    def test_already_seen_not_notified_again(self):
        first = plan(ctx(), NOW, fake([C1]))
        again = plan(ctx(feed=first["feed"]), NOW, fake([{**C1, "title": "別家媒體", "url": "https://y"}]))
        self.assertEqual(again["notify"], [])
        self.assertEqual(again["items"], [])

    def test_no_dates_then_dates_found_later(self):
        nodate = {**C1, "start": None, "end": None}
        first = plan(ctx(), NOW, fake([nodate]))
        self.assertEqual(first["items"], [])
        self.assertEqual(len(first["notify"]), 1)
        later = plan(ctx(feed=first["feed"]), NOW, fake([C1]))
        self.assertEqual(later["notify"], [])
        self.assertEqual(later["feed"][0]["deal_end"], "2026-11-21")
        self.assertEqual(len(later["items"]), 1)

    def test_muted_brand(self):
        r = plan(ctx(mutes=[{"scope": "brand", "value": K, "deleted": False}]), NOW, fake([C1]))
        self.assertEqual(r["notify"], [])

    def test_muted_event(self):
        key = "deal|三商巧福|2026-11-17|2026-11-21"
        r = plan(ctx(mutes=[{"scope": "event", "value": key, "deleted": False}]), NOW, fake([C1]))
        self.assertEqual(r["notify"], [])

    def test_muted_event_no_item_on_date_update(self):
        nodate = {**C1, "start": None, "end": None}
        first = plan(ctx(), NOW, fake([nodate]))
        key = first["feed"][0]["dedupe_key"]
        later = plan(ctx(feed=first["feed"], mutes=[{"scope": "event", "value": key}]), NOW, fake([C1]))
        self.assertEqual(later["items"], [])

    def test_deleted_linked_item_not_recreated(self):
        nodate = {**C1, "start": None, "end": None}
        first = plan(ctx(), NOW, fake([nodate]))
        fid = first["feed"][0]["id"]
        later = plan(ctx(feed=first["feed"], items_by_feed={fid: {"id": "it1", "deleted": True}}), NOW, fake([C1]))
        self.assertEqual(later["items"], [])

    def test_end_found_later_keeps_user_edits(self):
        """先只知道開始日、後來才知道結束日：只更新日期，不蓋掉使用者改過的標題、提醒"""
        first = plan(ctx(), NOW, fake([{**C1, "end": None}]))
        it = first["items"][0]
        linked = {it["feed_id"]: {"id": it["id"], "start_at": it["start_at"], "end_at": it["end_at"], "deleted": False}}
        later = plan(ctx(feed=first["feed"], items_by_feed=linked), NOW, fake([C1]))
        self.assertEqual(set(later["items"][0]), {"id", "start_at", "end_at", "updated_at"})
        self.assertEqual(later["items"][0]["end_at"], "2026-11-22T00:00:00+08:00")

    def test_user_moved_dates_are_left_alone(self):
        first = plan(ctx(), NOW, fake([{**C1, "end": None}]))
        fid = first["feed"][0]["id"]
        moved = {fid: {"id": "it1", "start_at": "2026-11-19T00:00:00+08:00", "end_at": "2026-11-20T00:00:00+08:00", "deleted": False}}
        later = plan(ctx(feed=first["feed"], items_by_feed=moved), NOW, fake([C1]))
        self.assertEqual(later["items"], [])
        self.assertEqual(later["feed"][0]["deal_end"], "2026-11-21")


if __name__ == "__main__":
    unittest.main()
