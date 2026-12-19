package com.footballay.core.web.common.controller;

import com.footballay.core.web.common.dto.ApiErrorResponse;
import com.footballay.core.web.common.error.ApiRequestError;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationTrustResolver;
import org.springframework.security.authentication.AuthenticationTrustResolverImpl;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
// 가장 낮은 우선순위 설정
@ControllerAdvice
@Order(Ordered.LOWEST_PRECEDENCE)
public class GlobalExceptionAdvice {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(GlobalExceptionAdvice.class);
    private static final AuthenticationTrustResolver TRUST_RESOLVER = new AuthenticationTrustResolverImpl();

    /**
     * {@code @PreAuthorize} 거부입니다. {@code /api} 아래 경로는 URL 규칙에서 permitAll이라 인가가 메서드 보안에서만 일어나고,
     * 거부도 MVC 예외로 여기까지 옵니다. 아래 {@link #handleException}이 받으면 400이 되므로 따로 401/403으로 답합니다.
     * API가 아닌 경로는 기존 처리를 그대로 탑니다.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public Object handleAccessDenied(AccessDeniedException e, HttpServletRequest request) {
        String path = pathOf(request);
        if (!path.equals("/api") && !path.startsWith("/api/")) {
            return handleException(e, request);
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean anonymous = authentication == null || TRUST_RESOLVER.isAnonymous(authentication);
        log.info("API access denied. path={}, anonymous={}", path, anonymous);
        ApiRequestError error = anonymous ? ApiRequestError.UNAUTHENTICATED : ApiRequestError.FORBIDDEN;
        return ResponseEntity.status(anonymous ? HttpStatus.UNAUTHORIZED : HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ApiErrorResponse(error.getCode(), error.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    public Object handleException(Exception e, HttpServletRequest request) {
        log.warn("Exception occurred: ", e);
        String uri = request.getRequestURI();
        String path = pathOf(request);
        if (path.equals("/api/v1") || path.startsWith("/api/v1/")) {
            ApiRequestError error = null;
            if (e instanceof HttpMessageNotReadableException) {
                error = ApiRequestError.INVALID_REQUEST_BODY;
            } else if (e instanceof MethodArgumentTypeMismatchException) {
                error = ApiRequestError.INVALID_REQUEST_PARAMETER;
            } else if (e instanceof MissingServletRequestParameterException) {
                error = ApiRequestError.MISSING_REQUEST_PARAMETER;
            }
            if (error != null) {
                return ResponseEntity.badRequest().contentType(MediaType.APPLICATION_JSON)
                        .body(new ApiErrorResponse(error.getCode(), error.getMessage()));
            }
        }
        if (uri.startsWith("/api")) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("잘못된 요청입니다.");
        }
        return "redirect:/error";
    }

    private static String pathOf(HttpServletRequest request) {
        return request.getRequestURI().substring(request.getContextPath().length());
    }
}
