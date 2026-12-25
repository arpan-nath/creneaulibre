package com.creneaulibre.backend.calendar;

import java.time.Instant;

/** @param summary unescaped, or null without SUMMARY */
record IcsEvent(Instant startsAt, Instant endsAt, String summary) {
}
