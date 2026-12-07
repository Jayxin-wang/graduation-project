package com.hefengji.address;

import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.List;

/** 请求与返回白名单；不会接受客户端传来的 userId 或用户实体作为地址归属。 */
public final class AddressDtos {
    private AddressDtos() {}
    // expectedUserId 仅用于发现弹窗打开后发生的账号切换，真正归属由登录 Cookie 决定。
    public record OwnerRequest(@NotNull @Positive Long expectedUserId) {}
    public record SaveRequest(
            @NotNull @Positive Long expectedUserId,
            @NotBlank(message = "请填写收货人") @Size(max = 30, message = "收货人最多 30 个字") String recipient,
            @NotBlank(message = "请填写手机号") @Pattern(regexp = "^1[0-9]{10}$", message = "请输入 11 位手机号") String phone,
            @NotBlank(message = "请选择省份") @Size(max = 40, message = "省份过长") String province,
            @NotBlank(message = "请选择城市") @Size(max = 40, message = "城市过长") String city,
            @NotBlank(message = "请填写区县") @Size(max = 40, message = "区县最多 40 个字") String district,
            @NotBlank(message = "请填写详细地址") @Size(max = 160, message = "详细地址最多 160 个字") String detailAddress,
            @NotNull @Pattern(regexp = "|家|公司|学校|其他", message = "请选择有效的地址标签") String label,
            boolean defaultAddress) {}
    public record AddressView(Long id, String recipient, String phone, String province, String city,
                              String district, String detailAddress, String label, boolean defaultAddress, Instant updatedAt) {
        static AddressView of(DeliveryAddress address) {
            return new AddressView(address.id, address.recipient, address.phone, address.province, address.city,
                    address.district, address.detailAddress, address.label, address.defaultAddress, address.updatedAt);
        }
    }
    public record AddressList(Long ownerId, List<AddressView> addresses, int limit) {}
}
