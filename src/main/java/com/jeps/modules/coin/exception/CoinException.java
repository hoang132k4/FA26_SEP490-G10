package com.jeps.modules.coin.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.BAD_REQUEST)
public class CoinException extends RuntimeException {
    private final HttpStatus status;

    public CoinException(String message) {
        this(HttpStatus.BAD_REQUEST, message);
    }

    public CoinException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }
}
