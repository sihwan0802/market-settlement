package com.sihwan.market.product;

import java.io.IOException;
import java.time.Duration;
import java.util.Arrays;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * 상품 사진.
 * ponytail: DB에 저장한다. 기존 DB 백업에 같이 담기고 설정이 늘지 않는다. 사진이 많아지면 S3로 옮긴다.
 */
@RestController
public class ImageController {

    private static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_PER_SELLER = 200;

    public record Uploaded(String url) {}

    private final ImageMapper images;

    public ImageController(ImageMapper images) {
        this.images = images;
    }

    @PostMapping("/api/seller/images")
    @ResponseStatus(HttpStatus.CREATED)
    public Uploaded upload(@AuthenticationPrincipal Jwt jwt, @RequestParam("file") MultipartFile file) throws IOException {
        if (file.getSize() > MAX_BYTES) {
            throw new ResponseStatusException(HttpStatus.CONTENT_TOO_LARGE, "사진은 2MB까지 올릴 수 있습니다");
        }
        byte[] data = file.getBytes();
        String type = sniff(data);
        long memberId = Long.parseLong(jwt.getSubject());
        if (images.countByMember(memberId) >= MAX_PER_SELLER) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "올릴 수 있는 사진 수를 넘었습니다");
        }
        return new Uploaded("/api/images/" + images.insert(memberId, type, data));
    }

    @GetMapping("/api/images/{id}")
    public ResponseEntity<byte[]> get(@PathVariable long id) {
        var image = images.find(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "사진이 없습니다"));
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(image.contentType()))
                // 내용이 바뀌면 새 번호가 생기므로 오래 캐시해도 된다
                .cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
                .body(image.data());
    }

    // 파일 이름이나 요청의 Content-Type은 믿지 않고 첫 바이트로 판단한다. SVG는 스크립트를 담을 수 있어 받지 않는다
    private static String sniff(byte[] d) {
        if (startsWith(d, 0, 0xFF, 0xD8, 0xFF)) {
            return "image/jpeg";
        }
        if (startsWith(d, 0, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A)) {
            return "image/png";
        }
        if (startsWith(d, 0, 'R', 'I', 'F', 'F') && startsWith(d, 8, 'W', 'E', 'B', 'P')) {
            return "image/webp";
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "JPG, PNG, WEBP 사진만 올릴 수 있습니다");
    }

    private static boolean startsWith(byte[] d, int from, int... magic) {
        int[] head = new int[magic.length];
        for (int i = 0; i < magic.length && from + i < d.length; i++) {
            head[i] = d[from + i] & 0xFF;
        }
        return d.length >= from + magic.length && Arrays.equals(head, magic);
    }
}
