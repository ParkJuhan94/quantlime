"""QuantLime 퀀트 엔진 (FastAPI).

Spring 백엔드가 종목의 OHLCV 이력을 넘기면, 기술적 지표를 계산해 날짜별
추세추종/평균회귀 서브스코어 + 종합점수 + 등급 시계열을 반환한다.

AI 코멘트 생성(calculator/commentary.py)은 날짜별 스코어 이력 도입과 함께
당분간 호출하지 않는다(수천 종목×수백 일마다 LLM 호출은 비용/속도상
비합리적) - 재도입 여부는 별도 TODO(docs/ROADMAP.md 참고).
"""

from __future__ import annotations

import logging
import os

import pandas as pd
from dotenv import load_dotenv
from fastapi import FastAPI, HTTPException
from google.genai.errors import ClientError, ServerError
from prometheus_fastapi_instrumentator import Instrumentator
from youtube_transcript_api import RequestBlocked

from calculator.backtest import run_backtest
from calculator.cross_sectional import run_cross_sectional_backtest
from calculator.flow_score import FLOW_CANDIDATES, compute_flow_scores
from calculator.indicators import compute_all_indicators
from calculator.normalization import StockAxisScores, normalize_cross_section
from calculator.scorer import SCORE_VERSION, _classify_quadrant, compute_scores
from calculator.scorer_v4 import SCORE_VERSION_V4, compute_scores_v4
from schemas import (
    AxisBacktestResponse,
    BacktestRequest,
    BacktestResponse,
    BucketStatResponse,
    CandidateScoreSeriesResponse,
    CrossSectionalBacktestRequest,
    CrossSectionalBacktestResponse,
    CrossSectionNormalizedItem,
    CrossSectionNormalizeRequest,
    CrossSectionNormalizeResponse,
    DailyFlowScoreResponse,
    DailyScoreResponse,
    DivergenceResponse,
    FlowScoreBatchRequest,
    FlowScoreSeriesBatchResponse,
    HorizonStatResponse,
    ScoreBatchRequest,
    ScoreSeriesBatchResponse,
    StabilityStatResponse,
    StockFlowRequest,
    StockFlowScoreSeriesResponse,
    StockScoreRequest,
    StockScoreSeriesResponse,
    SummarizeRequest,
    SummarizeResponse,
    TickerMentionResponse,
    TranscribeRequest,
    TranscribeResponse,
)
from summary.generator import generate_summary
from transcript.fetcher import fetch_transcript

load_dotenv()

# 2026-09-27 - GEMINI_API_KEY 누락이 기동 시점엔 드러나지 않고 첫 /summarize
# 호출에서야 500으로 조용히 실패해, 몇 시간 뒤 CircuitBreaker가 열리고 나서야
# 알아채는 일이 실제로 있었다. 스코어/백테스트/자막 조회는 이 키와 무관하므로
# 기동 자체를 막지는 않고, 로그만 즉시 눈에 띄게 남긴다.
if not os.getenv("GEMINI_API_KEY"):
    logging.error(
        "[STARTUP] GEMINI_API_KEY가 설정되지 않았습니다 - quant-engine/.env를 확인할 것. "
        "/summarize 호출은 전부 500으로 실패한다(스코어/백테스트/자막 조회는 이 키와 무관해 영향 없음)."
    )

app = FastAPI(title="QuantLime Quant Engine", version="0.1.0")

# Prometheus가 스크랩할 /metrics를 노출한다(요청 수/지연을 자동 계측).
# Spring 쪽 Micrometer와 마찬가지로 멀티서비스 관측성 스택(Phase 1)의
# 일부 - quant-engine은 요청량이 적어(배치 호출 위주) 커스텀 지표보다는
# 기본 HTTP 계측만으로 충분하다고 판단해 최소 설정만 적용한다.
Instrumentator().instrument(app).expose(app)


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok"}


def _clean(value):
    """compute_scores가 채운 None이 DataFrame 왕복 중 pandas에 의해 NaN으로
    바뀌는 경우가 있어(특히 object dtype 컬럼도 예외 아님), pydantic
    직렬화 전에 다시 None으로 되돌린다 - NaN은 유효한 JSON이 아니다."""
    return None if pd.isna(value) else value


