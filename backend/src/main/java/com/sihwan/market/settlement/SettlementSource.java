package com.sihwan.market.settlement;

/** 정산 금액을 이루는 원천 한 건 (판매 또는 환불). */
public record SettlementSource(String sourceType, long orderId, String productName, long amount) {}
