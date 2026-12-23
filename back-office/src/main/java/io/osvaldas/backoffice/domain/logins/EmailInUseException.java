package io.osvaldas.backoffice.domain.logins;

import static io.osvaldas.api.util.ExceptionMessages.EMAIL_IN_USE;

import io.osvaldas.api.exceptions.BadRequestException;

public class EmailInUseException extends BadRequestException {

    public EmailInUseException() {
        super(EMAIL_IN_USE);
    }

}
