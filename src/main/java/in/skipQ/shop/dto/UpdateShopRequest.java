package in.skipQ.shop.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Schema(description = "Payload to update an existing shop's profile, address, and GPS coordinates")
public class UpdateShopRequest {

    @Schema(description = "Updated shop display name", example = "Royal Barber & Hair Style")
    private String name;

    @Schema(description = "Updated full street address including city, state, and pincode")
    private String address;

    @DecimalMin(value = "-90.0")
    @DecimalMax(value = "90.0")
    @Schema(description = "Updated latitude coordinate", example = "26.502400")
    private BigDecimal lat;

    @DecimalMin(value = "-180.0")
    @DecimalMax(value = "180.0")
    @Schema(description = "Updated longitude coordinate", example = "83.779100")
    private BigDecimal lng;

    @Schema(description = "Updated contact phone number", example = "9876543210")
    private String phone;

    @Schema(description = "Updated max daily token cap", example = "100")
    private Integer tokenCap;
}
