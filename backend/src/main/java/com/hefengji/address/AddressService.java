package com.hefengji.address;

import com.hefengji.auth.*;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;

/** 地址业务：所有写入先锁住当前用户行，串行处理默认地址和数量限制。 */
@Service
public class AddressService {
    public static final int LIMIT = 20;
    private final AddressRepository addresses;
    private final AccountRepository accounts;
    public AddressService(AddressRepository addresses, AccountRepository accounts) {
        this.addresses = addresses;
        this.accounts = accounts;
    }

    @Transactional(readOnly = true)
    public AddressDtos.AddressList list(AuthDtos.UserView user) {
        requireMember(user);
        return snapshot(user.id());
    }

    @Transactional
    public AddressDtos.AddressList save(AuthDtos.UserView user, Long id, AddressDtos.SaveRequest request) {
        var owner = lockOwner(user, request.expectedUserId());
        long count = addresses.countByUser_Id(user.id());
        if (id == null && count >= LIMIT) throw new ApiException(HttpStatus.CONFLICT, "最多保存 20 个收货地址，请先删除不用的地址");
        DeliveryAddress address = id == null ? new DeliveryAddress() : ownedAddress(id, user.id());
        // 第一条地址自动为默认；已有默认地址取消勾选时仍保留，换默认应选择另一条。
        boolean makeDefault = request.defaultAddress() || address.defaultAddress || count == 0;
        if (makeDefault) clearDefault(user.id());
        address.user = owner;
        address.recipient = request.recipient().strip();
        address.phone = request.phone();
        address.province = request.province().strip();
        address.city = request.city().strip();
        address.district = request.district().strip();
        address.detailAddress = request.detailAddress().strip();
        address.label = request.label();
        address.defaultAddress = makeDefault;
        Instant now = Instant.now();
        if (id == null) address.createdAt = now;
        address.updatedAt = now;
        addresses.saveAndFlush(address);
        return snapshot(user.id());
    }

    @Transactional
    public AddressDtos.AddressList makeDefault(AuthDtos.UserView user, Long id, AddressDtos.OwnerRequest request) {
        lockOwner(user, request.expectedUserId());
        DeliveryAddress address = ownedAddress(id, user.id());
        clearDefault(user.id());
        address.defaultAddress = true;
        address.updatedAt = Instant.now();
        addresses.flush();
        return snapshot(user.id());
    }

    @Transactional
    public AddressDtos.AddressList delete(AuthDtos.UserView user, Long id, AddressDtos.OwnerRequest request) {
        lockOwner(user, request.expectedUserId());
        DeliveryAddress address = ownedAddress(id, user.id());
        boolean wasDefault = address.defaultAddress;
        addresses.delete(address);
        addresses.flush();
        // 删除默认地址后，自动将最近修改的一条设为默认；删除最后一条后恢复空列表。
        if (wasDefault) {
            var remaining = addresses.findByUser_IdOrderByDefaultAddressDescUpdatedAtDescIdDesc(user.id());
            if (!remaining.isEmpty()) remaining.get(0).defaultAddress = true;
            addresses.flush();
        }
        return snapshot(user.id());
    }

    private Account lockOwner(AuthDtos.UserView user, Long expectedId) {
        requireMember(user);
        if (!user.id().equals(expectedId)) throw new ApiException(HttpStatus.CONFLICT, "登录账号已变化，请重新打开地址页面");
        // 使用现有用户行锁：两个标签页同时新增或设默认，也不能突破数量限制或产生两个默认。
        return accounts.lockProfileById(user.id()).orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "请重新登录"));
    }
    private void requireMember(AuthDtos.UserView user) {
        if (user == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "请先登录普通用户账号");
    }
    private DeliveryAddress ownedAddress(Long id, Long userId) {
        return addresses.findByIdAndUser_Id(id, userId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "收货地址不存在或已删除"));
    }
    private void clearDefault(Long userId) {
        for (DeliveryAddress address : addresses.findByUser_IdOrderByDefaultAddressDescUpdatedAtDescIdDesc(userId)) {
            address.defaultAddress = false;
        }
    }
    private AddressDtos.AddressList snapshot(Long userId) {
        return new AddressDtos.AddressList(userId, addresses.findByUser_IdOrderByDefaultAddressDescUpdatedAtDescIdDesc(userId)
                .stream().map(AddressDtos.AddressView::of).toList(), LIMIT);
    }
}
