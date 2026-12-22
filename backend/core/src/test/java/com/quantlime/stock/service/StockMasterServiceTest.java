package com.quantlime.stock.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.quantlime.stock.domain.ListingStatus;
import com.quantlime.stock.domain.MarketType;
import com.quantlime.stock.domain.Stock;
import com.quantlime.stock.implement.StockAppender;
import com.quantlime.stock.implement.StockReader;
import com.quantlime.stock.repository.StockRepository;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@Tag("unit")
@ExtendWith(MockitoExtension.class)
class StockMasterServiceTest {

    @Mock
    private StockRepository stockRepository;

    private StockMasterService stockMasterService;

    @BeforeEach
    void setUp() {
        stockMasterService = new StockMasterService(
            new StockReader(stockRepository), new StockAppender(stockRepository), null);
    }

    @Test
    @DisplayName("[신규 종목은 한글명을 포함해 그대로 등록한다]")
    void registerStock_newStock_savesWithKoreanName() {
        // given
        given(stockRepository.findByStockCode("AAPL")).willReturn(Optional.empty());
        given(stockRepository.save(org.mockito.ArgumentMatchers.any(Stock.class)))
            .willAnswer(invocation -> invocation.getArgument(0));

        // when
        Stock result = stockMasterService.registerStock(
            "AAPL", "APPLE INC", MarketType.NASDAQ, "720", "애플");

        // then
        ArgumentCaptor<Stock> captor = ArgumentCaptor.forClass(Stock.class);
        verify(stockRepository).save(captor.capture());
        assertThat(captor.getValue().getKoreanName()).isEqualTo("애플");
        assertThat(captor.getValue().getDisplayName()).isEqualTo("애플");
        assertThat(result.getDisplayName()).isEqualTo("애플");
    }

    @Test
    @DisplayName("[이미 등록된 종목은 한글명만 최신 값으로 백필하고 재저장하지 않는다]")
    void registerStock_existingStock_backfillsKoreanNameOnly() {
        // given: 이전 동기화에서 한글명 없이 등록됐던 종목
        Stock existing = Stock.of("AAPL", "APPLE INC", MarketType.NASDAQ, ListingStatus.LISTED, "720");
        given(stockRepository.findByStockCode("AAPL")).willReturn(Optional.of(existing));

        // when
        Stock result = stockMasterService.registerStock(
            "AAPL", "APPLE INC", MarketType.NASDAQ, "720", "애플");

        // then
        assertThat(result).isSameAs(existing);
        assertThat(result.getKoreanName()).isEqualTo("애플");
        verify(stockRepository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("[상장폐지로 찍힌 종목이 해외 마스터에 있으면 상장으로 되돌리고 빈 업종을 채운다]")
    void registerStock_delistedStock_restoresListingAndFillsSector() {
        // given: 2026-07 국내 동기화 버그로 업종 없이 상장폐지로 찍힌 종목
        Stock existing = Stock.of("NVDA", "NVIDIA CORP", MarketType.NASDAQ, ListingStatus.DELISTED, null);
        given(stockRepository.findByStockCode("NVDA")).willReturn(Optional.of(existing));

        // when
        stockMasterService.registerStock("NVDA", "NVIDIA CORP", MarketType.NASDAQ, "720", "엔비디아");

        // then
        assertThat(existing.getListingStatus()).isEqualTo(ListingStatus.LISTED);
        assertThat(existing.getSector()).isEqualTo("720");
    }

    @Test
    @DisplayName("[거래정지 상태와 이미 있는 업종은 덮어쓰지 않는다]")
    void registerStock_suspendedStock_keepsStatusAndSector() {
        // given
        Stock existing = Stock.of("ABC", "ABC INC", MarketType.NYSE, ListingStatus.SUSPENDED, "610");
        given(stockRepository.findByStockCode("ABC")).willReturn(Optional.of(existing));

        // when
        stockMasterService.registerStock("ABC", "ABC INC", MarketType.NYSE, "720", "에이비씨");

        // then
        assertThat(existing.getListingStatus()).isEqualTo(ListingStatus.SUSPENDED);
        assertThat(existing.getSector()).isEqualTo("610");
    }
}
