"""dealparse 的單元測試。執行：python3 -m unittest discover -s scrapers"""
import unittest
from datetime import date

from dealparse import Candidate, extract_prices, is_deal, parse_period, same_deal

K = "三商巧福"


class PeriodTest(unittest.TestCase):
    def p(self, text, ref, kw=K):
        r = parse_period(text, ref, kw)
        return r.start, r.end

    def test_range_full(self):
        t = "三商巧福「犇來吃好料」優惠11月16日至11月21日登場，「半筋半肉牛肉麵」原價195元，特惠價139元。"
        self.assertEqual(self.p(t, date(2026, 11, 16)), (date(2026, 11, 16), date(2026, 11, 21)))

    def test_range_slash_and_weekday(self):
        t = "三商巧福 11/16(一)～11/21(六) 半筋半肉牛肉麵139元"
        self.assertEqual(self.p(t, date(2026, 11, 15)), (date(2026, 11, 16), date(2026, 11, 21)))

    def test_range_short_end(self):
        t = "三商巧福5月14日至20日生日慶"
        self.assertEqual(self.p(t, date(2026, 5, 13)), (date(2026, 5, 14), date(2026, 5, 20)))

    def test_until(self):
        t = "三商餐飲旗下「三商巧福」推出限時優惠活動，即日起至11月21日期間，優惠價139元"
        self.assertEqual(self.p(t, date(2026, 11, 16)), (date(2026, 11, 16), date(2026, 11, 21)))

    def test_today_day_start_until(self):
        t = "三商巧福推出限時8天優惠！三商巧福表示，今（10）日起至9月17日同步推出「好呷好價」活動"
        self.assertEqual(self.p(t, date(2026, 9, 9)), (date(2026, 9, 10), date(2026, 9, 17)))

    def test_before(self):
        t = "三商巧福生日慶優惠「牛肉麵、排骨飯」特價119 5月20日前這樣吃最划算"
        self.assertEqual(self.p(t, date(2026, 5, 13)), (date(2026, 5, 13), date(2026, 5, 20)))

    def test_start_with_days(self):
        t = "三商巧福表示，今天11月25日起「汕頭牛肉麵159元」連吃6天"
        self.assertEqual(self.p(t, date(2026, 11, 25)), (date(2026, 11, 25), date(2026, 11, 30)))

    def test_from_today_no_end(self):
        t = "三商巧福表示，推出「犇來吃好料」活動，今天起「半筋半肉牛肉麵」特價139元"
        self.assertEqual(self.p(t, date(2026, 11, 16)), (date(2026, 11, 16), None))

    def test_year_rollover(self):
        t = "三商巧福 12/28至1/5 跨年優惠"
        self.assertEqual(self.p(t, date(2026, 12, 27)), (date(2026, 12, 28), date(2027, 1, 5)))

    def test_no_date(self):
        t = "三商巧福半筋半肉牛肉麵特價139元! 雞肉咖哩飯也降價"
        self.assertEqual(self.p(t, date(2026, 11, 16)), (None, None))

    def test_decimal_not_date(self):
        t = "三商家購以新台幣1.25億元現金收購OK超商"
        self.assertEqual(self.p(t, date(2026, 2, 10)), (None, None))

    def test_prefers_keyword_sentence(self):
        t = "福勝亭表示，今天11月25日起開運豬排定食188元連吃6天。三商巧福表示，12月1日至12月6日汕頭牛肉麵159元。"
        self.assertEqual(self.p(t, date(2026, 11, 25)), (date(2026, 12, 1), date(2026, 12, 6)))

    def test_fullwidth(self):
        t = "三商巧福１１／１６至１１／２１特價"
        self.assertEqual(self.p(t, date(2026, 11, 16)), (date(2026, 11, 16), date(2026, 11, 21)))


class PriceTest(unittest.TestCase):
    def test_excludes_original(self):
        t = "三商巧福「半筋半肉牛肉麵」原價195元，優惠價139元；「咖哩雞肉飯」原價160元，優惠價119元"
        self.assertEqual(extract_prices(t, K), [119, 139])

    def test_title(self):
        self.assertEqual(extract_prices("三商巧福半筋半肉牛肉麵139、咖哩雞肉飯119元！"), [119])


class DealTest(unittest.TestCase):
    def test_deal(self):
        self.assertTrue(is_deal("三商巧福半筋半肉牛肉麵特價139元", "", K))
        self.assertTrue(is_deal("三商巧福這品項加1元多1碗", "會員限定優惠", K))

    def test_not_deal(self):
        self.assertFalse(is_deal("三商巧福、拿坡里搬進超商？美廉社1.25億收購OK", "", K))
        self.assertFalse(is_deal("頂呱呱新品上市", "現折30元", K))
        self.assertFalse(is_deal("三商巧福推出新品", "冬季新菜單登場", K))


class SameDealTest(unittest.TestCase):
    pub = date(2026, 11, 16)

    def test_same_range(self):
        self.assertTrue(same_deal(date(2026, 11, 16), date(2026, 11, 21), [139], self.pub,
                                  date(2026, 11, 16), date(2026, 11, 21), [119, 139], self.pub))

    def test_overlap_with_open_end(self):
        self.assertTrue(same_deal(date(2026, 11, 16), date(2026, 11, 21), [119, 139], self.pub,
                                  date(2026, 11, 16), None, [139], self.pub))

    def test_no_dates_shared_price(self):
        self.assertTrue(same_deal(None, None, [139], self.pub,
                                  date(2026, 11, 16), date(2026, 11, 21), [119, 139], date(2026, 11, 17)))

    def test_different_deals(self):
        self.assertFalse(same_deal(date(2026, 11, 16), date(2026, 11, 21), [139], self.pub,
                                   date(2026, 11, 25), date(2026, 11, 30), [139, 159], date(2026, 11, 25)))
        self.assertFalse(same_deal(None, None, [139], self.pub, None, None, [139], date(2026, 12, 1)))

    def test_dedupe_key(self):
        c = Candidate(K, "t", "u", "s", self.pub, date(2026, 11, 16), date(2026, 11, 21), [139])
        self.assertEqual(c.dedupe_key(), "deal|三商巧福|2026-11-16|2026-11-21")
        c2 = Candidate(K, "t", "u", "s", self.pub, prices=[119, 139])
        self.assertEqual(c2.dedupe_key(), "deal|三商巧福|p119-139|2026W47")


if __name__ == "__main__":
    unittest.main()
