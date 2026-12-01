package com.sihwan.market.settlement;

import java.time.LocalDate;
import java.time.OffsetDateTime;

public record AdminSettlementView(long id, String storeName, LocalDate settleDate, long grossSales, long refundAmount,
                                  long feeAmount, long netAmount, String status, OffsetDateTime approvedAt,
                                  long shippingAmount) {}
