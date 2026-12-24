from types import SimpleNamespace
from unittest.mock import MagicMock, patch

import pytest

import summary.generator as generator_module
from summary.generator import _SummarySchema, _TickerMentionSchema, chunk_text, generate_summary


@pytest.fixture(autouse=True)
def _reset_client_cache():
    # generator._client/_client_initialized는 commentary.py와 동일한 지연
    # 초기화 캐시 패턴이라, 테스트마다 초기화하지 않으면 이전 테스트의
    # mock 클라이언트가 다음 테스트에도 그대로 남는다.
    generator_module._client = None
    generator_module._client_initialized = False
    yield
    generator_module._client = None
    generator_module._client_initialized = False


def _fake_response(parsed, prompt_tokens: int = 100, candidates_tokens: int = 50):
    return SimpleNamespace(
        parsed=parsed,
        text=None,
        usage_metadata=SimpleNamespace(prompt_token_count=prompt_tokens, candidates_token_count=candidates_tokens),
    )


class TestGenerateSummary:
    def test_raises_when_api_key_missing(self, monkeypatch):
        monkeypatch.delenv("GEMINI_API_KEY", raising=False)

        with pytest.raises(RuntimeError):
            generate_summary("채널명", "본문")

    def test_returns_parsed_result_when_available(self, monkeypatch):
        monkeypatch.setenv("GEMINI_API_KEY", "test-key")
        parsed = _SummarySchema(
            summary="요약 내용입니다.",
            key_points=["포인트1", "포인트2"],
            macro_points=["연준 9월 추가 인하 시사"],
            mentioned_tickers=[
                _TickerMentionSchema(ticker_code="005930", ticker_name="삼성전자", stance="BULLISH", confidence=0.8)
            ],
        )
        mock_client = MagicMock()
        mock_client.models.generate_content.return_value = _fake_response(parsed)

        with patch("summary.generator.genai.Client", return_value=mock_client):
            result = generate_summary("채널명", "짧은 본문")

        assert result.summary == "요약 내용입니다."
        assert result.key_points == ["포인트1", "포인트2"]
        assert result.macro_points == ["연준 9월 추가 인하 시사"]
        assert len(result.mentioned_tickers) == 1
        assert result.mentioned_tickers[0].ticker_code == "005930"
        assert result.mentioned_tickers[0].confidence == 0.8
        assert result.model == "gemini-3.5-flash-lite"
        assert result.input_tokens == 100
        assert result.output_tokens == 50

    def test_macro_points_defaults_to_empty_when_not_provided(self, monkeypatch):
        # given: macro_points는 default_factory=list라 스키마에 명시하지 않아도
        # 생성이 깨지지 않고, 종목 특정 없이 시황만 다루는 글이 아니면 빈 배열이어야 함
        monkeypatch.setenv("GEMINI_API_KEY", "test-key")
        parsed = _SummarySchema(summary="요약", key_points=[], mentioned_tickers=[])
        mock_client = MagicMock()
        mock_client.models.generate_content.return_value = _fake_response(parsed)

        with patch("summary.generator.genai.Client", return_value=mock_client):
            result = generate_summary("채널", "본문")

        assert result.macro_points == []

    def test_caveat_is_always_the_fixed_string_not_llm_generated(self, monkeypatch):
        # given: caveat 필드 자체가 더 이상 LLM 출력 스키마에 없음(2026-07-30 결정 -
        # 컴플라이언스 문구가 호출마다 미묘하게 달라지는 걸 막기 위해 고정 문자열로 통일)
        monkeypatch.setenv("GEMINI_API_KEY", "test-key")
        parsed = _SummarySchema(summary="요약", key_points=[], mentioned_tickers=[])
        mock_client = MagicMock()
        mock_client.models.generate_content.return_value = _fake_response(parsed)

        with patch("summary.generator.genai.Client", return_value=mock_client):
            result = generate_summary("채널", "본문")

        assert result.caveat == generator_module._FIXED_CAVEAT
        assert "투자 권유" in result.caveat

    def test_ticker_schema_enforces_max_count_at_schema_level(self):
        # given/when: Pydantic이 만드는 JSON 스키마에 maxItems가 실제로 박히는지 확인
        # (라이브 테스트로 Gemini가 이 제약을 실제로 지키는 것까지 확인했음 - 여기서는
        # 스키마 생성 자체가 깨지지 않는지만 회귀 검증)
        schema = _SummarySchema.model_json_schema()

        # then
        assert schema["properties"]["mentioned_tickers"]["maxItems"] == generator_module._MAX_TAGGED_TICKERS
        assert schema["properties"]["macro_points"]["maxItems"] == generator_module._MAX_MACRO_POINTS

    def test_returns_empty_tickers_when_none_mentioned(self, monkeypatch):
        monkeypatch.setenv("GEMINI_API_KEY", "test-key")
        parsed = _SummarySchema(summary="요약", key_points=[], mentioned_tickers=[])
        mock_client = MagicMock()
        mock_client.models.generate_content.return_value = _fake_response(parsed)

        with patch("summary.generator.genai.Client", return_value=mock_client):
            result = generate_summary("채널", "본문")

        assert result.mentioned_tickers == []

    def test_raises_when_response_not_parseable(self, monkeypatch):
        # given: 스키마 강제에도 불구하고 parsed가 비는 비정상 상황(라이브러리 문서상
        # 발생 가능하다고 명시된 엣지케이스)
        monkeypatch.setenv("GEMINI_API_KEY", "test-key")
        mock_client = MagicMock()
        mock_client.models.generate_content.return_value = _fake_response(None)

        with patch("summary.generator.genai.Client", return_value=mock_client):
            with pytest.raises(ValueError):
                generate_summary("채널", "본문")

    def test_prompt_asks_for_one_digest_of_the_whole_day(self, monkeypatch):
        # given: 하루치 글을 이어붙여 보내므로 "종합해 요약하라"는 지시가 들어가야 한다
        monkeypatch.setenv("GEMINI_API_KEY", "test-key")
        parsed = _SummarySchema(summary="요약", key_points=[], mentioned_tickers=[])
        mock_client = MagicMock()
        mock_client.models.generate_content.return_value = _fake_response(parsed)

        with patch("summary.generator.genai.Client", return_value=mock_client):
            generate_summary("채널", "게시글1\n\n---\n\n게시글2")

        prompt = mock_client.models.generate_content.call_args.kwargs["contents"]
        assert "하루 동안 있었던 일을 하나의 흐름으로 종합해 요약" in prompt
        assert "본문:\n게시글1\n\n---\n\n게시글2" in prompt

    def test_long_content_uses_map_reduce_and_accumulates_tokens(self, monkeypatch):
        # given: 임계값(5만자)을 넘는 긴 글 - 청크 요약 호출 여러 번(response_schema
        # 없이 plain text) + 최종 구조화 호출 1번. 청크 수는 chunk_text의 슬라이딩
        # 윈도우 계산에 의존하므로 정확한 횟수를 하드코딩하지 않고, config에
        # response_schema가 있는지로 "최종 호출"과 "청크 요약 호출"을 구분한다.
        monkeypatch.setenv("GEMINI_API_KEY", "test-key")
        long_content = "가" * 60_000
        final_parsed = _SummarySchema(summary="긴 글 요약", key_points=[], mentioned_tickers=[])

        call_count = {"chunk": 0}

        def fake_generate_content(*, model, contents, config):
            if config.response_schema is None:
                call_count["chunk"] += 1
                return SimpleNamespace(
                    parsed=None,
                    text="- 불릿 요약",
                    usage_metadata=SimpleNamespace(prompt_token_count=1000, candidates_token_count=100),
                )
            return _fake_response(final_parsed, prompt_tokens=2000, candidates_tokens=200)

        mock_client = MagicMock()
        mock_client.models.generate_content.side_effect = fake_generate_content

        with patch("summary.generator.genai.Client", return_value=mock_client):
            result = generate_summary("채널", long_content)

        assert result.summary == "긴 글 요약"
        assert call_count["chunk"] > 1
        assert result.input_tokens == 1000 * call_count["chunk"] + 2000
        assert result.output_tokens == 100 * call_count["chunk"] + 200


