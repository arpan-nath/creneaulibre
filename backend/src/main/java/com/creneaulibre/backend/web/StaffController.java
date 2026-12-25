package com.creneaulibre.backend.web;

import com.creneaulibre.backend.dto.InviteStaffRequest;
import com.creneaulibre.backend.dto.StaffInvitationDto;
import com.creneaulibre.backend.dto.StaffResponse;
import com.creneaulibre.backend.security.TokenService;
import com.creneaulibre.backend.service.StaffService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Access to {clinicId}, and the OWNER role for POST and DELETE, are checked beforehand by SecurityConfig. */
@RestController
@RequestMapping("/api/clinics/{clinicId}/staff")
public class StaffController {

    private final StaffService staff;

    public StaffController(StaffService staff) {
        this.staff = staff;
    }

    @GetMapping
    public StaffResponse list(@PathVariable Long clinicId, Authentication authentication) {
        return staff.list(clinicId, TokenService.isOwner(authentication));
    }

    @PostMapping("/invitations")
    @ResponseStatus(HttpStatus.CREATED)
    public StaffInvitationDto invite(@PathVariable Long clinicId, @Valid @RequestBody InviteStaffRequest request) {
        return staff.invite(clinicId, request);
    }

    @DeleteMapping("/invitations/{invitationId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revoke(@PathVariable Long clinicId, @PathVariable Long invitationId) {
        staff.revoke(clinicId, invitationId);
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable Long clinicId, @PathVariable Long userId, @AuthenticationPrincipal Jwt jwt) {
        staff.removeMember(clinicId, userId, Long.valueOf(jwt.getSubject()));
    }
}
