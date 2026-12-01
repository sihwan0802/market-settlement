package com.sihwan.market.product;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@Import(com.sihwan.market.TestcontainersConfig.class)
@AutoConfigureMockMvc
class ImageTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3};

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private String login(String role) throws Exception {
        String email = UUID.randomUUID() + "@test.com";
        mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(
                "{\"email\":\"%s\",\"password\":\"password123\",\"name\":\"t\",\"role\":\"%s\",\"storeName\":\"가게\"}"
                        .formatted(email, role))).andExpect(status().isCreated());
        String res = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"password123\"}".formatted(email)))
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + json.readTree(res).get("accessToken").asString();
    }

    private ResultActions upload(String token, byte[] data) throws Exception {
        // 이름과 형식은 일부러 속인다
        var file = new MockMultipartFile("file", "a.png", "image/png", data);
        return mvc.perform(multipart("/api/seller/images").file(file).header("Authorization", token));
    }

    @Test
    void seller_uploads_a_real_image_and_anyone_reads_it_and_uses_it_on_a_product() throws Exception {
        String seller = login("SELLER");
        String res = upload(seller, PNG).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String url = json.readTree(res).get("url").asString();

        mvc.perform(get(url))
                .andExpect(status().isOk())
                .andExpect(content().contentType("image/png"))
                .andExpect(content().bytes(PNG))
                .andExpect(header().string("Cache-Control", "max-age=31536000, public, immutable"));
        mvc.perform(post("/api/products").header("Authorization", seller).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"p\",\"price\":1,\"stock\":1,\"flashSale\":false,\"imageUrl\":\"%s\"}".formatted(url)))
                .andExpect(status().isCreated());
    }

    @Test
    void rejects_non_images_big_files_and_non_sellers() throws Exception {
        String seller = login("SELLER");
        upload(seller, "<svg onload=alert(1)>".getBytes()).andExpect(status().isBadRequest());
        upload(seller, new byte[0]).andExpect(status().isBadRequest());
        upload(seller, Arrays.copyOf(PNG, 2 * 1024 * 1024 + 1)).andExpect(status().isContentTooLarge());
        upload(login("BUYER"), PNG).andExpect(status().isForbidden());
        mvc.perform(get("/api/images/999999999")).andExpect(status().isNotFound());
    }
}
