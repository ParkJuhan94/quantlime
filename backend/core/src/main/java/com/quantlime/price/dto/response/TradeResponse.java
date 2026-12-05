package com.quantlime.price.dto.response;

import org.jspecify.annotations.Nullable;

public record TradeResponse(
    @Nullable Double price,
    @Nullable Double volume,
    String timestamp,
    String currency
) {
}
