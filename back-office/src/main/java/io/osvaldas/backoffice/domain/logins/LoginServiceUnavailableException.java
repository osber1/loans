package io.osvaldas.backoffice.domain.logins;

import static io.osvaldas.api.util.ExceptionMessages.LOGIN_SERVICE_UNAVAILABLE;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;

import org.springframework.http.HttpStatus;

import io.osvaldas.api.exceptions.ApiRequestException;

public class LoginServiceUnavailableException extends ApiRequestException {

    public LoginServiceUnavailableException() {
        super(LOGIN_SERVICE_UNAVAILABLE);
    }

    @Override
    public HttpStatus getHttpStatus() {
        return SERVICE_UNAVAILABLE;
    }

}
