package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.UnsubscribeAnswer;
import com.creneaulibre.backend.dto.UnsubscribeRecordedResponse;
import com.creneaulibre.backend.service.PublicUnsubscribeService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Unauthenticated: the token of the link sent to the patient acts as a secret. */
@RestController
@RequestMapping("/api/public/unsubscribe/{token}")
public class PublicUnsubscribeController {

    private final PublicUnsubscribeService unsubscriptions;

    public PublicUnsubscribeController(PublicUnsubscribeService unsubscriptions) {
        this.unsubscriptions = unsubscriptions;
    }

    @GetMapping
    public ResponseEntity<UnsubscribeAnswer> get(@PathVariable String token) {
        return respond(unsubscriptions.get(token));
    }

    /** Called by the frontend, and by mail software (RFC 8058). The body is ignored, whatever its type. */
    @PostMapping
    public ResponseEntity<UnsubscribeAnswer> unsubscribe(@PathVariable String token) {
        return respond(unsubscriptions.unsubscribe(token));
    }

    private static ResponseEntity<UnsubscribeAnswer> respond(UnsubscribeAnswer answer) {
        return ResponseEntity.status(answer instanceof UnsubscribeRecordedResponse ? HttpStatus.ACCEPTED : HttpStatus.OK)
                .body(answer);
    }
}
