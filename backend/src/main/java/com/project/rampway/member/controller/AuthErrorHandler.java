package com.project.rampway.member.controller;

import com.project.rampway.access.controller.AdminAssignmentController;
import com.project.rampway.access.controller.SuperAdminController;
import com.project.rampway.access.controller.AdminNotificationController;
import com.project.rampway.access.controller.MemberNotificationController;
import com.project.rampway.access.service.AdminRequestException;
import com.project.rampway.member.controller.AuthProblemDetail.FieldError;
import com.project.rampway.member.service.SignupException;
import com.project.rampway.operation.controller.VehicleOperationController;
import com.project.rampway.operation.controller.FieldOperationController;
import com.project.rampway.operation.controller.ShipOperationsController;
import com.project.rampway.operation.controller.VoyageOperationController;
import com.project.rampway.catalog.controller.AdminCatalogController;
import com.project.rampway.catalog.controller.OperatingCatalogController;
import com.project.rampway.catalog.controller.CameraSettingsController;
import com.project.rampway.catalog.controller.VoyageControlController;
import com.project.rampway.placement.controller.PlacementController;
import com.project.rampway.dashboard.controller.AdminDashboardController;
import com.project.rampway.siteadmin.controller.SiteAdminController;
import com.project.rampway.siteadmin.controller.SiteContentController;
import com.project.rampway.siteadmin.controller.RoundTripOrderController;
import com.project.rampway.siteadmin.controller.IslandResidentReviewController;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;

/** 회원·관리자·운영 API의 입력 오류와 업무 예외를 공통 응답으로 변환합니다. */
@RestControllerAdvice(assignableTypes = {
        RampwayMemberRestController.class,
        RampwayLoginController.class,
        AdminMemberController.class,
        AdminAssignmentController.class,
        SuperAdminController.class,
        AdminNotificationController.class,
        MemberNotificationController.class,
        VehicleOperationController.class,
        FieldOperationController.class,
        ShipOperationsController.class,
        VoyageOperationController.class,
        AdminCatalogController.class,
        OperatingCatalogController.class,
        CameraSettingsController.class,
        VoyageControlController.class,
        PlacementController.class,
        AdminDashboardController.class,
        SiteAdminController.class,
        RoundTripOrderController.class,
        IslandResidentReviewController.class,
        SiteContentController.class
})
class AuthErrorHandler {

    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<AuthProblemDetail> invalidFields(MethodArgumentNotValidException exception) {
        return invalidFields(exception.getBindingResult().getFieldErrors());
    }

    ResponseEntity<AuthProblemDetail> invalidFields(
            List<org.springframework.validation.FieldError> fieldErrors) {
        var errors = fieldErrors.stream()
                .map(error -> new FieldError(error.getField(), error.getDefaultMessage()))
                .toList();
        return problem(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "입력 항목을 확인해 주세요.", errors);
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<AuthProblemDetail> invalidBody() {
        return problem(HttpStatus.BAD_REQUEST, "INVALID_REQUEST_BODY", "요청 본문의 JSON 형식을 확인해 주세요.", List.of());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<AuthProblemDetail> unsupportedContentType() {
        return problem(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
                "요청의 Content-Type을 application/json으로 설정해 주세요.", List.of());
    }

    @ExceptionHandler(AdminRequestException.class)
    ResponseEntity<AuthProblemDetail> adminRequest(AdminRequestException exception) {
        return problem(exception.status(), exception.code(), exception.getMessage(), List.of());
    }

    @ExceptionHandler({HandlerMethodValidationException.class, MethodArgumentTypeMismatchException.class,
            ServletRequestBindingException.class})
    ResponseEntity<AuthProblemDetail> invalidParameters() {
        return problem(HttpStatus.BAD_REQUEST, "INVALID_PARAMETERS", "Invalid request parameters.", List.of());
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<AuthProblemDetail> invalidData(DataIntegrityViolationException exception) {
        String state = exception.getMostSpecificCause() instanceof java.sql.SQLException sql ? sql.getSQLState() : null;
        if ("23505".equals(state) || "23503".equals(state)) {
            return problem(HttpStatus.CONFLICT, "DATA_CONFLICT", "The value already exists or is referenced by other data.", List.of());
        }
        return problem(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_DATA", "The values do not meet the data constraints.", List.of());
    }

    @ExceptionHandler(SignupException.class)
    ResponseEntity<AuthProblemDetail> invalidSignup(SignupException exception) {
        boolean mismatch = "passwordCheck".equals(exception.getField());
        return problem(mismatch ? HttpStatus.BAD_REQUEST : HttpStatus.CONFLICT,
                mismatch ? "PASSWORD_MISMATCH" : "ACCOUNT_ALREADY_EXISTS",
                exception.getMessage(), List.of(new FieldError(exception.getField(), exception.getMessage())));
    }

    @ExceptionHandler(BadCredentialsException.class)
    ResponseEntity<AuthProblemDetail> invalidCredentials() {
        return problem(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "아이디 또는 비밀번호를 확인해 주세요.", List.of());
    }

    private ResponseEntity<AuthProblemDetail> problem(HttpStatus status, String code, String detail,
                                                      List<FieldError> errors) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(new AuthProblemDetail(status, code, detail, errors));
    }
}
