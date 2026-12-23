from datetime import date, timedelta
from unittest.mock import patch

import pytest
from fastapi.testclient import TestClient
from youtube_transcript_api import IpBlocked, RequestBlocked

from calculator.scorer import _grade
from main import app
from summary.generator import SummaryResult, TickerMention
from transcript.fetcher import TranscriptResult

client = TestClient(app)


def _make_ohlcv(days: int, start_price: float = 100.0, trend: float = 0.5) -> list[dict]:
    start_date = date(2026, 1, 1)
    ohlcv = []
    price = start_price
    for i in range(days):
        price += trend
        ohlcv.append(
            {
                "date": (start_date + timedelta(days=i)).isoformat(),
                "open": price,
                "high": price + 1,
                "low": price - 1,
                "close": price,
                "volume": 1000.0,
            }
        )
    return ohlcv


class TestHealth:
    def test_health_returns_ok(self):
        response = client.get("/health")

        assert response.status_code == 200
        assert response.json() == {"status": "ok"}


class TestCalculateScoreSeries:
    def test_sufficient_data_returns_full_series(self):
        # given: 130거래일치 상승 추세 데이터 (모든 지표 계산 가능)
        request_body = {
            "stocks": [
                {"stock_code": "005930", "ohlcv": _make_ohlcv(days=130)},
            ]
        }

        # when
        response = client.post("/calculate/score/series", json=request_body)

        # then: 날짜별 스코어 시계열이 OHLCV 건수만큼 통째로 내려온다
        assert response.status_code == 200
        stocks = response.json()["scores"]
        assert len(stocks) == 1
        stock = stocks[0]
        assert stock["stock_code"] == "005930"
        daily_scores = stock["daily_scores"]
        assert len(daily_scores) == 130

        latest = daily_scores[-1]
        assert latest["insufficient_data"] is False
        assert latest["trend_score"] is not None
        assert latest["mean_reversion_score"] is not None
        assert latest["composite_score"] is not None
        # 등급은 raw composite_score(절대점수) 기준으로 이 엔드포인트가 직접
        # 매긴다 - 횡단면 백분위(정규화 엔드포인트)와는 척도가 다른 별개 값.
        assert latest["grade"] == _grade(latest["composite_score"])
        assert latest["quadrant"] in {
            "trend_up_oversold",
            "trend_up_overbought",
            "trend_down_oversold",
            "trend_down_overbought",
        }

        earliest = daily_scores[0]
        assert earliest["insufficient_data"] is True
        assert earliest["trend_score"] is None
        assert earliest["mean_reversion_score"] is None
        assert earliest["quadrant"] is None

    def test_insufficient_data_marks_flag_for_short_history(self):
        # given: 3거래일치 데이터만 존재 (신규상장 직후 상황)
        request_body = {
            "stocks": [
                {"stock_code": "999999", "ohlcv": _make_ohlcv(days=3)},
            ]
        }

        # when
        response = client.post("/calculate/score/series", json=request_body)

        # then
        assert response.status_code == 200
        daily_scores = response.json()["scores"][0]["daily_scores"]
        assert len(daily_scores) == 3
        assert all(row["insufficient_data"] is True for row in daily_scores)
        assert all(row["trend_score"] is None for row in daily_scores)
        assert all(row["mean_reversion_score"] is None for row in daily_scores)
        assert all(row["quadrant"] is None for row in daily_scores)

    def test_multiple_stocks_in_one_batch(self):
        # given
        request_body = {
            "stocks": [
                {"stock_code": "005930", "ohlcv": _make_ohlcv(days=130, trend=0.5)},
                {"stock_code": "000660", "ohlcv": _make_ohlcv(days=130, trend=-0.5)},
            ]
        }

        # when
        response = client.post("/calculate/score/series", json=request_body)

        # then
        assert response.status_code == 200
        stocks = response.json()["scores"]
        assert [s["stock_code"] for s in stocks] == ["005930", "000660"]


