package com.jeps.modules.coin.exception;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice(assignableTypes = {
        com.jeps.modules.coin.controller.CoinController.class
})
public class CoinExceptionHandler {
    @ExceptionHandler(CoinException.class)
    public ResponseEntity<Map<String, Object>> handleCoinException(CoinException exception) {
        return ResponseEntity.status(exception.getStatus())
                .body(Map.of("error", "COIN_OPERATION_FAILED", "message", exception.getMessage()));
    }
}
