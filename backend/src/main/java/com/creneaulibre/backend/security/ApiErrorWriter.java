package com.creneaulibre.backend.security;

import com.creneaulibre.backend.dto.ApiError;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;

/** Écrit { code, message } depuis les filtres, hors de portée de @RestControllerAdvice. */
@Component
class ApiErrorWriter {

    private final ObjectMapper objectMapper;

    ApiErrorWriter(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    void write(ServerHttpResponse response, HttpStatus status, String code, String message) throws IOException {
        response.setStatusCode(status);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        response.getBody().write(objectMapper.writeValueAsBytes(new ApiError(code, message)));
        response.flush();
    }
}
