package com.sihwan.market.refund;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;

public final class ReturnDtos {
    private ReturnDtos() {}

    public record Request(
            @NotNull @Pattern(regexp = "RETURN|EXCHANGE") String type,
            @NotNull @Pattern(regexp = "CHANGE_OF_MIND|DEFECT|WRONG_ITEM") String reason,
            @NotBlank @Size(max = 500) String detail,
            @Min(1) Integer quantity) {} // 반품만. 없으면 남은 수량 전체

    public record CompleteRequest(@Size(max = 50) String trackingNo) {}

    public record RejectRequest(@NotBlank @Size(max = 500) String reply) {}

    /** 판매자가 보는 신청 한 줄 */
    public record SellerReturn(long id, long orderId, String productName, int quantity, long amount, String type,
                               String reason, String detail, long returnFee, String status, String reply,
                               OffsetDateTime requestedAt, String recipient, String phone, String address) {}
}