def _to_daily_score_response(row: dict) -> DailyScoreResponse:
    trend_score = _clean(row.get("trend_score"))
    mean_reversion_score = _clean(row.get("mean_reversion_score"))
    composite_score = _clean(row.get("composite_score"))
    divergence_flag = _clean(row.get("divergence_flag"))
    divergence = None
    if divergence_flag is not None:
        divergence = DivergenceResponse(flag=bool(divergence_flag), message=_clean(row.get("divergence_message")))
    return DailyScoreResponse(
        date=row["date"],
        close=float(row["close"]),
        trend_score=float(trend_score) if trend_score is not None else None,
        mean_reversion_score=float(mean_reversion_score) if mean_reversion_score is not None else None,
        composite_score=float(composite_score) if composite_score is not None else None,
        quadrant=_clean(row.get("quadrant")),
        grade=_clean(row.get("grade")),
        divergence=divergence,
        insufficient_data=bool(row.get("insufficient_data", False)),
    )


def _compute_score_series(stock: StockScoreRequest) -> list[DailyScoreResponse]:
    df = pd.DataFrame([item.model_dump() for item in stock.ohlcv]).sort_values("date").reset_index(drop=True)
    scores_df = compute_scores(compute_all_indicators(df))
    return [_to_daily_score_response(row) for row in scores_df.to_dict("records")]


@app.post("/calculate/score/series", response_model=ScoreSeriesBatchResponse)
def calculate_score_series(request: ScoreBatchRequest) -> ScoreSeriesBatchResponse:
    """종목별 OHLCV 전 구간을 한 번에 넣으면 날짜별 스코어 시계열을 통째로
    반환한다 - Spring이 "오늘자 갱신"과 "과거 결측일 백필"을 같은 호출로
    처리할 수 있게 한다(지표가 전부 과거방향 롤링 윈도우라 각 날짜 값이
    그 시점 기준으로 그대로 유효하므로, 날짜별로 반복 호출할 필요가 없다).
    """
    results = [
        StockScoreSeriesResponse(stock_code=stock.stock_code, daily_scores=_compute_score_series(stock))
        for stock in request.stocks
    ]
    return ScoreSeriesBatchResponse(scores=results)


def _compute_flow_score_series(stock: StockFlowRequest) -> list[DailyFlowScoreResponse]:
    df = pd.DataFrame([item.model_dump() for item in stock.days])
    if df.empty:
        return []
    # None이 섞인 컬럼이 object dtype으로 들어와도 NaN으로 통일해 롤링 계산이 결측을 인식하게 한다.
    for column in ("volume", "foreign_net", "institution_net", "pension_net", "trust_net"):
        df[column] = pd.to_numeric(df[column], errors="coerce")
    scores_df = compute_flow_scores(df)
    return [
        DailyFlowScoreResponse(
            date=row["date"],
            **{name: (None if pd.isna(row[name]) else float(row[name])) for name in FLOW_CANDIDATES},
        )
        for row in scores_df.to_dict("records")
    ]


@app.post("/calculate/flow-score/series", response_model=FlowScoreSeriesBatchResponse)
def calculate_flow_score_series(request: FlowScoreBatchRequest) -> FlowScoreSeriesBatchResponse:
    """종목별 일 수급 행을 넣으면 날짜별 수급 점수(후보 5개) 시계열을 돌려준다.

    표시 지표 전용이다(종합점수·등급·랭킹에는 연결하지 않는다 - 검증 게이트 미달,
    `docs/SCORING_DESIGN.md` "수급 점수 연구 v0"). 워밍업(79거래일) 미만이거나 윈도우
    안에 결측이 있는 날은 값이 null이다. 응답 이름은 `FLOW_CANDIDATES` 키와 같아야 한다.
    """
    results = [
        StockFlowScoreSeriesResponse(stock_code=stock.stock_code, daily_scores=_compute_flow_score_series(stock))
        for stock in request.stocks
    ]
    return FlowScoreSeriesBatchResponse(scores=results)


# v4 추세 축 후보별 저장 버전 - 채택되면 접두사 없는 버전으로 다시 쌓는다(calculator/scorer_v4.py 참고).
V4_CANDIDATES = {
    f"cand-{SCORE_VERSION_V4}-ma": "trend_ma",
    f"cand-{SCORE_VERSION_V4}-mix": "trend_mix",
}


