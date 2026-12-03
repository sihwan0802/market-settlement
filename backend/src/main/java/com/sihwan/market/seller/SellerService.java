package com.sihwan.market.seller;

import com.sihwan.market.member.MemberMapper;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** 판매자 입점. 사업자 정보를 받아 관리자가 승인해야 상품을 등록할 수 있다. */
@Service
public class SellerService {

    private final SellerMapper sellers;
    private final MemberMapper members;
    private final boolean approvalRequired;

    public SellerService(SellerMapper sellers, MemberMapper members,
                         @Value("${app.seller.approval-required:true}") boolean approvalRequired) {
        this.sellers = sellers;
        this.members = members;
        this.approvalRequired = approvalRequired;
    }

    public void register(long memberId, String storeName, String businessNumber, String representative, String phone) {
        if (!approvalRequired) {
            members.insertSeller(memberId, storeName);
            return;
        }
        sellers.insertPending(memberId, storeName, checked(businessNumber), required(representative, "대표자명", 50),
                checkedPhone(phone));
    }

    public SellerMapper.Application mine(long memberId) {
        return sellers.findByMember(memberId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "판매자 정보가 없습니다"));
    }

    public void resubmit(long memberId, String storeName, String businessNumber, String representative, String phone) {
        int updated = sellers.resubmit(memberId, required(storeName, "가게 이름", 100), checked(businessNumber),
                required(representative, "대표자명", 50), checkedPhone(phone));
        if (updated == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "반려된 신청만 다시 낼 수 있습니다");
        }
    }

    public List<SellerMapper.Application> list(String status, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        return sellers.findByStatus(status, safeSize, (long) Math.max(page, 0) * safeSize);
    }

    @Transactional
    public void approve(long sellerId, long adminId) {
        review(sellerId, "APPROVED", null, adminId, "입점이 승인되었습니다. 상품을 등록할 수 있습니다.");
    }

    @Transactional
    public void reject(long sellerId, long adminId, String reason) {
        review(sellerId, "REJECTED", reason, adminId, "입점 신청이 반려되었습니다: " + reason);
    }

    private void review(long sellerId, String status, String reason, long adminId, String message) {
        if (sellers.review(sellerId, status, reason, adminId) == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "심사 대기 중인 신청이 아닙니다");
        }
        sellers.notifySeller(sellerId, message);
    }

    private static String required(String value, String label, int max) {
        if (value == null || value.isBlank() || value.strip().length() > max) {
            throw bad(label + "을(를) " + max + "자 이내로 입력해 주세요");
        }
        return value.strip();
    }

    private static String checkedPhone(String phone) {
        if (phone == null || !phone.strip().matches("[0-9-]{9,20}")) {
            throw bad("연락처는 숫자와 -로 입력해 주세요");
        }
        return phone.strip();
    }

    // 사업자등록번호의 마지막 자리는 앞 9자리로 계산하는 검증번호다. 실제 등록 여부(국세청 조회)까지는 보지 않는다
    private static String checked(String businessNumber) {
        String n = businessNumber == null ? "" : businessNumber.replace("-", "").strip();
        if (!n.matches("[0-9]{10}")) {
            throw bad("사업자등록번호 10자리를 입력해 주세요");
        }
        int[] weights = {1, 3, 7, 1, 3, 7, 1, 3, 5};
        int sum = (n.charAt(8) - '0') * 5 / 10;
        for (int i = 0; i < weights.length; i++) {
            sum += (n.charAt(i) - '0') * weights[i];
        }
        if ((10 - sum % 10) % 10 != n.charAt(9) - '0') {
            throw bad("올바르지 않은 사업자등록번호입니다");
        }
        return n;
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