class TestChunkText:
    def test_returns_single_chunk_when_under_limit(self):
        assert chunk_text("짧은 텍스트", max_chars=100, overlap_chars=20) == ["짧은 텍스트"]

    def test_returns_empty_list_for_empty_content(self):
        assert chunk_text("", max_chars=100, overlap_chars=20) == []

    def test_splits_into_overlapping_windows_when_over_limit(self):
        content = "가" * 250
        chunks = chunk_text(content, max_chars=100, overlap_chars=20)

        assert len(chunks) > 1
        assert all(len(c) <= 100 for c in chunks)
        # 마지막 청크를 제외한 나머지 사이에는 overlap_chars만큼 겹치는 구간이 있어야 함
        assert chunks[0][-20:] == chunks[1][:20]

    def test_reconstructs_exact_original_when_overlap_removed(self):
        # 각 청크에서 overlap 구간을 제거하고 이어붙이면 원본과 정확히 일치해야 한다
        # (경계에서 글자가 유실되거나 중복 없이 전체를 커버하는지 검증)
        content = "".join(str(i % 10) for i in range(500))
        max_chars, overlap_chars = 120, 30
        chunks = chunk_text(content, max_chars=max_chars, overlap_chars=overlap_chars)

        reconstructed = chunks[0]
        for chunk in chunks[1:]:
            reconstructed += chunk[overlap_chars:]
        assert reconstructed == content

    def test_rejects_max_chars_not_greater_than_overlap(self):
        with pytest.raises(ValueError):
            chunk_text("아무 내용", max_chars=50, overlap_chars=50)
