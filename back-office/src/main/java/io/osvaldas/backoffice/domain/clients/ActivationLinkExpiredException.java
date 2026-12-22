package io.osvaldas.backoffice.domain.clients;

import static io.osvaldas.api.util.ExceptionMessages.ACTIVATION_LINK_INVALID;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

import org.springframework.http.HttpStatus;

import io.osvaldas.api.exceptions.ApiRequestException;

public class ActivationLinkExpiredException extends ApiRequestException {

    public ActivationLinkExpiredException() {
        super(ACTIVATION_LINK_INVALID);
    }

    @Override
    public HttpStatus getHttpStatus() {
        return BAD_REQUEST;
    }

}
