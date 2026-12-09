package com.quantlime.batch.price;

/** 가격 재확정 Job의 대상 시장. 컨트롤러가 enum으로 받아 오타는 400이 된다(예전엔 알 수 없는 값이 전체 시장 실행이었다). */
public enum PriceResettleMarket {
    DOMESTIC,
    OVERSEAS,
    ALL;

    public boolean includesDomestic() {
        return this != OVERSEAS;
    }

    public boolean includesOverseas() {
        return this != DOMESTIC;
    }
}