class TestBacktestScore:
    def test_returns_both_axes_with_all_horizons(self):
        # given: 벤치마크보다 완만하게 오르는 300거래일치 데이터(초과수익률이
        # 발생하도록 종목 추세를 벤치마크보다 강하게 설정)
        request_body = {
            "stock_code": "005930",
            "ohlcv": _make_ohlcv(days=300, trend=0.5),
            "benchmark_ohlcv": _make_ohlcv(days=300, trend=0.1),
        }

        # when
        response = client.post("/backtest/score", json=request_body)

        # then
        assert response.status_code == 200
        body = response.json()
        assert body["stock_code"] == "005930"
        assert body["score_version"]
        assert body["sample_days"] == 300
        assert {axis["axis"] for axis in body["axes"]} == {"trend", "mean_reversion"}
        for axis in body["axes"]:
            assert [h["horizon"] for h in axis["horizons"]] == [5, 10, 20, 60]
            for horizon in axis["horizons"]:
                assert horizon["sample_size"] >= 0

    def test_includes_daily_score_series_with_none_during_warmup(self):
        # given: 초반 워밍업 구간(120일 이평 등 아직 계산 불가)이 포함된 데이터
        request_body = {
            "stock_code": "005930",
            "ohlcv": _make_ohlcv(days=300, trend=0.5),
            "benchmark_ohlcv": _make_ohlcv(days=300, trend=0.1),
        }

        # when
        response = client.post("/backtest/score", json=request_body)

        # then: 프론트 차트 오버레이/히스토그램용 일별 시계열이 함께 내려오고,
        # NaN이 유효하지 않은 JSON이라 워밍업 구간은 null로 정상 변환돼야 한다
        body = response.json()
        daily_scores = body["daily_scores"]
        assert len(daily_scores) == 300
        assert daily_scores[0]["trend_score"] is None
        assert daily_scores[0]["quadrant"] is None
        assert daily_scores[-1]["trend_score"] is not None
        assert daily_scores[-1]["close"] > 0

    def test_includes_v4_candidates_only_where_both_axes_exist(self):
        request_body = {
            "stock_code": "005930",
            "ohlcv": _make_ohlcv(days=300, trend=0.5),
            "benchmark_ohlcv": _make_ohlcv(days=300, trend=0.1),
        }

        body = client.post("/backtest/score", json=request_body).json()

        # Spring이 접두사로 현재 버전과 후보를 구분한다(BacktestDailyScore.CANDIDATE_VERSION_PREFIX)
        assert [c["score_version"] for c in body["candidates"]] == ["cand-v4.0-ma", "cand-v4.0-mix"]
        assert not body["score_version"].startswith("cand-")
        for candidate in body["candidates"]:
            rows = candidate["daily_scores"]
            assert len(rows) == 180  # 300 - 추세 축이 없는 앞 120거래일
            assert rows[-1]["date"] == body["daily_scores"][-1]["date"]
            assert all(r["trend_score"] is not None and r["quadrant"] is not None for r in rows)
            assert all(r["grade"] is None for r in rows)

    def test_short_history_yields_empty_candidates(self):
        request_body = {
            "stock_code": "005930",
            "ohlcv": _make_ohlcv(days=100, trend=0.5),
            "benchmark_ohlcv": _make_ohlcv(days=100, trend=0.1),
        }

        response = client.post("/backtest/score", json=request_body)

        assert response.status_code == 200
        assert all(c["daily_scores"] == [] for c in response.json()["candidates"])


