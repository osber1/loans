package io.osvaldas.backoffice.domain.clients;

import static io.osvaldas.api.util.ExceptionMessages.ACTIVATION_LINK_INVALID;

import io.osvaldas.api.exceptions.BadRequestException;

public class ActivationLinkExpiredException extends BadRequestException {

    public ActivationLinkExpiredException() {
        super(ACTIVATION_LINK_INVALID);
    }

}
