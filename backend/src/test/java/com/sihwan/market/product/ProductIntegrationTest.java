package com.sihwan.market.product;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class ProductIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    private String signupAndLogin(String role) throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        String store = "SELLER".equals(role) ? "\"가게\"" : "null";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"%s\",\"storeName\":%s}"
                                .formatted(email, role, store)))
                .andExpect(status().isCreated());
        String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(res).get("accessToken").asString();
    }

    private long createProduct(String token, String name, int stock) throws Exception {
        String res = mvc.perform(post("/api/products").header("Authorization", token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"%s\",\"price\":12000,\"stock\":%d,\"flashSale\":false}".formatted(name, stock)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(res).get("id").asLong();
    }

    private static String updateBody(String name, int stock, String status) {
        return "{\"name\":\"%s\",\"price\":15000,\"stock\":%d,\"status\":\"%s\"}".formatted(name, stock, status);
    }

    @Test
    void seller_creates_and_anyone_reads() throws Exception {
        String seller = signupAndLogin("SELLER");
        long id = createProduct(seller, "수제 쿠키", 30);

        mvc.perform(get("/api/products/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("수제 쿠키"))
                .andExpect(jsonPath("$.stock").value(30))
                .andExpect(jsonPath("$.status").value("ON_SALE"));
        mvc.perform(get("/api/products")).andExpect(status().isOk());
    }

    @Test
    void zero_price_is_rejected() throws Exception {
        String seller = signupAndLogin("SELLER");
        mvc.perform(post("/api/products").header("Authorization", seller).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"x\",\"price\":0,\"stock\":1,\"flashSale\":false}")).andExpect(status().isBadRequest());
    }

    @Test
    void buyer_and_anonymous_cannot_create() throws Exception {
        String body = "{\"name\":\"x\",\"price\":1000,\"stock\":1,\"flashSale\":false}";
        String buyer = signupAndLogin("BUYER");
        mvc.perform(post("/api/products").header("Authorization", buyer)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(post("/api/products").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void seller_lists_only_own_visible_products() throws Exception {
        String seller = signupAndLogin("SELLER");
        long kept = createProduct(seller, "내 상품", 1);
        long hidden = createProduct(seller, "내린 상품", 1);
        createProduct(signupAndLogin("SELLER"), "남의 상품", 1);
        mvc.perform(delete("/api/products/" + hidden).header("Authorization", seller)).andExpect(status().isNoContent());

        mvc.perform(get("/api/seller/products").header("Authorization", seller))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(kept));
        mvc.perform(get("/api/seller/products").header("Authorization", signupAndLogin("BUYER")))
                .andExpect(status().isForbidden());
    }

    @Test
    void seller_can_filter_own_products_by_category() throws Exception {
        String seller = signupAndLogin("SELLER");
        createProduct(seller, "기타 상품", 1);
        mvc.perform(post("/api/products").header("Authorization", seller).contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"식품 상품\",\"price\":12000,\"stock\":1,\"flashSale\":false,\"category\":\"FOOD\"}"))
                .andExpect(status().isCreated());

        mvc.perform(get("/api/seller/products").param("category", "FOOD").header("Authorization", seller))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("식품 상품"));
        mvc.perform(get("/api/seller/products").param("category", "FASHION").header("Authorization", seller))
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/seller/products").header("Authorization", seller))
                .andExpect(jsonPath("$.length()").value(2));
    }

    @Test
    void description_and_image_are_saved_kept_and_validated() throws Exception {
        String seller = signupAndLogin("SELLER");
        String res = mvc.perform(post("/api/products").header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"설명 상품\",\"price\":1000,\"stock\":1,\"flashSale\":false,"
                                + "\"description\":\"면 100%\",\"imageUrl\":\"https://example.com/a.jpg\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = json.readTree(res).get("id").asLong();

        mvc.perform(put("/api/products/" + id).header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content(updateBody("설명 상품", 1, "ON_SALE")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/products/" + id))
                .andExpect(jsonPath("$.description").value("면 100%"))
                .andExpect(jsonPath("$.imageUrl").value("https://example.com/a.jpg"));
        mvc.perform(post("/api/products").header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"x\",\"price\":1,\"stock\":1,\"flashSale\":false,\"imageUrl\":\"javascript:alert(1)\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void search_matches_name_and_treats_wildcards_literally() throws Exception {
        String seller = signupAndLogin("SELLER");
        String key = UUID.randomUUID().toString().substring(0, 8);
        createProduct(seller, key + " Cotton 50% 셔츠", 1);
        createProduct(seller, key + " 바지", 1);

        mvc.perform(get("/api/products").param("q", key + " cotton"))
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/products").param("q", key))
                .andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/products").param("q", key + "%바지"))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void store_page_lists_that_sellers_products_with_store_name() throws Exception {
        long id = createProduct(signupAndLogin("SELLER"), "가게 상품", 1);
        createProduct(signupAndLogin("SELLER"), "다른 가게 상품", 1);
        long sellerId = json.readTree(mvc.perform(get("/api/products/" + id)).andReturn().getResponse().getContentAsString())
                .get("sellerId").asLong();

        mvc.perform(get("/api/products").param("seller", String.valueOf(sellerId)))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].storeName").value("가게"));
    }

    @Test
    void filters_by_category_and_price_and_sorts_by_price() throws Exception {
        String seller = signupAndLogin("SELLER");
        String key = UUID.randomUUID().toString().substring(0, 8);
        for (var item : new String[][] {{"FOOD", "3000"}, {"FOOD", "1000"}, {"LIVING", "2000"}}) {
            mvc.perform(post("/api/products").header("Authorization", seller).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"name\":\"%s\",\"price\":%s,\"stock\":1,\"flashSale\":false,\"category\":\"%s\"}"
                                    .formatted(key, item[1], item[0])))
                    .andExpect(status().isCreated());
        }

        mvc.perform(get("/api/products").param("q", key).param("category", "FOOD").param("sort", "PRICE_ASC"))
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].price").value(1000))
                .andExpect(jsonPath("$[0].category").value("FOOD"));
        mvc.perform(get("/api/products").param("q", key).param("sort", "PRICE_DESC"))
                .andExpect(jsonPath("$[0].price").value(3000));
        mvc.perform(get("/api/products").param("q", key).param("minPrice", "2000").param("maxPrice", "2500"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].category").value("LIVING"));
        // 인기순은 결제된 수량, 평점순은 리뷰 평균. 가장 먼저 만든 상품(3000원)에 몰아주면 앞으로 온다
        String buyer = signupAndLogin("BUYER");
        long first = jdbc.queryForObject("SELECT min(id) FROM product WHERE name = ?", Long.class, key);
        String order = mvc.perform(post("/api/orders").header("Authorization", buyer).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[{\"productId\":%d,\"quantity\":1}]}".formatted(first)))
                .andReturn().getResponse().getContentAsString();
        long orderId = json.readTree(order).get("id").asLong();
        jdbc.update("UPDATE orders SET status = 'PAID' WHERE id = ?", orderId);
        jdbc.update("INSERT INTO review (order_item_id, product_id, member_id, rating, content) "
                + "SELECT oi.id, oi.product_id, o.buyer_id, 5, 'x' FROM order_item oi JOIN orders o ON o.id = oi.order_id "
                + "WHERE o.id = ?", orderId);
        for (String sort : new String[] {"POPULAR", "RATING", "REVIEWS"}) {
            mvc.perform(get("/api/products").param("q", key).param("sort", sort))
                    .andExpect(jsonPath("$[0].id").value(first));
        }

        mvc.perform(get("/api/products").param("sort", "price; DROP TABLE product"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/products").header("Authorization", seller).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"x\",\"price\":1,\"stock\":1,\"flashSale\":false,\"category\":\"NOPE\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void owner_updates_price_and_stock() throws Exception {
        String seller = signupAndLogin("SELLER");
        long id = createProduct(seller, "머그컵", 5);

        mvc.perform(put("/api/products/" + id).header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content(updateBody("머그컵 2", 8, "ON_SALE")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/products/" + id))
                .andExpect(jsonPath("$.name").value("머그컵 2"))
                .andExpect(jsonPath("$.price").value(15000))
                .andExpect(jsonPath("$.stock").value(8));
    }

    @Test
    void other_seller_cannot_modify_or_delete() throws Exception {
        long id = createProduct(signupAndLogin("SELLER"), "남의 상품", 3);
        String other = signupAndLogin("SELLER");

        mvc.perform(put("/api/products/" + id).header("Authorization", other)
                        .contentType(MediaType.APPLICATION_JSON).content(updateBody("탈취", 99, "ON_SALE")))
                .andExpect(status().isForbidden());
        mvc.perform(delete("/api/products/" + id).header("Authorization", other))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/products/" + id)).andExpect(jsonPath("$.name").value("남의 상품"));
    }

    @Test
    void deleted_product_is_hidden_and_invalid_input_is_rejected() throws Exception {
        String seller = signupAndLogin("SELLER");
        long id = createProduct(seller, "삭제될 상품", 1);

        mvc.perform(delete("/api/products/" + id).header("Authorization", seller))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/products/" + id)).andExpect(status().isNotFound());

        mvc.perform(post("/api/products").header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"음수 재고\",\"price\":1000,\"stock\":-1,\"flashSale\":false}"))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/products/999999999").header("Authorization", seller)
                        .contentType(MediaType.APPLICATION_JSON).content(updateBody("없음", 1, "ON_SALE")))
                .andExpect(status().isNotFound());
    }
}
