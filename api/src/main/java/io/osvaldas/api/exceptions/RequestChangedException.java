package io.osvaldas.api.exceptions;

import static org.springframework.http.HttpStatus.UNPROCESSABLE_CONTENT;

import org.springframework.http.HttpStatus;

public class RequestChangedException extends ApiRequestException {

    public RequestChangedException(String message) {
        super(message);
    }

    @Override
    public HttpStatus getHttpStatus() {
        return UNPROCESSABLE_CONTENT;
    }
}
