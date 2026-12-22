package com.quantlime.price.dto;

/** 종목 하나의 저장된 일봉 수(거래일). */
public record PriceHistoryDays(String stockCode, long days) {
}
