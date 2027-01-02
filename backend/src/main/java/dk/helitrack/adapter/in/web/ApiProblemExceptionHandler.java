package dk.helitrack.adapter.in.web;

import dk.helitrack.application.audit.AuditUnavailableException;
import dk.helitrack.application.emergency.EmergencyAccessException;
import dk.helitrack.application.offshore.OffshoreFlightException;
import dk.helitrack.application.traffic.ApiErrorCode;
import dk.helitrack.application.traffic.IdentityException;
import dk.helitrack.application.traffic.InvalidTrackQueryException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * Translates API validation and parameter errors into RFC 9457 Problem Details ({@code
 * application/problem+json}) carrying a stable {@code errorCode} extension property (Sub-Task
 * 1.5.1, HT-HMI-03).
 */
@RestControllerAdvice
public class ApiProblemExceptionHandler {

  public static final String PROPERTY_ERROR_CODE = "errorCode";

  @ExceptionHandler(InvalidTrackQueryException.class)
  public ResponseEntity<ProblemDetail> handleInvalidTrackQuery(
      InvalidTrackQueryException ex, HttpServletRequest request) {
    return buildProblem(HttpStatus.BAD_REQUEST, ex.errorCode(), ex.getMessage(), request);
  }

  @ExceptionHandler(MethodArgumentTypeMismatchException.class)
  public ResponseEntity<ProblemDetail> handleTypeMismatch(
      MethodArgumentTypeMismatchException ex, HttpServletRequest request) {
    String detail =
        String.format(
            "Query parameter '%s' has invalid value '%s'", ex.getName(), ex.getValue());
    return buildProblem(HttpStatus.BAD_REQUEST, ApiErrorCode.HT_INVALID_PARAMETER, detail, request);
  }

  @ExceptionHandler(IdentityException.class)
  public ResponseEntity<ProblemDetail> handleIdentity(
      IdentityException ex, HttpServletRequest request) {
    HttpStatus status =
        switch (ex.errorCode()) {
          case HT_TRACK_NOT_FOUND -> HttpStatus.NOT_FOUND;
          case HT_TRACK_CHANGED -> HttpStatus.CONFLICT;
          case HT_IDENTITY_LOG_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
          default -> HttpStatus.BAD_REQUEST;
        };
    return buildProblem(status, ex.errorCode(), ex.getMessage(), request);
  }

  @ExceptionHandler(OffshoreFlightException.class)
  public ResponseEntity<ProblemDetail> handleOffshoreFlight(
      OffshoreFlightException ex, HttpServletRequest request) {
    HttpStatus status =
        switch (ex.errorCode()) {
          case HT_FLIGHT_NOT_FOUND, HT_HANDOVER_NOT_FOUND -> HttpStatus.NOT_FOUND;
          case HT_FLIGHT_CHANGED, HT_FLIGHT_STEP_REFUSED, HT_HANDOVER_CHANGED -> HttpStatus.CONFLICT;
          case HT_FLIGHT_LOG_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
          default -> HttpStatus.BAD_REQUEST;
        };
    return buildProblem(status, ex.errorCode(), ex.getMessage(), request);
  }

  @ExceptionHandler(EmergencyAccessException.class)
  public ResponseEntity<ProblemDetail> handleEmergencyAccess(
      EmergencyAccessException ex, HttpServletRequest request) {
    HttpStatus status =
        switch (ex.errorCode()) {
          case HT_EMERGENCY_ACCESS_NOT_FOUND -> HttpStatus.NOT_FOUND;
          case HT_EMERGENCY_ACCESS_REFUSED -> HttpStatus.CONFLICT;
          case HT_EMERGENCY_ACCESS_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
          default -> HttpStatus.BAD_REQUEST;
        };
    return buildProblem(status, ex.errorCode(), ex.getMessage(), request);
  }

  @ExceptionHandler(HttpMessageNotReadableException.class)
  public ResponseEntity<ProblemDetail> handleUnreadableBody(
      HttpMessageNotReadableException ex, HttpServletRequest request) {
    return buildProblem(
        HttpStatus.BAD_REQUEST,
        ApiErrorCode.HT_INVALID_PARAMETER,
        "The request body is missing, is not JSON, or has a value of the wrong kind",
        request);
  }

  /** From the security filters, which ask for the answer here (Sub-Task 3.6.1). */
  @ExceptionHandler(AuthenticationException.class)
  public ResponseEntity<ProblemDetail> handleNotSignedIn(
      AuthenticationException ex, HttpServletRequest request) {
    return ex instanceof AuthenticationServiceException
        ? buildProblem(
            HttpStatus.SERVICE_UNAVAILABLE,
            ApiErrorCode.HT_SIGN_IN_UNAVAILABLE,
            "The keys of the sign-in service cannot be read",
            request)
        : buildProblem(
            HttpStatus.UNAUTHORIZED,
            ApiErrorCode.HT_NOT_SIGNED_IN,
            "A valid access token is required",
            request);
  }

  /** From the security filters as well (Sub-Task 3.6.2). Says nothing about what is there. */
  @ExceptionHandler(AccessDeniedException.class)
  public ResponseEntity<ProblemDetail> handleNotAllowed(
      AccessDeniedException ex, HttpServletRequest request) {
    return buildProblem(
        HttpStatus.FORBIDDEN,
        ApiErrorCode.HT_NOT_ALLOWED,
        "Your role does not allow this",
        request);
  }

  /** Also from the security filters (Sub-Task 3.6.4): what cannot be recorded does not happen. */
  @ExceptionHandler(AuditUnavailableException.class)
  public ResponseEntity<ProblemDetail> handleAuditUnavailable(
      AuditUnavailableException ex, HttpServletRequest request) {
    return buildProblem(
        HttpStatus.SERVICE_UNAVAILABLE,
        ApiErrorCode.HT_AUDIT_UNAVAILABLE,
        "The audit trail is not available, so restricted data is not either",
        request);
  }

  private static ResponseEntity<ProblemDetail> buildProblem(
      HttpStatus status, ApiErrorCode errorCode, String detail, HttpServletRequest request) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setType(URI.create(errorCode.problemTypeUri()));
    problem.setTitle(errorCode.title());
    if (request != null && request.getRequestURI() != null) {
      problem.setInstance(URI.create(request.getRequestURI()));
    }
    problem.setProperty(PROPERTY_ERROR_CODE, errorCode.name());
    return ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .body(problem);
  }
}
