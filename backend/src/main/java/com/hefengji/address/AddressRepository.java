package com.hefengji.address;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

/** 查询条件始终包含 user.id，防止用别人的地址编号越权读写。 */
public interface AddressRepository extends JpaRepository<DeliveryAddress, Long> {
    List<DeliveryAddress> findByUser_IdOrderByDefaultAddressDescUpdatedAtDescIdDesc(Long userId);
    Optional<DeliveryAddress> findByIdAndUser_Id(Long id, Long userId);
    long countByUser_Id(Long userId);
    // 注销账号时先清理所属地址，兼容测试数据库与真实 MySQL。
    void deleteByUser_Id(Long userId);
}
