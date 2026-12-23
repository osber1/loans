package io.osvaldas.backoffice.domain.logins;

import static io.osvaldas.api.util.ExceptionMessages.EMAIL_IN_USE;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

import org.springframework.http.HttpStatus;

import io.osvaldas.api.exceptions.ApiRequestException;

public class EmailInUseException extends ApiRequestException {

    public EmailInUseException() {
        super(EMAIL_IN_USE);
    }

    @Override
    public HttpStatus getHttpStatus() {
        return BAD_REQUEST;
    }

}
