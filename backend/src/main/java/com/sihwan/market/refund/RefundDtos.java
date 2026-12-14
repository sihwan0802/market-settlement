package com.sihwan.market.refund;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

public final class RefundDtos {
    private RefundDtos() {}

    /** quantity가 없으면 남은 수량 전체. */
    public record RefundRequest(long orderItemId, @Min(1) Integer quantity, @Size(max = 200) String reason) {}

    public record PreviewRequest(@NotEmpty @Size(max = 100) List<@Valid RefundRequest> lines, Boolean chargeReturnFee) {}

    /** amount: 결제수단으로 돌려받는 금액(배송비를 더하고 반품 배송비를 뺀 값), points: 다시 쌓이는 적립금 */
    public record PreviewResponse(long amount, long shippingFee, long returnFee, long points) {}

    public record RefundResponse(long refundId, String orderStatus) {}
}
