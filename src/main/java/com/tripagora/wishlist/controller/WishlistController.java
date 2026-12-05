package com.tripagora.wishlist.controller;

import com.tripagora.common.code.SuccessCode;
import com.tripagora.common.response.ApiResponse;
import com.tripagora.trip.dto.response.TripListResponse;
import com.tripagora.wishlist.service.WishlistService;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@Tag(name = "위시리스트")
@RestController
@RequestMapping("/api/wishlist")
@RequiredArgsConstructor
public class WishlistController {
    private final WishlistService wishlistService;

    @GetMapping
    public ApiResponse<TripListResponse> getMyWishlist(@AuthenticationPrincipal final long userId,
                                                          @PageableDefault(size = 10) Pageable pageable) {
        TripListResponse response = wishlistService.getMyWishlist(userId, pageable);
        return ApiResponse.success(SuccessCode.OK, response);
    }

    @PostMapping("/{tripId}")
    public ApiResponse<Void> addTripToWishlist(@AuthenticationPrincipal final long userId,
                                                  @PathVariable final long tripId) {
        wishlistService.addTripToWishlist(userId, tripId);
        return ApiResponse.success(SuccessCode.CREATED);
    }

    @DeleteMapping("/{tripId}")
    public ApiResponse<Void> removeTripFromWishlist(@AuthenticationPrincipal final long userId,
                                                       @PathVariable final long tripId) {
        wishlistService.removeTripFromWishlist(userId, tripId);
        return ApiResponse.success(SuccessCode.OK);
    }
}