package com.sihwan.market.settlement;

/** 정산 원천 한 건. shipping은 amount 중 배송비 몫. */
public record SellerLine(long sellerId, long id, long amount, long shipping, String type) {}