class TestTranscribe:
    def test_returns_available_transcript(self):
        with patch("main.fetch_transcript") as mock_fetch:
            mock_fetch.return_value = TranscriptResult(
                available=True, source="youtube_auto_caption", lang="ko", content="안녕하세요 반갑습니다", char_count=11
            )

            response = client.post("/transcribe", json={"video_id": "abc123"})

            assert response.status_code == 200
            body = response.json()
            assert body["available"] is True
            assert body["content"] == "안녕하세요 반갑습니다"
            mock_fetch.assert_called_once_with("abc123")

    def test_returns_unavailable_when_video_has_no_captions(self):
        with patch("main.fetch_transcript") as mock_fetch:
            mock_fetch.return_value = TranscriptResult(available=False, reason="TranscriptsDisabled")

            response = client.post("/transcribe", json={"video_id": "abc123"})

            assert response.status_code == 200
            body = response.json()
            assert body["available"] is False
            assert body["reason"] == "TranscriptsDisabled"
            assert body["content"] is None

    @pytest.mark.parametrize("blocked", [RequestBlocked, IpBlocked])
    def test_returns_429_when_youtube_blocks_this_ip(self, blocked):
        with patch("main.fetch_transcript", side_effect=blocked("abc123")):
            response = client.post("/transcribe", json={"video_id": "abc123"})

            assert response.status_code == 429


class TestSummarize:
    def test_returns_structured_summary(self):
        with patch("main.generate_summary") as mock_generate:
            mock_generate.return_value = SummaryResult(
                summary="요약 내용",
                key_points=["포인트1"],
                mentioned_tickers=[
                    TickerMention(ticker_code="005930", ticker_name="삼성전자", stance="BULLISH", confidence=0.8)
                ],
                caveat="투자 권유 아님",
                model="claude-haiku-4-5",
                input_tokens=100,
                output_tokens=50,
            )

            response = client.post(
                "/summarize",
                json={
                    "video_title": "제목",
                    "channel_name": "채널",
                    "transcript_content": "자막",
                },
            )

            assert response.status_code == 200
            body = response.json()
            assert body["summary"] == "요약 내용"
            assert body["mentioned_tickers"][0]["ticker_code"] == "005930"
            assert body["input_tokens"] == 100
            mock_generate.assert_called_once_with("제목", "채널", "자막", "youtube")

    def test_telegram_source_kind_passes_through_without_title(self):
        # given: 텔레그램 글은 video_title 없이(Phase 8 P7-4) source_kind="telegram"으로
        # 요청되고, generate_summary에도 그대로 전달돼야 한다.
        with patch("main.generate_summary") as mock_generate:
            mock_generate.return_value = SummaryResult(
                summary="요약 내용",
                key_points=[],
                mentioned_tickers=[],
                caveat="투자 권유 아님",
                model="gemini-3.5-flash-lite",
                input_tokens=10,
                output_tokens=5,
            )

            response = client.post(
                "/summarize",
                json={
                    "channel_name": "채널",
                    "transcript_content": "게시글 본문",
                    "source_kind": "telegram",
                },
            )

            assert response.status_code == 200
            mock_generate.assert_called_once_with(None, "채널", "게시글 본문", "telegram")

    def test_gemini_rate_limit_maps_to_429_not_500(self):
        # given: Gemini 무료 티어 분당 요청 한도(RESOURCE_EXHAUSTED) - Spring
        # 쪽(PythonEngineClient)이 이 상황만 구분해 재시도할 수 있도록 그 외
        # 예외(500)와 다르게 429로 내려가야 한다.
        from google.genai.errors import ClientError

        with patch("main.generate_summary") as mock_generate:
            mock_generate.side_effect = ClientError(429, {"error": {"message": "RESOURCE_EXHAUSTED"}})

            response = client.post(
                "/summarize",
                json={
                    "video_title": "제목",
                    "channel_name": "채널",
                    "transcript_content": "자막",
                },
            )

            assert response.status_code == 429

    def test_other_gemini_client_error_still_maps_to_500(self):
        # given: 429가 아닌 다른 4xx(예: 잘못된 요청)는 재시도 대상이 아니므로
        # 기존과 동일하게 처리되지 않은 예외로 그대로 올라간다(다른 라우트의
        # 미처리 예외와 동일한 기본 동작 - 운영 환경에서는 500으로 응답됨).
        # raise_server_exceptions=False가 아니면 TestClient가 예외를 그대로
        # 재전파하므로, 별도 클라이언트로 응답 객체를 받아 상태코드를 확인한다.
        from google.genai.errors import ClientError

        no_raise_client = TestClient(app, raise_server_exceptions=False)
        with patch("main.generate_summary") as mock_generate:
            mock_generate.side_effect = ClientError(400, {"error": {"message": "INVALID_ARGUMENT"}})

            response = no_raise_client.post(
                "/summarize",
                json={
                    "video_title": "제목",
                    "channel_name": "채널",
                    "transcript_content": "자막",
                },
            )

            assert response.status_code == 500

    @pytest.mark.parametrize(("gemini_status", "expected"), [(503, 503), (500, 500)])
    def test_only_gemini_overload_maps_to_503(self, gemini_status, expected):
        # 과부하(503)만 일시 오류로 구분한다. 500은 입력 때문일 수도 있어 기존처럼 실패로 센다.
        from google.genai.errors import ServerError

        no_raise_client = TestClient(app, raise_server_exceptions=False)
        with patch("main.generate_summary") as mock_generate:
            mock_generate.side_effect = ServerError(gemini_status, {"error": {"message": "x"}})

            response = no_raise_client.post(
                "/summarize",
                json={"video_title": "제목", "channel_name": "채널", "transcript_content": "자막"},
            )

            assert response.status_code == expected


