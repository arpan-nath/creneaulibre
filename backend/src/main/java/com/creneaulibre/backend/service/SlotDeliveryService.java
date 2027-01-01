package com.creneaulibre.backend.service;

import com.creneaulibre.backend.dto.SlotDeliveriesResponse;
import com.creneaulibre.backend.dto.SlotDeliveriesResponse.Item;
import com.creneaulibre.backend.dto.SlotDeliveriesResponse.Recipient;
import com.creneaulibre.backend.dto.SlotDeliveriesResponse.Summary;
import com.creneaulibre.backend.repository.SlotRepository;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Clinic-scoped delivery status lookup for a slot's outbound notifications. */
@Service
public class SlotDeliveryService {

    private final SlotRepository slots;
    private final JdbcTemplate jdbc;

    public SlotDeliveryService(SlotRepository slots, JdbcTemplate jdbc) {
        this.slots = slots;
        this.jdbc = jdbc;
    }

    /**
     * @throws ApiException 404 if the slot does not exist or belongs to another clinic (Rule 3)
     */
    @Transactional(readOnly = true)
    public SlotDeliveriesResponse listForSlot(Long clinicId, Long slotId) {
        slots.findByIdAndClinicId(slotId, clinicId)
                .orElseThrow(() -> ApiException.notFound("Créneau introuvable."));

        List<Item> items = jdbc.query("""
                SELECT o.id, o.channel, o.status, o.delivery_status, o.delivery_error_code, o.last_error_code,
                       o.updated_at, o.delivered_at,
                       w.patient_name, w.patient_phone, w.patient_email
                FROM notification_outbox o
                JOIN slot_offers so ON so.id = o.offer_id
                JOIN waitlist_entries w ON w.id = so.waitlist_entry_id
                WHERE so.slot_id = ? AND o.clinic_id = ?
                ORDER BY o.created_at DESC, o.id DESC""",
                (rs, row) -> {
                    long id = rs.getLong("id");
                    String channel = rs.getString("channel");
                    String outboxStatus = rs.getString("status");
                    String deliveryStatus = rs.getString("delivery_status");
                    String mapped = mapStatus(channel, outboxStatus, deliveryStatus);
                    // One format only: the numeric code of the carrier (e.g. "30003"), absent otherwise.
                    String carrierCode = rs.getString("delivery_error_code");
                    String errorCode = "FAILED".equals(mapped) && carrierCode != null
                            && CARRIER_ERROR_CODE.matcher(carrierCode).matches() ? carrierCode : null;
                    Instant updatedAt = latestInstant(
                            toInstant(rs.getObject("updated_at", LocalDateTime.class)),
                            toInstant(rs.getObject("delivered_at", LocalDateTime.class)));
                    String displayName = rs.getString("patient_name");
                    String masked = "SMS".equals(channel)
                            ? ContactMasker.maskPhone(rs.getString("patient_phone"))
                            : ContactMasker.maskEmail(rs.getString("patient_email"));
                    return new Item(id, channel, new Recipient(displayName, masked), mapped, updatedAt, errorCode);
                },
                slotId, clinicId);

        int pending = 0;
        int sent = 0;
        int delivered = 0;
        int failed = 0;
        for (Item item : items) {
            switch (item.status()) {
                case "PENDING" -> pending++;
                case "SENT" -> sent++;
                case "DELIVERED" -> delivered++;
                case "FAILED" -> failed++;
                default -> {
                    // CANCELLED is listed in items, not counted in active delivery summary buckets.
                }
            }
        }
        return new SlotDeliveriesResponse(new Summary(pending, sent, delivered, failed), items);
    }

    private static final java.util.regex.Pattern CARRIER_ERROR_CODE = java.util.regex.Pattern.compile("^[0-9]{1,8}$");

    static String mapStatus(String channel, String outboxStatus, String deliveryStatus) {
        if (outboxStatus == null) {
            return "PENDING";
        }
        return switch (outboxStatus) {
            case "CANCELLED" -> "CANCELLED";
            case "FAILED" -> "FAILED";
            case "PENDING" -> "PENDING";
            case "SENT" -> {
                // Email stays at SENT once accepted by Resend (Resend webhooks are out of scope).
                if ("EMAIL".equals(channel)) {
                    yield "SENT";
                }
                if ("DELIVERED".equals(deliveryStatus)) {
                    yield "DELIVERED";
                }
                if ("UNDELIVERED".equals(deliveryStatus) || "FAILED".equals(deliveryStatus)) {
                    yield "FAILED";
                }
                yield "SENT";
            }
            default -> "PENDING";
        };
    }

    private static Instant toInstant(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static Instant latestInstant(Instant a, Instant b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return b.isAfter(a) ? b : a;
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) {
            return a;
        }
        return b != null && !b.isBlank() ? b : null;
    }
}
