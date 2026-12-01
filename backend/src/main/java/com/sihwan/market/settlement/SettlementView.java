package com.sihwan.market.settlement;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 판매자가 보는 일 정산 한 건. */
public record SettlementView(long id, LocalDate settleDate, long grossSales, long refundAmount,
                             BigDecimal feeRate, long feeAmount, long netAmount, String status,
                             long shippingAmount) {}
