package io.osvaldas.backoffice.infra.rest.clients;

import static io.osvaldas.backoffice.infra.rest.clients.ActivationPages.DETAILS_REFUSED_PAGE;
import static io.osvaldas.backoffice.infra.rest.clients.ActivationPages.EMAIL_IN_USE_PAGE;
import static io.osvaldas.backoffice.infra.rest.clients.ActivationPages.EXPIRED_LINK_PAGE;
import static io.osvaldas.backoffice.infra.rest.clients.ActivationPages.INVALID_LINK_PAGE;
import static io.osvaldas.backoffice.infra.rest.clients.ActivationPages.UNAVAILABLE_PAGE;
import static org.springframework.core.Ordered.HIGHEST_PRECEDENCE;
import static org.springframework.http.HttpStatus.BAD_REQUEST;
import static org.springframework.http.HttpStatus.CONFLICT;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;
import static org.springframework.http.MediaType.TEXT_HTML_VALUE;

import org.apache.tomcat.util.http.InvalidParameterException;
import org.springframework.core.NestedRuntimeException;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import io.osvaldas.api.exceptions.ApiRequestException;
import io.osvaldas.backoffice.domain.clients.ActivationLinkExpiredException;
import io.osvaldas.backoffice.domain.logins.EmailInUseException;
import io.osvaldas.backoffice.domain.logins.LoginDetailsRefusedException;
import io.osvaldas.backoffice.domain.logins.LoginServiceUnavailableException;
import io.osvaldas.backoffice.infra.exception.ApiExceptionHandler;
import lombok.extern.slf4j.Slf4j;

/**
 * The inherited handlers have to be in the same advice: Spring matches an HTML-only handler to a request that accepts
 * anything, unless a handler without a media type competes with it.
 */
@Slf4j
@Order(HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = ClientActivationController.class)
public class ActivationExceptionHandler extends ApiExceptionHandler {

    /** An unknown client gets the same status and page as a wrong token, so the page doesn't reveal which clients exist. */
    @ExceptionHandler(produces = TEXT_HTML_VALUE)
    public ResponseEntity<String> showLinkPage(ApiRequestException e) {
        return switch (e) {
            case LoginServiceUnavailableException _ -> page(SERVICE_UNAVAILABLE, UNAVAILABLE_PAGE, e);
            case EmailInUseException _ -> page(BAD_REQUEST, EMAIL_IN_USE_PAGE, e);
            case LoginDetailsRefusedException _ -> page(BAD_REQUEST, DETAILS_REFUSED_PAGE, e);
            case ActivationLinkExpiredException _ -> page(BAD_REQUEST, EXPIRED_LINK_PAGE, e);
            default -> page(BAD_REQUEST, INVALID_LINK_PAGE, e);
        };
    }

    @ExceptionHandler(produces = TEXT_HTML_VALUE)
    public ResponseEntity<String> showLinkPage(MissingServletRequestParameterException e) {
        return page(BAD_REQUEST, INVALID_LINK_PAGE, e);
    }

    @ExceptionHandler(produces = TEXT_HTML_VALUE)
    public ResponseEntity<String> showLinkPage(OptimisticLockingFailureException e) {
        return page(CONFLICT, INVALID_LINK_PAGE, e);
    }

    @ExceptionHandler(produces = TEXT_HTML_VALUE)
    public ResponseEntity<String> showLinkPage(InvalidParameterException e) {
        return page(BAD_REQUEST, INVALID_LINK_PAGE, e);
    }

    @ExceptionHandler(produces = TEXT_HTML_VALUE, value = {
        CannotCreateTransactionException.class,
        DataAccessResourceFailureException.class,
        JpaSystemException.class
    })
    public ResponseEntity<String> showUnavailablePage(NestedRuntimeException e) {
        rethrowUnlessDatabaseUnavailable(e);
        return page(SERVICE_UNAVAILABLE, UNAVAILABLE_PAGE, e);
    }

    /** Rethrowing makes Spring fall back to the default error response, as for an undecodable parameter elsewhere. */
    @ExceptionHandler
    public void leaveUnhandled(InvalidParameterException e) {
        throw e;
    }

    private static ResponseEntity<String> page(HttpStatus status, String page, Exception e) {
        log.warn("Activation failed with status {}: {} ({})", status.value(), e.getMessage(), e.getClass().getSimpleName());
        return ResponseEntity.status(status).body(page);
    }

}
