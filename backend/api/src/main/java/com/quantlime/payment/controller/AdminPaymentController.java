package com.quantlime.payment.controller;

import com.quantlime.auth.resolver.LoginUser;
import com.quantlime.payment.dto.request.RefundPaymentRequest;
import com.quantlime.payment.dto.response.AdminUserPaymentsResponse;
import com.quantlime.payment.dto.response.RefundResponse;
import com.quantlime.payment.service.RefundService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// SecurityConfig의 "/api/admin/**" -> hasRole("ADMIN") 규칙이 이 컨트롤러 전체를 관리자 전용으로 막는다.
// Swagger는 /api/admin/**를 잡는 "2. 관리자" 그룹에 자동으로 나온다.
@Tag(name = "관리자 결제·환불 API")
@Validated
@RestController
@RequiredArgsConstructor
@RequestMapping("/api/admin/payments")
public class AdminPaymentController {

    private final RefundService refundService;

    @GetMapping("/users")
    @Operation(summary = "이메일로 사용자 결제 조회",
        description = "구독 상태, 결제 목록(환불 포함), 지금 환불할 수 있는 결제와 오늘 기준 일할액을 돌려준다. "
            + "같은 이메일의 소셜 계정이 여럿이면 사용자별로 나온다")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<List<AdminUserPaymentsResponse>> findUserPayments(
        @Parameter(description = "가입 이메일(정확히 일치)", example = "user@example.com")
        @RequestParam @NotBlank(message = "이메일은 필수입니다.") String email) {
        return ResponseEntity.ok(refundService.findUserPayments(email));
    }

    @PostMapping("/{paymentId}/refund")
    @Operation(summary = "결제 환불",
        description = "이용 중인 구독의 현재 주기 결제만, 결제당 한 번 환불한다. 금액 기본값은 일할액이고 결제 금액 이하로 "
            + "바꿀 수 있다. 일할액 이상이면 구독이 즉시 종료되고, 결제 금액 전체면 결제가 '결제 취소'가 된다. "
            + "503(PAY_011)은 결과를 모르는 상태라 같은 금액·사유로 다시 요청하면 이중 환불 없이 확정된다")
    @ApiResponse(useReturnTypeSchema = true)
    public ResponseEntity<RefundResponse> refund(@LoginUser Long adminId, @PathVariable Long paymentId,
                                                 @Valid @RequestBody RefundPaymentRequest request) {
        return ResponseEntity.ok(refundService.refund(adminId, paymentId, request.amount(), request.reason()));
    }
}
