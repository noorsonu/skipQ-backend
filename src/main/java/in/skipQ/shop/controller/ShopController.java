package in.skipQ.shop.controller;

import in.skipQ.common.dto.ApiResponse;
import in.skipQ.shop.dto.CreateShopRequest;
import in.skipQ.shop.dto.ShopDetailDto;
import in.skipQ.shop.dto.ShopSummaryDto;
import in.skipQ.shop.dto.UpdateShopRequest;
import in.skipQ.shop.service.ShopService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/shops")
@RequiredArgsConstructor
@Tag(name = "M1 Discovery - Shops", description = "Shop Discovery, Search & Registration APIs (BRD FR-104, FR-105, FR-106, Section 30)")
public class ShopController {

    private final ShopService shopService;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    @GetMapping
    @Operation(summary = "Discover shops with geolocation, filters and search", description = """
            Returns active shops filtered by zone, category, open-only toggle, text search query, and GPS coordinates.
            Supports distance calculation (Haversine) and sorting by STATUS, DISTANCE, or CROWD (BRD FR-104, FR-105, Section 12).
            """)
    public ResponseEntity<ApiResponse<List<ShopSummaryDto>>> discoverShops(
            @Parameter(description = "Zone UUID (optional if lat/lng are provided)") @RequestParam(required = false) UUID zoneId,
            @Parameter(description = "Category UUID (optional)") @RequestParam(required = false) UUID categoryId,
            @Parameter(description = "Filter only open shops (default: false to view all, true for open-only)") @RequestParam(required = false, defaultValue = "false") Boolean openOnly,
            @Parameter(description = "Search query for shop name, address, or category name") @RequestParam(required = false) String q,
            @Parameter(description = "User latitude for distance calculation (optional)", example = "26.886000") @RequestParam(required = false) Double lat,
            @Parameter(description = "User longitude for distance calculation (optional)", example = "80.995000") @RequestParam(required = false) Double lng,
            @Parameter(description = "Filter radius in kilometers (optional, requires lat/lng)", example = "5.0") @RequestParam(required = false) Double radiusKm,
            @Parameter(description = "Sorting criteria: STATUS, DISTANCE, CROWD (default: STATUS)", example = "DISTANCE") @RequestParam(required = false, defaultValue = "STATUS") String sortBy) {

        if (zoneId == null && (lat == null || lng == null)) {
            throw new in.skipQ.common.exception.BadRequestException(
                    "Either zoneId or both lat and lng must be provided for shop discovery");
        }

        List<ShopSummaryDto> shops = shopService.discoverShops(zoneId, categoryId, openOnly, q, lat, lng, radiusKm,
                sortBy);
        return ResponseEntity.ok(ApiResponse.ok(shops, "Shops fetched successfully"));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get shop detail by UUID", description = "Returns full shop detail including zone, category, operating hours and crowd info (BRD FR-110)")
    public ResponseEntity<ApiResponse<ShopDetailDto>> getShopById(@PathVariable UUID id) {
        ShopDetailDto shop = shopService.getShopById(id);
        return ResponseEntity.ok(ApiResponse.ok(shop));
    }

    @GetMapping("/slug/{slug}")
    @Operation(summary = "Get shop detail by slug", description = "Returns full shop detail via URL-friendly slug (BRD FR-110)")
    public ResponseEntity<ApiResponse<ShopDetailDto>> getShopBySlug(@PathVariable String slug) {
        ShopDetailDto shop = shopService.getShopBySlug(slug);
        return ResponseEntity.ok(ApiResponse.ok(shop));
    }

    @PostMapping
    @Operation(summary = "Register / Onboard a new shop", description = "Onboard a new shop into a zone and category (BRD M6 / Section 17)")
    public ResponseEntity<ApiResponse<ShopDetailDto>> createShop(
            @Valid @RequestBody CreateShopRequest request,
            @org.springframework.security.core.annotation.AuthenticationPrincipal in.skipQ.user.model.User currentUser) {
        ShopDetailDto createdShop = shopService.createShop(request, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.ok(createdShop, "Shop registered successfully"));
    }

    @GetMapping("/by-phone/{phone}")
    @Operation(summary = "Get shops registered by phone number", description = "Fetches all shops registered under a specific phone number for instant login")
    public ResponseEntity<ApiResponse<List<ShopSummaryDto>>> getShopsByPhone(@PathVariable String phone) {
        List<ShopSummaryDto> shops = shopService.getShopsByPhone(phone);
        return ResponseEntity.ok(ApiResponse.ok(shops, "Shops fetched for phone successfully"));
    }

    @PutMapping("/{shopId}/services")
    @Operation(summary = "Save merchant rate card & service prices", description = "Persists the shopkeeper's active service menu, prices, and durations so all customer devices see live prices")
    public ResponseEntity<ApiResponse<ShopDetailDto>> updateShopServices(
            @PathVariable UUID shopId,
            @RequestBody java.util.Map<String, Object> body,
            @org.springframework.security.core.annotation.AuthenticationPrincipal in.skipQ.user.model.User currentUser) {
        String servicesJson = "[]";
        Object raw = body != null ? body.get("services") : null;
        if (raw instanceof String str) {
            servicesJson = str;
        } else if (raw != null) {
            try {
                servicesJson = objectMapper.writeValueAsString(raw);
            } catch (Exception e) {
                throw new in.skipQ.common.exception.BadRequestException("Invalid services payload format");
            }
        }
        ShopDetailDto updated = shopService.updateShopServices(shopId, servicesJson, currentUser);
        return ResponseEntity.ok(ApiResponse.ok(updated, "Shop rate card & service prices updated successfully"));
    }

    @PutMapping("/{shopId}/photos")
    @Operation(summary = "Save shopkeeper showcase & cover photos", description = "Persists the shopkeeper's uploaded photos so all customers see authentic store photos")
    public ResponseEntity<ApiResponse<ShopDetailDto>> updateShopPhotos(
            @PathVariable UUID shopId,
            @RequestBody java.util.Map<String, Object> body,
            @org.springframework.security.core.annotation.AuthenticationPrincipal in.skipQ.user.model.User currentUser) {
        String photosJson = "[]";
        Object raw = body != null ? body.get("photos") : null;
        if (raw instanceof String str) {
            photosJson = str;
        } else if (raw != null) {
            try {
                photosJson = objectMapper.writeValueAsString(raw);
            } catch (Exception e) {
                throw new in.skipQ.common.exception.BadRequestException("Invalid photos payload format");
            }
        }
        ShopDetailDto updated = shopService.updateShopPhotos(shopId, photosJson, currentUser);
        return ResponseEntity.ok(ApiResponse.ok(updated, "Shop showcase photos updated successfully"));
    }

    @PutMapping("/{shopId}/stations")
    @Operation(summary = "Save shop counters/chairs, staff phones, PINs, and attendance", description = "Persists chair stations JSON for multi-device staff login and live status.")
    public ResponseEntity<ApiResponse<ShopDetailDto>> updateShopStations(
            @PathVariable UUID shopId,
            @RequestBody java.util.Map<String, Object> body) {
        String stationsJson = "[]";
        Object raw = body != null ? body.get("stations") : null;
        if (raw instanceof String str) {
            stationsJson = str;
        } else if (raw != null) {
            try {
                stationsJson = objectMapper.writeValueAsString(raw);
            } catch (Exception e) {
                throw new in.skipQ.common.exception.BadRequestException("Invalid stations payload format");
            }
        }
        ShopDetailDto updated = shopService.updateShopStations(shopId, stationsJson);
        return ResponseEntity.ok(ApiResponse.ok(updated, "Shop stations updated successfully"));
    }

    @PostMapping("/staff-login")
    @Operation(summary = "Staff / Chair self-login by mobile number and 4-digit PIN")
    public ResponseEntity<ApiResponse<java.util.Map<String, Object>>> staffChairLogin(
            @RequestBody java.util.Map<String, String> body) {
        String phone = body != null ? body.get("phone") : "";
        String pin = body != null ? body.get("pin") : "";
        java.util.Map<String, Object> result = shopService.staffChairLogin(phone, pin);
        return ResponseEntity.ok(ApiResponse.ok(result, "Staff login successful"));
    }

    @PutMapping("/{shopId}")
    @Operation(summary = "Update shop profile, address and GPS coordinates", description = "Persists updated shop name, full address, latitude/longitude, phone, and token cap in PostgreSQL")
    public ResponseEntity<ApiResponse<ShopDetailDto>> updateShop(
            @PathVariable UUID shopId,
            @Valid @RequestBody UpdateShopRequest request,
            @org.springframework.security.core.annotation.AuthenticationPrincipal in.skipQ.user.model.User currentUser) {
        ShopDetailDto updated = shopService.updateShop(shopId, request, currentUser);
        return ResponseEntity.ok(ApiResponse.ok(updated, "Shop details updated successfully"));
    }
}
