package com.sihwan.market.settlement;

public record SettlementLine(long id, long amount, long shipping, String type) {}