def _v4_candidate_series(indicator_df: pd.DataFrame) -> list[CandidateScoreSeriesResponse]:
    """두 축이 모두 있는 날만 담는다 - 이력이 짧은 앞쪽 120거래일은 비교에 쓰지 않는다."""
    scores = compute_scores_v4(indicator_df)
    series = []
    for version, trend_column in V4_CANDIDATES.items():
        rows = scores.dropna(subset=[trend_column, "mean_reversion_score"])
        series.append(
            CandidateScoreSeriesResponse(
                score_version=version,
                daily_scores=[
                    _to_daily_score_response(
                        {
                            "date": row["date"],
                            "close": row["close"],
                            "trend_score": row[trend_column],
                            "mean_reversion_score": row["mean_reversion_score"],
                            "quadrant": _classify_quadrant(row[trend_column], row["mean_reversion_score"]),
                        }
                    )
                    for row in rows.to_dict("records")
                ],
            )
        )
    return series


@app.post("/backtest/score", response_model=BacktestResponse)
def backtest_score(request: BacktestRequest) -> BacktestResponse:
    stock_df = pd.DataFrame([item.model_dump() for item in request.ohlcv]).sort_values("date").reset_index(drop=True)
    benchmark_df = (
        pd.DataFrame([item.model_dump() for item in request.benchmark_ohlcv]).sort_values("date").reset_index(drop=True)
    )

    indicator_df = compute_all_indicators(stock_df)
    scores_df = compute_scores(indicator_df)
    axis_results = run_backtest(scores_df, benchmark_df)

    return BacktestResponse(
        stock_code=request.stock_code,
        score_version=SCORE_VERSION,
        sample_days=len(scores_df),
        daily_scores=[_to_daily_score_response(row) for row in scores_df.to_dict("records")],
        candidates=_v4_candidate_series(indicator_df),
        axes=[
            AxisBacktestResponse(
                axis=axis_result.axis,
                horizons=[
                    HorizonStatResponse(
                        horizon=h.horizon,
                        rank_ic=h.rank_ic,
                        rank_ic_ci_low=h.rank_ic_ci_low,
                        rank_ic_ci_high=h.rank_ic_ci_high,
                        sample_size=h.sample_size,
                        buckets=[BucketStatResponse(**vars(b)) for b in h.buckets],
                    )
                    for h in axis_result.horizons
                ],
                stability=StabilityStatResponse(
                    score_autocorrelation=axis_result.stability.score_autocorrelation,
                    grade_flip_rate=axis_result.stability.grade_flip_rate,
                ),
            )
            for axis_result in axis_results
        ],
    )


@app.post("/backtest/cross-sectional", response_model=CrossSectionalBacktestResponse)
def backtest_cross_sectional(request: CrossSectionalBacktestRequest) -> CrossSectionalBacktestResponse:
    """여러 종목의 (이미 계산된) 일별 스코어를 한 번에 받아 (축, horizon)
    하나에 대한 횡단면 Rank IC를 계산한다 - `/backtest/score`(종목별 시계열
    IC)와 답하는 질문이 다르다(calculator/cross_sectional.py 모듈 docstring
    참고). 지표/스코어를 다시 계산하지 않으므로 OHLCV가 아니라 스코어
    시계열 자체를 받는다. 호출당 (축, horizon) 하나로 좁힌 이유는
    CrossSectionalBacktestRequest 문서 참고.
    """
    stocks = [
        (
            stock.stock_code,
            pd.DataFrame([item.model_dump() for item in stock.daily_scores]).sort_values("date").reset_index(drop=True),
        )
        for stock in request.stocks
    ]
    benchmark_df = (
        pd.DataFrame([item.model_dump() for item in request.benchmark_ohlcv]).sort_values("date").reset_index(drop=True)
    )

    stat = run_cross_sectional_backtest(
        stocks,
        benchmark_df,
        request.axis,
        request.horizon,
        null_test=request.null_test,
        null_repeats=request.null_repeats,
    )

    return CrossSectionalBacktestResponse(
        market=request.market,
        score_version=request.score_version,
        stock_count=len(request.stocks),
        axis=request.axis,
        horizon=stat.horizon,
        mean_ic=stat.mean_ic,
        ic_ci_low=stat.ic_ci_low,
        ic_ci_high=stat.ic_ci_high,
        n_dates=stat.n_dates,
        n_observations=stat.n_observations,
        buckets=[BucketStatResponse(**vars(b)) for b in stat.buckets],
        null_mean=stat.null_mean,
        null_std=stat.null_std,
        null_p2_5=stat.null_p2_5,
        null_p97_5=stat.null_p97_5,
    )


