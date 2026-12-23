package com.quantlime.expertopinion.domain;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum Stance {

    OPTIMISTIC("낙관"),
    NEUTRAL("중립"),
    PESSIMISTIC("비관");

    private final String label;
}
