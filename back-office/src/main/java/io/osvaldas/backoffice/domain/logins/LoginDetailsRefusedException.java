package io.osvaldas.backoffice.domain.logins;

import static io.osvaldas.api.util.ExceptionMessages.LOGIN_DETAILS_REFUSED;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

import org.springframework.http.HttpStatus;

import io.osvaldas.api.exceptions.ApiRequestException;

public class LoginDetailsRefusedException extends ApiRequestException {

    public LoginDetailsRefusedException() {
        super(LOGIN_DETAILS_REFUSED);
    }

    @Override
    public HttpStatus getHttpStatus() {
        return BAD_REQUEST;
    }

}
