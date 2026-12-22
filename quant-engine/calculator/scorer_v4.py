"""스코어링 v4 후보 공식 - 주간 백테스트가 `cand-` 버전으로 저장만 하고, 화면·랭킹·알림에는 쓰지 않는다.

v3의 추세추종 축(5·10·20일선 + MACD)은 평균회귀 축(RSI + 볼린저 %B)과 같은 단기
움직임을 반대로 읽어, 두 축이 거의 부호만 다른 값이 된다(2026-12-22 실측 - 상관
국내 -0.82, 해외 -0.89). v4는 추세 축을 장기 추세로 다시 정의해 두 축이 서로 다른
것을 말하게 한다. 수익률 개선은 목표가 아니다(확인된 근거가 없다).

추세 축 후보가 둘이고, 어느 쪽을 쓸지는 앞으로 쌓일 데이터로 정한다.

- trend_ma: 60일선과 120일선의 간격
- trend_mix: trend_ma와 최근 20일을 뺀 100일 모멘텀의 평균

**이 파일의 공식과 상수는 판정이 끝날 때까지 바꾸지 말 것.** 머지한 날 이후의
데이터로 검증하려고 미리 고정해 둔 것이라, 결과를 보고 고치면 검증이 무의미해진다.
고쳐야 하면 버전을 올리고 관찰 기간을 처음부터 다시 센다. 판정 기준은
quant-engine/docs/SCORING_V4_DESIGN.md 6절(로컬 문서) 참고.
"""

from __future__ import annotations

import numpy as np
import pandas as pd

from calculator.scorer import (
    _apply_volume_multiplier,
    _average_available,
    _bb_score,
    _rsi_score,
    _volume_multiplier,
)

SCORE_VERSION_V4 = "v4.0"

VOLATILITY_WINDOW = 60
# 일간 변동성 하한. SPAC처럼 가격이 거의 움직이지 않는 종목은 미세한 상승만으로
# 추세 점수가 100에 붙는다(v3의 MACD_MIN_RELATIVE_STD와 같은 이유, 2026-12-23
# 실측 - 해외 유동성 통과 3,732종목 중 40종목이 하한 아래, 국내는 0종목).
MIN_DAILY_VOLATILITY = 0.005
MOMENTUM_SKIP_DAYS = 20  # 이 구간은 평균회귀 축이 이미 본다
MOMENTUM_LOOKBACK_DAYS = 120

MA_GAP_SCALE_DAYS = 60
MOMENTUM_SCALE_DAYS = MOMENTUM_LOOKBACK_DAYS - MOMENTUM_SKIP_DAYS


def _squash(change: pd.Series, daily_volatility: pd.Series, days: int) -> pd.Series:
    """변화율을 그 기간에 우연히 나올 법한 크기로 나눠 0~100(중심 50)으로 옮긴다."""
    return 50.0 + 50.0 * np.tanh(change / (daily_volatility * np.sqrt(days)))


def compute_scores_v4(indicator_df: pd.DataFrame) -> pd.DataFrame:
    """indicators.compute_all_indicators() 결과(날짜 오름차순)를 받아 날짜별 v4 점수를 낸다.

    v3와 달리 하락추세 게이트가 없다 - 장기 하락추세는 새 추세 축이 직접 나타낸다.
    거래량 배율은 v3와 같다. 이력이 짧아(121거래일 미만) 계산할 수 없는 값은 NaN이다.
    """
    close = indicator_df["close"]
    # 상장 초기 거래정지 등으로 섞인 0원 종가는 수익률을 inf로 만든다
    daily_return = close.where(close > 0).pct_change(fill_method=None)
    volatility = daily_return.rolling(VOLATILITY_WINDOW, min_periods=VOLATILITY_WINDOW).std()
    volatility = volatility.clip(lower=MIN_DAILY_VOLATILITY)

    ma_gap = indicator_df["ma_60"] / indicator_df["ma_120"] - 1.0
    momentum = close.shift(MOMENTUM_SKIP_DAYS) / close.shift(MOMENTUM_LOOKBACK_DAYS) - 1.0
    ma_score = _squash(ma_gap, volatility, MA_GAP_SCALE_DAYS)
    momentum_score = _squash(momentum, volatility, MOMENTUM_SCALE_DAYS)
    # 두 후보를 같은 표본에서 비교하도록, 모멘텀이 없는 날은 trend_ma도 비운다
    trend_ma = ma_score.where(momentum_score.notna())
    trend_mix = (ma_score + momentum_score) / 2.0

    mean_reversion = pd.Series(
        [
            _average_available([_rsi_score(rsi), _bb_score(percent_b)])
            for rsi, percent_b in zip(indicator_df["rsi"], indicator_df["bollinger_percent_b"], strict=True)
        ],
        index=indicator_df.index,
        dtype=float,
    )

    multipliers = [_volume_multiplier(ratio) for ratio in indicator_df["volume_ratio"]]

    def _amplify(scores: pd.Series) -> list[float | None]:
        return [_apply_volume_multiplier(s, m) for s, m in zip(scores, multipliers, strict=True)]

    return pd.DataFrame(
        {
            "date": indicator_df["date"],
            "close": close,
            "trend_ma": _amplify(trend_ma),
            "trend_mix": _amplify(trend_mix),
            "mean_reversion_score": _amplify(mean_reversion),
        }
    )
