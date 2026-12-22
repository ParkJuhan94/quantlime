import numpy as np
import pandas as pd
import pytest

from calculator.indicators import compute_all_indicators
from calculator.scorer_v4 import compute_scores_v4


def _scores(close: np.ndarray, volume: np.ndarray | None = None) -> pd.DataFrame:
    n = len(close)
    df = pd.DataFrame(
        {
            "date": pd.date_range("2025-01-01", periods=n, freq="B").strftime("%Y-%m-%d"),
            "open": close,
            "high": close,
            "low": close,
            "close": close,
            "volume": np.full(n, 1000.0) if volume is None else volume,
        }
    )
    return compute_scores_v4(compute_all_indicators(df))


def _trending(drift: float, n: int = 200, noise: float = 0.01) -> np.ndarray:
    # 등락을 번갈아 줘 변동성은 일정하고 방향만 다른 가격을 만든다
    returns = drift + noise * np.where(np.arange(n) % 2 == 0, 1.0, -1.0)
    return 10_000.0 * np.cumprod(1.0 + returns)


class TestTrend:
    def test_uptrend_above_50_downtrend_below_50(self):
        up = _scores(_trending(0.003)).iloc[-1]
        down = _scores(_trending(-0.003)).iloc[-1]
        for column in ("trend_ma", "trend_mix"):
            assert up[column] > 60
            assert down[column] < 40

    def test_scale_invariant(self):
        close = _trending(0.002)
        a, b = _scores(close), _scores(close * 0.01)
        pd.testing.assert_series_equal(a["trend_mix"], b["trend_mix"])

    def test_recent_pullback_does_not_flip_trend(self):
        """v3와 다른 핵심 - 장기 상승 중의 단기 급락은 추세가 아니라 평균회귀 축에 나타난다."""
        close = _trending(0.003)
        close[-5:] = close[-6] * np.array([0.98, 0.96, 0.94, 0.92, 0.90])
        last = _scores(close).iloc[-1]
        assert last["trend_ma"] > 50
        assert last["trend_mix"] > 50
        assert last["mean_reversion_score"] > 80

    def test_low_volatility_stock_is_not_saturated(self):
        """거의 움직이지 않는 종목(SPAC)이 미세한 상승만으로 100점이 되지 않는다."""
        last = _scores(_trending(0.0001, noise=0.0002)).iloc[-1]
        assert 50 < last["trend_ma"] < 70
        assert 50 < last["trend_mix"] < 70


class TestAvailability:
    def test_trend_starts_at_121st_day_for_both_candidates(self):
        scores = _scores(_trending(0.001, n=125))
        for column in ("trend_ma", "trend_mix"):
            assert scores[column].iloc[:120].isna().all()
            assert scores[column].iloc[120:].notna().all()

    def test_empty_history(self):
        assert _scores(np.array([], dtype=float)).empty

    def test_uses_no_future_data(self):
        """뒤쪽 가격이 바뀌어도 그 전날까지의 점수는 그대로다(look-ahead 없음)."""
        rng = np.random.default_rng(7)
        close = 10_000.0 * np.cumprod(1.0 + rng.normal(0.0005, 0.02, size=220))
        volume = rng.uniform(500, 3000, size=220)
        changed_close, changed_volume = close.copy(), volume.copy()
        changed_close[180:] *= 1.5
        changed_volume[180:] *= 3
        columns = ["trend_ma", "trend_mix", "mean_reversion_score"]
        pd.testing.assert_frame_equal(
            _scores(close, volume)[columns].iloc[:180], _scores(changed_close, changed_volume)[columns].iloc[:180]
        )


@pytest.mark.parametrize("last_volume", [100.0, 5000.0])
def test_volume_multiplier_never_changes_side_of_50(last_volume):
    """배율은 50에서 떨어진 거리만 바꾸므로 사분면에는 영향이 없다."""
    close = _trending(0.002)
    volume = np.full(len(close), 1000.0)
    base = _scores(close, volume).iloc[-1]
    volume[-1] = last_volume
    changed = _scores(close, volume).iloc[-1]
    for column in ("trend_ma", "trend_mix", "mean_reversion_score"):
        assert (changed[column] > 50) == (base[column] > 50)
        assert changed[column] != base[column]
