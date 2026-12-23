package io.osvaldas.backoffice.domain.logins;

import static io.osvaldas.api.util.ExceptionMessages.LOGIN_DETAILS_REFUSED;

import io.osvaldas.api.exceptions.BadRequestException;

public class LoginDetailsRefusedException extends BadRequestException {

    public LoginDetailsRefusedException() {
        super(LOGIN_DETAILS_REFUSED);
    }

}
