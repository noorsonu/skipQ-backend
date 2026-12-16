package in.skipQ.shop.service;

import in.skipQ.category.model.Category;
import in.skipQ.category.repository.CategoryRepository;
import in.skipQ.common.exception.ResourceNotFoundException;
import in.skipQ.shop.dto.CreateShopRequest;
import in.skipQ.shop.dto.ShopDetailDto;
import in.skipQ.shop.dto.ShopSummaryDto;
import in.skipQ.shop.mapper.ShopMapper;
import in.skipQ.shop.model.Shop;
import in.skipQ.shop.model.ShopHours;
import in.skipQ.shop.repository.ShopHoursRepository;
import in.skipQ.shop.repository.ShopRepository;
import in.skipQ.zone.model.Zone;
import in.skipQ.zone.repository.ZoneRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class ShopServiceImpl implements ShopService {

    private final ShopRepository shopRepository;
    private final ShopHoursRepository shopHoursRepository;
    private final ZoneRepository zoneRepository;
    private final CategoryRepository categoryRepository;
    private final ShopMapper shopMapper;
    private final in.skipQ.ads.service.FeaturedSlotService featuredSlotService;
    private final in.skipQ.review.repository.ReviewRepository reviewRepository;
    private final in.skipQ.user.repository.UserRepository userRepository;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    private void applyRatingStats(UUID shopId, java.util.function.Consumer<Double> setAvg, java.util.function.Consumer<Long> setCount) {
        if (reviewRepository == null || shopId == null) return;
        long count = reviewRepository.countActiveReviewsByShopId(shopId);
        Double avg = count > 0 ? reviewRepository.getAverageStarsByShopId(shopId) : null;
        setCount.accept(count);
        if (count > 0 && avg != null) {
            setAvg.accept(Math.min(5.0, Math.max(1.0, Math.round(avg * 10.0) / 10.0)));
        } else {
            setAvg.accept(0.0);
        }
    }

    private ShopSummaryDto toPopulatedSummaryDto(Shop shop) {
        ShopSummaryDto dto = shopMapper.toSummaryDto(shop);
        applyRatingStats(shop.getId(), dto::setAverageRating, dto::setReviewCount);
        return dto;
    }

    private ShopDetailDto toPopulatedDetailDto(Shop shop, List<ShopHours> hours) {
        ShopDetailDto dto = shopMapper.toDetailDto(shop, hours);
        applyRatingStats(shop.getId(), dto::setAverageRating, dto::setReviewCount);
        return dto;
    }

    @Override
    @Transactional(readOnly = true)
    public List<ShopSummaryDto> discoverShops(UUID zoneId, UUID categoryId, Boolean openOnly, String q) {
        return discoverShops(zoneId, categoryId, openOnly, q, null, null, null, "STATUS");
    }

    @Override
    @Transactional(readOnly = true)
    public List<ShopSummaryDto> discoverShops(UUID zoneId, UUID categoryId, Boolean openOnly, String q,
                                              Double lat, Double lng, Double radiusKm, String sortBy) {
        log.debug("Discovering shops: zoneId={}, categoryId={}, openOnly={}, q={}, lat={}, lng={}, radiusKm={}, sortBy={}",
                zoneId, categoryId, openOnly, q, lat, lng, radiusKm, sortBy);

        List<Shop> shops = shopRepository.searchShops(zoneId, categoryId, openOnly, q);

        java.util.Set<UUID> featuredShopIds = (zoneId != null && featuredSlotService != null)
                ? featuredSlotService.getActiveFeaturedShopIds(zoneId, categoryId)
                : java.util.Collections.emptySet();

        List<ShopSummaryDto> dtos = shops.stream()
                .map(shop -> {
                    ShopSummaryDto dto = toPopulatedSummaryDto(shop);
                    dto.setFeatured(featuredShopIds.contains(shop.getId()));
                    if (lat != null && lng != null && shop.getLat() != null && shop.getLng() != null) {
                        double dist = calculateHaversineKm(lat, lng, shop.getLat().doubleValue(), shop.getLng().doubleValue());
                        dto.setDistanceKm(Math.round(dist * 100.0) / 100.0);
                        if (dist < 1.0) {
                            dto.setDistanceDisplay(Math.round(dist * 1000.0) + " m");
                        } else {
                            dto.setDistanceDisplay(String.format(java.util.Locale.ENGLISH, "%.1f km", dist));
                        }
                    }
                    return dto;
                })
                .filter(dto -> {
                    if (radiusKm != null && radiusKm > 0 && lat != null && lng != null) {
                        return dto.getDistanceKm() != null && dto.getDistanceKm() <= radiusKm;
                    }
                    return true;
                })
                .collect(java.util.stream.Collectors.toCollection(java.util.ArrayList::new));

        if (featuredSlotService != null && !featuredShopIds.isEmpty()) {
            featuredSlotService.recordImpressions(featuredShopIds);
        }

        // BRD Rule: A boost lifts to the top position (BRD Section 21)
        java.util.Comparator<ShopSummaryDto> featuredFirst = java.util.Comparator.comparing(
                (ShopSummaryDto s) -> Boolean.TRUE.equals(s.getFeatured()),
                java.util.Comparator.reverseOrder()
        );

        // Sort results
        String sort = (sortBy == null) ? "STATUS" : sortBy.trim().toUpperCase();
        switch (sort) {
            case "DISTANCE" -> dtos.sort(featuredFirst.thenComparing(
                    ShopSummaryDto::getDistanceKm,
                    java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
            case "CROWD" -> dtos.sort(featuredFirst.thenComparing(
                    ShopSummaryDto::getCrowdLevel,
                    java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))
                    .thenComparing(ShopSummaryDto::getDistanceKm, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
            default -> dtos.sort(featuredFirst.thenComparingInt(
                    (ShopSummaryDto s) -> getStatusPriority(s.getStatus()))
                    .thenComparing(ShopSummaryDto::getCrowdLevel, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder()))
                    .thenComparing(ShopSummaryDto::getDistanceKm, java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
        }

        return dtos;
    }

    private int getStatusPriority(in.skipQ.shop.model.ShopStatus status) {
        if (status == null) return 5;
        return switch (status) {
            case OPEN -> 1;
            case BUSY -> 2;
            case PAUSED -> 3;
            case CLOSED -> 4;
        };
    }

    private double calculateHaversineKm(double lat1, double lon1, double lat2, double lon2) {
        final double EARTH_RADIUS_KM = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double rLat1 = Math.toRadians(lat1);
        double rLat2 = Math.toRadians(lat2);

        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                 + Math.cos(rLat1) * Math.cos(rLat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }

    @Override
    @Transactional(readOnly = true)
    public ShopDetailDto getShopById(UUID id) {
        log.debug("Fetching shop detail for id={}", id);
        Shop shop = shopRepository.findByIdWithDetails(id)
                .orElseThrow(() -> new ResourceNotFoundException("Shop", "id", id));
        List<ShopHours> hours = shopHoursRepository.findByShopIdOrderByWeekdayAsc(shop.getId());
        return toPopulatedDetailDto(shop, hours);
    }

    @Override
    @Transactional(readOnly = true)
    public ShopDetailDto getShopBySlug(String slug) {
        log.debug("Fetching shop detail for slug={}", slug);
        Shop shop = shopRepository.findBySlugWithDetails(slug.trim().toLowerCase())
                .orElseThrow(() -> new ResourceNotFoundException("Shop", "slug", slug));
        List<ShopHours> hours = shopHoursRepository.findByShopIdOrderByWeekdayAsc(shop.getId());
        return toPopulatedDetailDto(shop, hours);
    }

    @Override
    @Transactional
    public ShopDetailDto createShop(CreateShopRequest request) {
        return createShop(request, null);
    }

    @Override
    @Transactional
    public ShopDetailDto createShop(CreateShopRequest request, in.skipQ.user.model.User currentUser) {
        log.info("Creating new shop: {} in zone: {}", request.getName(), request.getZoneId());

        String cleanPhone = null;
        if (request.getPhone() != null && !request.getPhone().isBlank()) {
            String digits = request.getPhone().replaceAll("\\D", "");
            if (digits.length() >= 10) {
                cleanPhone = digits.substring(digits.length() - 10);
            }
        }

        // Prevent duplicate shops with the same mobile number
        if (cleanPhone != null && !shopRepository.findByPhoneContaining(cleanPhone).isEmpty()) {
            throw new in.skipQ.common.exception.DuplicateResourceException(
                    "A shop is already registered with mobile number +91 " + cleanPhone + ". Please sign in to your existing shop.");
        }
        // Prevent duplicate shop with same name for the same owner (e.g. double-submit)
        if (currentUser != null && request.getName() != null) {
            String reqName = request.getName().trim();
            boolean sameOwnerDuplicate = shopRepository.findByOwnerId(currentUser.getId()).stream()
                    .anyMatch(s -> s.getName() != null && s.getName().trim().equalsIgnoreCase(reqName));
            if (sameOwnerDuplicate) {
                throw new in.skipQ.common.exception.DuplicateResourceException(
                        "Shop '" + reqName + "' is already registered on your account.");
            }
        }

        Zone zone = null;
        if (request.getZoneId() != null) {
            zone = zoneRepository.findById(request.getZoneId()).orElse(null);
        }
        if (zone == null) {
            zone = zoneRepository.findAll().stream().findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException("Zone", "default", "No active zones configured in platform"));
        }

        Category category = null;
        if (request.getCategoryId() != null) {
            category = categoryRepository.findById(request.getCategoryId()).orElse(null);
        }
        if (category == null) {
            category = categoryRepository.findAll().stream().findFirst()
                    .orElseThrow(() -> new ResourceNotFoundException("Category", "default", "No active categories configured in platform"));
        }

        Shop shop = shopMapper.toEntity(request, zone, category);
        if (shop.getStrikes() == null) shop.setStrikes(0);
        if (shop.getTokenCap() == null) shop.setTokenCap(100);
        if (shop.getCrowdLevel() == null) shop.setCrowdLevel(1);
        if (shop.getVerified() == null) shop.setVerified(false);
        if (shop.getActive() == null) shop.setActive(true);
        if (shop.getStatus() == null) shop.setStatus(in.skipQ.shop.model.ShopStatus.OPEN);

        if (cleanPhone != null) {
            shop.setPhone(cleanPhone);
        }

        if (currentUser != null && userRepository != null) {
            in.skipQ.user.model.User managedOwner = userRepository.findById(currentUser.getId()).orElse(currentUser);
            boolean ownerUpdated = false;
            if (managedOwner.getRole() == in.skipQ.user.model.UserRole.CUSTOMER) {
                managedOwner.setRole(in.skipQ.user.model.UserRole.SHOP_OWNER);
                ownerUpdated = true;
            }
            if ((managedOwner.getPhone() == null || managedOwner.getPhone().isBlank())
                    && cleanPhone != null
                    && !userRepository.existsByPhone(cleanPhone)) {
                managedOwner.setPhone(cleanPhone);
                ownerUpdated = true;
            }
            if (ownerUpdated) {
                managedOwner = userRepository.save(managedOwner);
            }
            shop.setOwner(managedOwner);
        } else if (cleanPhone != null && userRepository != null) {
            userRepository.findByPhone(cleanPhone).ifPresent(shop::setOwner);
        }

        // Ensure unique slug if collision occurs
        if (shop.getSlug() == null || shop.getSlug().isBlank()) {
            shop.setSlug("shop-" + UUID.randomUUID().toString().substring(0, 8));
        } else if (shopRepository.existsBySlug(shop.getSlug())) {
            shop.setSlug(shop.getSlug() + "-" + UUID.randomUUID().toString().substring(0, 6));
        }

        Shop savedShop = shopRepository.save(shop);
        log.info("Shop registered successfully with id: {}", savedShop.getId());
        return toPopulatedDetailDto(savedShop, List.of());
    }

    @Override
    @Transactional(readOnly = true)
    public List<ShopSummaryDto> getShopsByPhone(String phone) {
        String clean = phone.replaceAll("\\D", "");
        if (clean.length() > 10) clean = clean.substring(clean.length() - 10);
        List<Shop> shops = shopRepository.findByPhoneContaining(clean);
        return shops.stream().map(this::toPopulatedSummaryDto).toList();
    }

    @Override
    @Transactional
    public ShopDetailDto updateShopServices(UUID shopId, String servicesJson, in.skipQ.user.model.User currentUser) {
        Shop shop = shopRepository.findByIdWithDetails(shopId)
                .orElseThrow(() -> new ResourceNotFoundException("Shop", "id", shopId));
        if (currentUser != null && shop.getOwner() != null
                && !shop.getOwner().getId().equals(currentUser.getId())
                && currentUser.getRole() != in.skipQ.user.model.UserRole.ADMIN) {
            throw new in.skipQ.common.exception.ForbiddenException("You are not authorized to update services for this shop.");
        }
        shop.setServicesJson(servicesJson);
        Shop saved = shopRepository.save(shop);
        List<ShopHours> hours = shopHoursRepository.findByShopIdOrderByWeekdayAsc(saved.getId());
        return toPopulatedDetailDto(saved, hours);
    }

    @Override
    @Transactional
    public ShopDetailDto updateShopPhotos(UUID shopId, String photosJson, in.skipQ.user.model.User currentUser) {
        Shop shop = shopRepository.findByIdWithDetails(shopId)
                .orElseThrow(() -> new ResourceNotFoundException("Shop", "id", shopId));
        if (currentUser != null && shop.getOwner() != null
                && !shop.getOwner().getId().equals(currentUser.getId())
                && currentUser.getRole() != in.skipQ.user.model.UserRole.ADMIN) {
            throw new in.skipQ.common.exception.ForbiddenException("You are not authorized to update photos for this shop.");
        }
        shop.setPhotosJson(photosJson);
        Shop saved = shopRepository.save(shop);
        List<ShopHours> hours = shopHoursRepository.findByShopIdOrderByWeekdayAsc(saved.getId());
        return toPopulatedDetailDto(saved, hours);
    }

    @Override
    @Transactional
    public ShopDetailDto updateShopStations(UUID shopId, String stationsJson) {
        Shop shop = shopRepository.findByIdWithDetails(shopId)
                .orElseThrow(() -> new ResourceNotFoundException("Shop", "id", shopId));
        shop.setStationsJson(stationsJson);
        Shop saved = shopRepository.save(shop);
        List<ShopHours> hours = shopHoursRepository.findByShopIdOrderByWeekdayAsc(saved.getId());
        return toPopulatedDetailDto(saved, hours);
    }

    @Override
    @Transactional(readOnly = true)
    public java.util.Map<String, Object> staffChairLogin(String phone, String pin) {
        String cleanPhone = phone != null ? phone.replaceAll("\\D", "") : "";
        if (cleanPhone.length() >= 10) {
            cleanPhone = cleanPhone.substring(cleanPhone.length() - 10);
        }
        String cleanPin = pin != null ? pin.trim() : "";
        if (cleanPhone.length() != 10 || cleanPin.isEmpty()) {
            throw new in.skipQ.common.exception.BadRequestException("Please enter a valid 10-digit mobile number and 4-digit PIN.");
        }

        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        for (Shop shop : shopRepository.findAll()) {
            String raw = shop.getStationsJson();
            if (raw == null || raw.isBlank()) continue;
            try {
                java.util.List<java.util.Map<String, Object>> list = mapper.readValue(
                        raw,
                        new com.fasterxml.jackson.core.type.TypeReference<java.util.List<java.util.Map<String, Object>>>() {}
                );
                for (int i = 0; i < list.size(); i++) {
                    java.util.Map<String, Object> st = list.get(i);
                    Object activeObj = st.get("active");
                    if (activeObj instanceof Boolean && !((Boolean) activeObj)) continue;
                    String stPhone = st.get("staffPhone") != null ? String.valueOf(st.get("staffPhone")).replaceAll("\\D", "") : "";
                    if (stPhone.length() >= 10) stPhone = stPhone.substring(stPhone.length() - 10);
                    String stPin = st.get("pin") != null ? String.valueOf(st.get("pin")).trim() : String.valueOf(1001 + i);
                    if (cleanPhone.equals(stPhone) && cleanPin.equals(stPin)) {
                        List<ShopHours> hours = shopHoursRepository.findByShopIdOrderByWeekdayAsc(shop.getId());
                        ShopDetailDto dto = toPopulatedDetailDto(shop, hours);
                        java.util.Map<String, Object> resp = new java.util.HashMap<>();
                        resp.put("shop", dto);
                        resp.put("chair", st);
                        return resp;
                    }
                }
            } catch (Exception ignored) { }
        }
        throw new in.skipQ.common.exception.UnauthorizedException("Invalid staff mobile number or 4-digit PIN.");
    }

    @Override
    @Transactional
    public ShopDetailDto updateShop(UUID shopId, in.skipQ.shop.dto.UpdateShopRequest request, in.skipQ.user.model.User currentUser) {
        Shop shop = shopRepository.findByIdWithDetails(shopId)
                .orElseThrow(() -> new ResourceNotFoundException("Shop", "id", shopId));
        if (currentUser != null && shop.getOwner() != null
                && !shop.getOwner().getId().equals(currentUser.getId())
                && currentUser.getRole() != in.skipQ.user.model.UserRole.ADMIN) {
            throw new in.skipQ.common.exception.ForbiddenException("You are not authorized to update this shop.");
        }
        if (request != null) {
            if (request.getName() != null && !request.getName().isBlank()) {
                shop.setName(request.getName().trim());
            }
            if (request.getAddress() != null && !request.getAddress().isBlank()) {
                shop.setAddress(request.getAddress().trim());
            }
            if (request.getLat() != null) {
                shop.setLat(request.getLat());
            }
            if (request.getLng() != null) {
                shop.setLng(request.getLng());
            }
            if (request.getPhone() != null && !request.getPhone().isBlank()) {
                String digits = request.getPhone().replaceAll("\\D", "");
                if (digits.length() >= 10) {
                    shop.setPhone(digits.substring(digits.length() - 10));
                }
            }
            if (request.getTokenCap() != null && request.getTokenCap() > 0) {
                shop.setTokenCap(request.getTokenCap());
            }
        }
        Shop saved = shopRepository.save(shop);
        List<ShopHours> hours = shopHoursRepository.findByShopIdOrderByWeekdayAsc(saved.getId());
        return toPopulatedDetailDto(saved, hours);
    }
}
