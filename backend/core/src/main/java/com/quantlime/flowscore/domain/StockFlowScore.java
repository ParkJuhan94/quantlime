package com.quantlime.flowscore.domain;

import static lombok.AccessLevel.PROTECTED;

import com.quantlime.common.domain.TimeBaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.LocalDate;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.util.Assert;

/**
 * 국내 종목의 일별 수급 점수(0~100) - 외국인·기관 순매수의 강도와 지속성을 합친 표시 지표다. 종합점수·등급·랭킹에는 연결하지
 * 않는다(검증 게이트 미달, 이후 수익률과 약한 역관계 - quant-engine {@code docs/SCORING_DESIGN.md} "수급 점수 연구 v0").
 * 후보 5개는 계산 윈도우 안에 결측이 있으면 각각 null이다(예: 연기금·투신은 기관 세부가 없는 날이 윈도우에 끼면 null).
 *
 * <p>컬럼명에 {@code foreign}을 쓰지 않는 이유: MySQL 예약어다.
 */
@Entity
@Table(name = "stock_flow_score",
    uniqueConstraints = @UniqueConstraint(
        name = "uk_stock_flow_score_stock_date",
        columnNames = {"stock_code", "trade_date"}
    )
)
@Getter
@NoArgsConstructor(access = PROTECTED)
public class StockFlowScore extends TimeBaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "stock_flow_score_id")
    private Long id;

    @Column(name = "stock_code", nullable = false, length = 10)
    private String stockCode;

    @Column(name = "trade_date", nullable = false)
    private LocalDate tradeDate;

    @Nullable
    @Column(name = "smart_money_score")
    private Double smartMoney;

    @Nullable
    @Column(name = "foreign_score")
    private Double foreignInvestor;

    @Nullable
    @Column(name = "institution_score")
    private Double institution;

    @Nullable
    @Column(name = "pension_fund_score")
    private Double pensionFund;

    @Nullable
    @Column(name = "investment_trust_score")
    private Double investmentTrust;

    @Builder
    private StockFlowScore(String stockCode, LocalDate tradeDate, @Nullable Double smartMoney,
                           @Nullable Double foreignInvestor, @Nullable Double institution,
                           @Nullable Double pensionFund, @Nullable Double investmentTrust) {
        Assert.hasText(stockCode, "종목 코드는 필수입니다.");
        Assert.notNull(tradeDate, "거래일은 필수입니다.");
        this.stockCode = stockCode;
        this.tradeDate = tradeDate;
        this.smartMoney = smartMoney;
        this.foreignInvestor = foreignInvestor;
        this.institution = institution;
        this.pensionFund = pensionFund;
        this.investmentTrust = investmentTrust;
    }

    public static StockFlowScore of(String stockCode, LocalDate tradeDate, @Nullable Double smartMoney,
                                    @Nullable Double foreignInvestor, @Nullable Double institution,
                                    @Nullable Double pensionFund, @Nullable Double investmentTrust) {
        return StockFlowScore.builder()
            .stockCode(stockCode)
            .tradeDate(tradeDate)
            .smartMoney(smartMoney)
            .foreignInvestor(foreignInvestor)
            .institution(institution)
            .pensionFund(pensionFund)
            .investmentTrust(investmentTrust)
            .build();
    }

    /** 수급 확정치가 바뀌어 재계산됐을 때 기존 행을 덮어쓴다 - 정체성 필드(stockCode/tradeDate)는 바뀌지 않는다. */
    public void updateFrom(@Nullable Double smartMoney, @Nullable Double foreignInvestor,
                           @Nullable Double institution, @Nullable Double pensionFund,
                           @Nullable Double investmentTrust) {
        this.smartMoney = smartMoney;
        this.foreignInvestor = foreignInvestor;
        this.institution = institution;
        this.pensionFund = pensionFund;
        this.investmentTrust = investmentTrust;
    }

    /** 후보 5개가 전부 null이면(워밍업 구간 등) 저장할 값이 없다. */
    public static boolean hasNoValue(@Nullable Double smartMoney, @Nullable Double foreignInvestor,
                                     @Nullable Double institution, @Nullable Double pensionFund,
                                     @Nullable Double investmentTrust) {
        return smartMoney == null && foreignInvestor == null && institution == null
            && pensionFund == null && investmentTrust == null;
    }
}
