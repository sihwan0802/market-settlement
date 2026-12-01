package com.sihwan.market.product;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class ProductDtos {
    private ProductDtos() {}

    private static final String CATEGORY = "FASHION|BEAUTY|FOOD|LIVING|DIGITAL|HOBBY|ETC";
    private static final String IMAGE_URL = "^$|https?://\\S+|/api/images/[0-9]+";

    public record CreateRequest(
            @NotBlank @Size(max = 200) String name,
            @Min(0) long price,
            @Min(0) int stock,
            boolean flashSale,
            @Size(max = 2000) String description,
            @Size(max = 500) @Pattern(regexp = IMAGE_URL, message = "http 또는 https 주소") String imageUrl,
            @Pattern(regexp = CATEGORY) String category) {}

    public record UpdateRequest(
            @NotBlank @Size(max = 200) String name,
            @Min(0) long price,
            @Min(0) int stock,
            @Pattern(regexp = "ON_SALE|SOLD_OUT|HIDDEN") String status,
            @Size(max = 2000) String description,
            @Size(max = 500) @Pattern(regexp = IMAGE_URL, message = "http 또는 https 주소") String imageUrl,
            @Pattern(regexp = CATEGORY) String category) {}

    public record CreatedResponse(long id) {}
}
