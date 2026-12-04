package com.tripagora.participation.controller;

import com.tripagora.common.code.SuccessCode;
import com.tripagora.common.response.ApiResponse;
import com.tripagora.participation.dto.response.ParticipationResponse;
import com.tripagora.participation.service.ParticipationService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "참가 신청")
@RestController
@RequestMapping("/api/participation")
@RequiredArgsConstructor
public class ParticipationController {
    private final ParticipationService participationService;

    @PostMapping("/trips/{tripId}")
    public ApiResponse<ParticipationResponse> applyForTrip(@AuthenticationPrincipal final long userId,
                                                              @PathVariable final long tripId) {
        ParticipationResponse response = participationService.applyForTrip(userId, tripId);
        return ApiResponse.success(SuccessCode.CREATED, response);
    }

    @DeleteMapping("/trips/{tripId}")
    public ApiResponse<Void> cancelParticipation(@AuthenticationPrincipal final long userId,
                                                 @PathVariable final long tripId) {
        participationService.cancelParticipation(userId, tripId);
        return ApiResponse.success(SuccessCode.OK);
    }
}