@app.post("/normalize/cross-section", response_model=CrossSectionNormalizeResponse)
def normalize_cross_section_endpoint(
    request: CrossSectionNormalizeRequest,
) -> CrossSectionNormalizeResponse:
    """같은 날짜·같은 모집단(국내 또는 해외) 안에서 절대 서브스코어를
    백분위로 바꾼다. OHLCV는 받지 않는다 - 이미 계산·저장된 절대 점수만
    받으면 되므로 전종목 페이로드가 가볍다(calculator/normalization.py
    모듈 docstring 참고). 날짜/모집단을 나누는 책임은 호출자(Spring)에
    있다 - 이 엔드포인트는 받은 리스트 하나를 그대로 한 모집단으로 취급한다.
    """
    result = normalize_cross_section(
        [
            StockAxisScores(
                stock_code=item.stock_code,
                trend_score=item.trend_score,
                mean_reversion_score=item.mean_reversion_score,
            )
            for item in request.items
        ]
    )
    return CrossSectionNormalizeResponse(
        as_of=request.as_of,
        peer_group=request.peer_group,
        min_sample_met=result.min_sample_met,
        items=[
            CrossSectionNormalizedItem(
                stock_code=item.stock_code,
                trend_percentile=item.trend_percentile,
                mean_reversion_percentile=item.mean_reversion_percentile,
                composite_percentile=item.composite_percentile,
            )
            for item in result.items
        ],
    )


@app.post("/transcribe", response_model=TranscribeResponse)
def transcribe(request: TranscribeRequest) -> TranscribeResponse:
    """자막이 아예 없는 영상은 정상적인 비즈니스 결과이므로 200 +
    available=false로 응답한다(§6 현재가 API의 "404 아니라 200+null"
    컨벤션과 동일). 유튜브가 이 IP를 막은 경우(RequestBlocked, IpBlocked 포함)는
    429로 구분한다 - 500으로 뭉뚱그리면 Spring이 일시 장애로 보고 재시도해
    차단된 IP로 요청을 더 보내게 된다. 그 외 예외는 그대로 올라가 500이 되고
    Spring 쪽에서 재시도 대상으로 처리한다."""
    try:
        result = fetch_transcript(request.video_id)
    except RequestBlocked as e:
        raise HTTPException(status_code=429, detail="YouTube blocked transcript requests from this IP") from e
    return TranscribeResponse(**vars(result))


@app.post("/summarize", response_model=SummarizeResponse)
def summarize(request: SummarizeRequest) -> SummarizeResponse:
    """API 키 미설정이나 호출 실패는 여기서 폴백하지 않고 그대로 예외를
    올려 500으로 응답한다 - Summary.model에 "어떤 모델이 분석했는지"가
    영속화되므로, 가짜 폴백 문구를 진짜 분석 결과처럼 저장하면 안 된다
    (summary/generator.py 모듈 docstring 참고).

    다만 Gemini 무료 티어 분당 요청 한도(429 RESOURCE_EXHAUSTED)는 예외적으로
    구분해서 429로 응답한다 - 그 외 예외와 뭉뚱그려 500으로 내려가면 Spring
    쪽(PythonEngineClient)이 재시도해도 되는 일시적 상황인지 구분할 수 없어
    매번 즉시 실패 처리된다(2026-08-09, 신규 채널 백로그 재처리 중 실제 발견).
    Gemini 과부하(503 UNAVAILABLE)도 같은 이유로 503으로 구분한다 - 영상 탓이 아닌데
    실패로 세면 몇 분 이어진 과부하만으로 재시도 대상에서 빠진다(2026-12-23 운영 2건)."""
    try:
        result = generate_summary(
            request.video_title, request.channel_name, request.transcript_content, request.source_kind
        )
    except ClientError as e:
        if e.code == 429:
            raise HTTPException(status_code=429, detail="Gemini API rate limit exceeded") from e
        raise
    except ServerError as e:
        if e.code == 503:
            raise HTTPException(status_code=503, detail="Gemini model is overloaded") from e
        raise
    return SummarizeResponse(
        summary=result.summary,
        key_points=result.key_points,
        macro_points=result.macro_points,
        mentioned_tickers=[
            TickerMentionResponse(
                ticker_code=t.ticker_code, ticker_name=t.ticker_name, stance=t.stance, confidence=t.confidence
            )
            for t in result.mentioned_tickers
        ],
        caveat=result.caveat,
        model=result.model,
        input_tokens=result.input_tokens,
        output_tokens=result.output_tokens,
    )