class TestCalculateFlowScoreSeries:
    @staticmethod
    def _days(count: int, net: float | None = 100.0) -> list[dict]:
        start = date(2025, 1, 1)
        return [
            {
                "date": (start + timedelta(days=i)).isoformat(),
                "volume": 1000.0,
                "foreign_net": net,
                "institution_net": net,
                "pension_net": net,
                "trust_net": net,
            }
            for i in range(count)
        ]

    def test_returns_series_with_five_candidates(self):
        body = {"stocks": [{"stock_code": "005930", "days": self._days(120)}]}

        response = client.post("/calculate/flow-score/series", json=body)

        assert response.status_code == 200
        stock = response.json()["scores"][0]
        assert stock["stock_code"] == "005930"
        assert len(stock["daily_scores"]) == 120
        last = stock["daily_scores"][-1]
        assert set(last) == {"date", "smart_money", "foreign", "institution", "pension_fund", "investment_trust"}
        assert all(0 <= last[name] <= 100 for name in last if name != "date")

    def test_warmup_shorter_than_79_days_is_all_null(self):
        body = {"stocks": [{"stock_code": "005930", "days": self._days(78)}]}

        response = client.post("/calculate/flow-score/series", json=body)

        daily = response.json()["scores"][0]["daily_scores"]
        assert len(daily) == 78
        assert all(row[name] is None for row in daily for name in row if name != "date")

    def test_missing_net_becomes_null_not_nan(self):
        # 기관 세부(연기금·투신)가 전부 비어 있는 종목: 해당 후보만 null, 나머지는 값이 있다
        days = self._days(120)
        for day in days:
            day["pension_net"] = None
            day["trust_net"] = None
        body = {"stocks": [{"stock_code": "005930", "days": days}]}

        response = client.post("/calculate/flow-score/series", json=body)

        assert response.status_code == 200
        last = response.json()["scores"][0]["daily_scores"][-1]
        assert last["pension_fund"] is None
        assert last["investment_trust"] is None
        assert last["smart_money"] is not None

    def test_empty_days_returns_empty_series(self):
        body = {"stocks": [{"stock_code": "005930", "days": []}]}

        response = client.post("/calculate/flow-score/series", json=body)

        assert response.status_code == 200
        assert response.json()["scores"][0]["daily_scores"] == []
