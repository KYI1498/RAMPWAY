package com.project.rampway.common.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;

// 공통 오류의 공개 식별자, HTTP 상태, 번들이 없을 때 사용할 한국어 문구를 정의한다.
public enum ErrorCode {
    AI_SERVICE_TIMEOUT(HttpStatus.valueOf(504), "AI 응답 시간이 초과되었습니다."),
    AI_SERVICE_UNAVAILABLE(HttpStatus.valueOf(503), "AI 서비스를 이용할 수 없습니다."),
    ATTACHMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "첨부파일을 찾을 수 없습니다."),
    CAPACITY_POLICY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "현재 이 예약의 수용량을 확인할 수 없습니다."),
    CONFLICT(HttpStatus.valueOf(409), "요청이 현재 상태와 충돌합니다."),
    CONSENT_VERSION_MISMATCH(HttpStatus.CONFLICT, "최신 약관을 다시 확인해 주세요."),
    EMAIL_ALREADY_IN_USE(HttpStatus.CONFLICT, "이미 사용 중인 이메일입니다."),
    EMAIL_CHANGE_RATE_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "잠시 후 인증번호를 다시 요청해 주세요."),
    EMAIL_CHANGE_VERIFICATION_REQUIRED(HttpStatus.BAD_REQUEST, "새 이메일 주소를 인증해 주세요."),
    EMAIL_UNCHANGED(HttpStatus.BAD_REQUEST, "현재와 다른 이메일을 입력해 주세요."),
    EMAIL_VERIFICATION_REQUIRED(HttpStatus.BAD_REQUEST, "가입 이메일을 인증해 주세요."),
    FAQ_NOT_FOUND(HttpStatus.NOT_FOUND, "FAQ를 찾을 수 없습니다."),
    FARE_NOT_AVAILABLE(HttpStatus.UNPROCESSABLE_ENTITY, "선택한 구간과 분류에 등록된 운임이 없습니다."),
    FARE_POLICY_UNAVAILABLE(HttpStatus.UNPROCESSABLE_ENTITY, "선택한 할인이나 할증은 현재 견적에서 적용할 수 없습니다."),
    FILE_SIZE_EXCEEDED(HttpStatus.valueOf(413), "파일의 최대 허용 용량을 초과했습니다."),
    FORBIDDEN(HttpStatus.valueOf(403), "요청 권한이 없습니다."),
    GOOGLE_ACCOUNT_ALREADY_LINKED(HttpStatus.CONFLICT, "다른 Google 계정이 연결되어 있습니다."),
    GOOGLE_ACCOUNT_EXISTS(HttpStatus.CONFLICT, "이미 등록된 계정입니다."),
    GOOGLE_AUTH_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Google 로그인 설정이 필요합니다."),
    GOOGLE_EMAIL_NOT_AUTHORITATIVE(HttpStatus.UNPROCESSABLE_ENTITY, "Google에서 관리하는 Gmail 또는 Workspace 이메일로 가입해 주세요."),
    HTTP_401(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
    HTTP_404(HttpStatus.valueOf(404), "요청한 리소스를 찾을 수 없습니다."),
    HTTP_405(HttpStatus.valueOf(405), "지원하지 않는 요청 방식입니다."),
    HTTP_415(HttpStatus.valueOf(415), "지원하지 않는 데이터 형식입니다."),
    HTTP_422(HttpStatus.valueOf(422), "요청 내용을 처리할 수 없습니다."),
    HTTP_429(HttpStatus.valueOf(429), "잠시 후 다시 시도해 주세요."),
    HTTP_502(HttpStatus.valueOf(502), "연동 서버 응답을 확인할 수 없습니다."),
    HTTP_503(HttpStatus.valueOf(503), "서비스를 일시적으로 이용할 수 없습니다."),
    HTTP_504(HttpStatus.valueOf(504), "연동 서버의 응답 시간이 초과되었습니다."),
    IDEMPOTENCY_KEY_CONFLICT(HttpStatus.CONFLICT, "이미 다른 결제 요청에 사용한 키입니다."),
    INQUIRY_NOT_FOUND(HttpStatus.NOT_FOUND, "문의를 찾을 수 없습니다."),
    INTERNAL_SERVER_ERROR(HttpStatus.valueOf(500), "서버 내부 오류가 발생했습니다."),
    INVALID_GUEST_PURPOSE(HttpStatus.BAD_REQUEST, "인증 목적과 예약 번호를 확인해 주세요."),
    INVALID_IDEMPOTENCY_KEY(HttpStatus.BAD_REQUEST, "결제 요청 키를 확인해 주세요."),
    INVALID_INPUT(HttpStatus.valueOf(400), "입력값을 확인해 주세요."),
    INVALID_LOCALE(HttpStatus.BAD_REQUEST, "지원하는 언어를 선택해 주세요."),
    INVALID_PAGE(HttpStatus.BAD_REQUEST, "페이지 번호는 0 이상이어야 합니다."),
    INVALID_PASSWORD(HttpStatus.BAD_REQUEST, "비밀번호는 UTF-8 기준 72바이트 이하여야 합니다."),
    INVALID_REFUND_IDEMPOTENCY_KEY(HttpStatus.BAD_REQUEST, "환불 요청 키를 확인해 주세요."),
    INVALID_RESET_TOKEN(HttpStatus.BAD_REQUEST, "재설정 링크가 만료되었거나 유효하지 않습니다."),
    INVALID_RESIDENT_EVIDENCE(HttpStatus.BAD_REQUEST, "5MB 이하의 PDF, PNG 또는 JPEG 파일을 제출해 주세요."),
    INVALID_RESIDENT_PORT(HttpStatus.BAD_REQUEST, "거주지 항구를 확인해 주세요."),
    INVALID_SIGNUP(HttpStatus.BAD_REQUEST, "비밀번호와 필수 약관을 확인해 주세요."),
    INVALID_VEHICLE_SPEC(HttpStatus.valueOf(422), "차량 제원 정보가 올바르지 않습니다."),
    NOTICE_NOT_FOUND(HttpStatus.NOT_FOUND, "공지를 찾을 수 없습니다."),
    NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "알림을 찾을 수 없습니다."),
    PAYMENT_ALREADY_SETTLED(HttpStatus.CONFLICT, "이미 결제가 처리된 예약입니다."),
    PAYMENT_CONFIRMATION_PENDING(HttpStatus.CONFLICT, "결제 승인 결과를 확인 중입니다."),
    PAYMENT_CONFIRMATION_REJECTED(HttpStatus.UNPROCESSABLE_ENTITY, "결제를 승인할 수 없습니다."),
    PAYMENT_KEY_CONFLICT(HttpStatus.CONFLICT, "주문에 연결된 결제 키를 확인해 주세요."),
    PAYMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "결제 주문을 찾을 수 없습니다."),
    PAYMENT_NOT_REFUNDABLE(HttpStatus.CONFLICT, "현재 결제 상태에서는 환불을 요청할 수 없습니다."),
    PAYMENT_ORDER_MISMATCH(HttpStatus.CONFLICT, "주문 번호와 결제 금액을 확인해 주세요."),
    PAYMENT_ORDER_PENDING(HttpStatus.CONFLICT, "이미 진행 중인 결제 주문이 있습니다."),
    PAYMENT_PROVIDER_MISMATCH(HttpStatus.BAD_GATEWAY, "결제 결과를 확인할 수 없습니다."),
    RECOVERY_RATE_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "잠시 후 다시 시도해 주세요."),
    REFUND_AMOUNT_EXCEEDS_AVAILABLE(HttpStatus.CONFLICT, "남은 환불 가능 금액을 확인해 주세요."),
    REFUND_IN_PROGRESS(HttpStatus.CONFLICT, "기존 환불 처리가 끝난 뒤 다시 시도해 주세요."),
    REFUND_NOT_FOUND(HttpStatus.NOT_FOUND, "환불 내역을 찾을 수 없습니다."),
    RESERVATION_CAPACITY_CHANGED(HttpStatus.CONFLICT, "온라인 예약이 마감되었습니다."),
    RESERVATION_CAPACITY_EXCEEDED(HttpStatus.valueOf(409), "예약 가능 수용량을 초과했습니다."),
    RESERVATION_CHANGE_FARE_MISMATCH(HttpStatus.CONFLICT, "차량 교체에 추가 결제가 필요합니다."),
    RESERVATION_CHANGE_NOT_ALLOWED(HttpStatus.CONFLICT, "현재 여객을 줄일 수 없습니다."),
    RESERVATION_CHANGE_NOT_FOUND(HttpStatus.NOT_FOUND, "예약 변경을 찾을 수 없습니다."),
    RESERVATION_NOT_CANCELLABLE(HttpStatus.CONFLICT, "현재 상태에서는 예약을 취소할 수 없습니다."),
    RESERVATION_NOT_FOUND(HttpStatus.NOT_FOUND, "예약을 찾을 수 없습니다."),
    RESERVATION_NOT_PAYABLE(HttpStatus.CONFLICT, "현재 상태에서는 예약을 결제할 수 없습니다."),
    RESIDENT_APPLICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "증빙을 제출할 수 있는 도서민 신청을 찾을 수 없습니다."),
    RESIDENT_APPLICATION_PENDING(HttpStatus.CONFLICT, "이미 심사 중인 도서민 인증 신청이 있습니다."),
    RESIDENT_EVIDENCE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "현재 증빙 파일을 접수할 수 없습니다."),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "자료를 찾을 수 없습니다."),
    ROUND_TRIP_CHANGE_UNAVAILABLE(HttpStatus.CONFLICT, "왕복 주문의 취소·환불은 현재 온라인에서 요청할 수 없습니다."),
    SIGNUP_POLICY_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "현재 회원가입을 진행할 수 없습니다."),
    SINGLE_VEHICLE_WEIGHT_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "차량의 예상 중량이 이 선박의 차량 한 대당 한도를 초과합니다."),
    SOCIAL_ACCOUNT_ALREADY_LINKED(HttpStatus.CONFLICT, "다른 소셜 계정이 이미 연결되어 있습니다."),
    SOCIAL_EMAIL_CHANGE_FORBIDDEN(HttpStatus.FORBIDDEN, "소셜 계정의 이메일은 변경할 수 없습니다."),
    SOCIAL_EMAIL_REQUIRED(HttpStatus.UNPROCESSABLE_ENTITY, "소셜 계정의 이메일 제공에 동의해 주세요."),
    SOCIAL_PROVIDER_ERROR(HttpStatus.BAD_GATEWAY, "소셜 로그인 제공자에 연결할 수 없습니다."),
    SOCIAL_SESSION_INVALID(HttpStatus.UNAUTHORIZED, "소셜 로그인 인증을 다시 시작해 주세요."),
    UNAUTHORIZED(HttpStatus.valueOf(401), "인증 정보를 확인해 주세요."),
    VEHICLE_ALREADY_RESERVED(HttpStatus.valueOf(409), "이미 예약된 차량입니다."),
    VEHICLE_PREVIEW_INVALID(HttpStatus.CONFLICT, "차량 배치 결과가 변경되었거나 만료되었습니다. 다시 확인해 주세요."),
    VEHICLE_PREVIEW_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "차량 배치 결과를 현재 확인할 수 없습니다."),
    VEHICLE_CHANGE_SPACE_HELD(HttpStatus.CONFLICT, "이 구간은 차량 교체 결제를 확인하고 있습니다. 잠시 후 다시 확인해 주세요."),
    VEHICLE_GROUP_SEGMENT_LIMIT(HttpStatus.CONFLICT, "탑승 구간의 차량 그룹 한도에 도달했습니다."),
    RESERVATION_CHANGE_IN_PROGRESS(HttpStatus.CONFLICT, "이미 결제 대기 중인 예약 변경이 있습니다."),
    PAYMENT_PROVIDER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "결제 서비스에 연결할 수 없습니다."),
    PAYMENT_PROVIDER_BAD_GATEWAY(HttpStatus.BAD_GATEWAY, "PAYMENT_PROVIDER_UNAVAILABLE", "결제 서비스에 연결할 수 없습니다."),
    SOCIAL_PROVIDER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "소셜 로그인 설정이 필요합니다."),
    SOCIAL_PROVIDER_NOT_FOUND(HttpStatus.NOT_FOUND, "SOCIAL_PROVIDER_UNAVAILABLE", "지원하는 소셜 로그인 제공자를 확인해 주세요."),
    VEHICLE_NOT_FOUND(HttpStatus.NOT_FOUND, "차량 정보를 찾을 수 없습니다."),
    VEHICLE_WEIGHT_EXCEEDED(HttpStatus.valueOf(422), "차량 허용 중량을 초과했습니다.");

    private final HttpStatus status;
    private final String defaultMessage;
    private final String publicCode;

    ErrorCode(HttpStatus status, String defaultMessage) {
        this(status, null, defaultMessage);
    }

    // 공급자 오류는 원인에 따라 상태를 구분하되 기존 프론트 식별자와 번역을 공유한다.
    ErrorCode(HttpStatus status, String publicCode, String defaultMessage) {
        this.status = status;
        this.publicCode = publicCode;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus status() { return status; }
    public String code() { return publicCode == null ? name() : publicCode; }
    public String defaultMessage() { return defaultMessage; }

    // Spring MVC 자체 예외를 공통 계약으로 바꾸며 등록되지 않은 상태는 그대로 전달한다.
    public static ErrorCode forHttpStatus(HttpStatusCode status) {
        return switch (status.value()) {
            case 400 -> INVALID_INPUT;
            case 401 -> UNAUTHORIZED;
            case 403 -> FORBIDDEN;
            case 404 -> HTTP_404;
            case 405 -> HTTP_405;
            case 409 -> CONFLICT;
            case 413 -> FILE_SIZE_EXCEEDED;
            case 415 -> HTTP_415;
            case 422 -> HTTP_422;
            case 429 -> HTTP_429;
            case 500 -> INTERNAL_SERVER_ERROR;
            case 502 -> HTTP_502;
            case 503 -> HTTP_503;
            case 504 -> HTTP_504;
            default -> null;
        };
    }
}
