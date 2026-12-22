package com.quantlime.score.implement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import com.quantlime.score.domain.Score;
import com.quantlime.score.repository.ScoreRepository;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class ScoreReaderTest {

    @Mock
    private ScoreRepository scoreRepository;

    @InjectMocks
    private ScoreReader scoreReader;

    @Test
    @DisplayName("[최근 스코어는 최신부터 개수만큼 읽어 산출일 오름차순으로 돌려준다]")
    void findRecentScores_returnsAscending() {
        // given
        LocalDate day = LocalDate.of(2026, 7, 18);
        given(scoreRepository.findByStockCodeOrderByScoreDateDesc("005930", Limit.of(2)))
            .willReturn(List.of(score(day), score(day.minusDays(1))));

        // when
        List<Score> result = scoreReader.findRecentScores("005930", 2);

        // then
        assertThat(result).extracting(Score::getScoreDate).containsExactly(day.minusDays(1), day);
    }

    private Score score(LocalDate scoreDate) {
        return Score.of("005930", scoreDate, 60.0, 40.0, 50.0, null, null, null, false);
    }
}
