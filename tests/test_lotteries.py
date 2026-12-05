from aptdash import lotteries

ROWS = [
    {"lottery_id": "1", "lottery_name": "Bergen Tower ", "borough": "Brooklyn", "lottery_end_date": "2027-01-10T00:00:00.000",
     "unit_count": "40", "unit_distribution_studio": "10", "applied_income_ami_moderate": "12", "applied_income_ami_low": "20"},
    {"lottery_id": "2", "lottery_name": "Low Only", "borough": "Brooklyn", "lottery_end_date": "2026-12-20T00:00:00.000",
     "unit_count": "30", "applied_income_ami_low": "30"},
    {"lottery_id": "3", "lottery_name": "Midtown", "borough": "Manhattan", "lottery_end_date": "2027-02-01T00:00:00.000",
     "unit_count": "5", "applied_income_ami_middle": "5"},
]


def test_ami_bands_2026():
    assert lotteries.ami_category(95_000) == "low"
    assert lotteries.ami_category(121_800) == "moderate"
    assert lotteries.ami_category(135_000) == "moderate"
    assert lotteries.ami_category(150_000) == "middle"
    assert round(lotteries.ami_percent(118_800)) == 100


def test_annotate_marks_eligibility_and_filters_borough():
    out = lotteries.annotate(ROWS, 135_000, boroughs=["Brooklyn"])
    assert [r["lottery_id"] for r in out] == ["1", "2"]  # eligible first
    assert out[0]["eligible"] is True and out[0]["units_in_your_band"] == 12
    assert out[1]["eligible"] is False
    assert out[0]["url"].endswith("/1") and out[0]["deadline"] == "2027-01-10"


def test_annotate_without_income():
    out = lotteries.annotate(ROWS, None)
    assert len(out) == 3 and all(r["eligible"] is None for r in out)


class FakeResp:
    def __init__(self, data):
        self.data = data

    def raise_for_status(self):
        pass

    def json(self):
        return self.data


class FakeSession:
    def __init__(self):
        self.calls = []

    def get(self, url, params=None, timeout=None):
        self.calls.append((url, params))
        return FakeResp(ROWS)


def test_fetch_open_queries_by_deadline():
    from datetime import date
    s = FakeSession()
    assert lotteries.fetch_open(date(2026, 12, 5), session=s) == ROWS
    url, params = s.calls[0]
    assert "vy5i-a666" in url and "2026-12-05" in params["$where"]
