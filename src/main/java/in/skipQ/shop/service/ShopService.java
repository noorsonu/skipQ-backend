package in.skipQ.shop.service;

import in.skipQ.shop.dto.CreateShopRequest;
import in.skipQ.shop.dto.ShopDetailDto;
import in.skipQ.shop.dto.ShopSummaryDto;
import in.skipQ.shop.dto.UpdateShopRequest;

import java.util.List;
import java.util.UUID;

public interface ShopService {

    List<ShopSummaryDto> discoverShops(UUID zoneId, UUID categoryId, Boolean openOnly, String q);

    List<ShopSummaryDto> discoverShops(UUID zoneId, UUID categoryId, Boolean openOnly, String q,
                                       Double lat, Double lng, Double radiusKm, String sortBy);

    ShopDetailDto getShopById(UUID id);

    ShopDetailDto getShopBySlug(String slug);

    ShopDetailDto createShop(CreateShopRequest request);

    ShopDetailDto createShop(CreateShopRequest request, in.skipQ.user.model.User owner);

    List<ShopSummaryDto> getShopsByPhone(String phone);

    ShopDetailDto updateShopServices(UUID shopId, String servicesJson, in.skipQ.user.model.User currentUser);

    ShopDetailDto updateShopPhotos(UUID shopId, String photosJson, in.skipQ.user.model.User currentUser);

    ShopDetailDto updateShopStations(UUID shopId, String stationsJson);

    java.util.Map<String, Object> staffChairLogin(String phone, String pin);

    ShopDetailDto updateShop(UUID shopId, UpdateShopRequest request, in.skipQ.user.model.User currentUser);
}
