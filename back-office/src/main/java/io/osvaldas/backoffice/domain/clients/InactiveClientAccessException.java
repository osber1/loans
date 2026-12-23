package io.osvaldas.backoffice.domain.clients;

import static io.osvaldas.api.util.ExceptionMessages.CLIENT_NOT_ACTIVE;
import static org.springframework.http.HttpStatus.FORBIDDEN;

import org.springframework.http.HttpStatus;

import io.osvaldas.api.exceptions.ApiRequestException;

public class InactiveClientAccessException extends ApiRequestException {

    public InactiveClientAccessException() {
        super(CLIENT_NOT_ACTIVE);
    }

    @Override
    public HttpStatus getHttpStatus() {
        return FORBIDDEN;
    }

}
